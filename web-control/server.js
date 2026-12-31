/**
 * RoastLink Web Control — Zero-Dependency Node.js Modbus TCP Bridge Server
 *
 * Serves the mobile-first web HMI on http://0.0.0.0:8080 and bridges HTTP API
 * requests to raw Modbus TCP (port 502) with serialized mutex queuing,
 * 500ms polling of holding registers 4096..4106, and atomic 40ms pulse-reset
 * commands on register 4098.
 */
'use strict';

const http = require('node:http');
const net = require('node:net');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');

const PORT = Number(process.env.PORT || 8080);
const HOST = process.env.HOST || '0.0.0.0';
const PUBLIC_DIR = path.join(__dirname, 'public');
const DATA_FILE = path.join(__dirname, 'data.json');

const MODBUS = {
  DEFAULT_IP: '192.168.1.100',
  DEFAULT_PORT: 502,
  DEFAULT_UNIT_ID: 1,
  DEFAULT_DROP_AIR: 80,
  PULSE_RESET_DELAY_MS: 40,
  FC_READ_HOLDING: 0x03,
  FC_WRITE_MULTIPLE: 0x10,
  POLL_START: 4096,
  POLL_WORDS: 11,
  ADDR_COMMAND: 4098,
  ADDR_MANUAL_SV: 4100,
  ADDR_MANUAL_AIR: 4101,
  ADDR_DROP_AIR: 4106,
  ADDR_RECIPE_START: 6096,
  RECIPE_STEPS: 10,
  RECIPE_WORDS: 30,
  FLAG_ROASTING: 1,
  FLAG_GATE_OPEN: 2,
  FLAG_GATE_CLOSED: 4,
  FLAG_VFD_FAULT: 8,
  CMD: {
    AUTO_START: { code: 4, label: '自動開始' },
    AUTO_STOP: { code: 8, label: '自動停止' },
    MANUAL_START: { code: 32, label: '手動開始' },
    MANUAL_STOP: { code: 64, label: '手動停止' },
    DROP_START: { code: 128, label: '下豆開始' },
  },
};

const DEFAULT_RECIPES = [
  {
    id: 1,
    name: '淺焙範本 (可編輯)',
    description: '高酸甜度手沖配方：快回溫、穩升溫、一爆前滑行',
    steps: [
      { stepNumber: 1, sv: 185, timeSeconds: 75, airPercent: 45 },
      { stepNumber: 2, sv: 165, timeSeconds: 75, airPercent: 50 },
      { stepNumber: 3, sv: 176, timeSeconds: 80, airPercent: 55 },
      { stepNumber: 4, sv: 188, timeSeconds: 80, airPercent: 65 },
      { stepNumber: 5, sv: 196, timeSeconds: 70, airPercent: 70 },
      { stepNumber: 6, sv: 202, timeSeconds: 60, airPercent: 80 },
      { stepNumber: 7, sv: 206, timeSeconds: 45, airPercent: 85 },
      { stepNumber: 8, sv: 208, timeSeconds: 30, airPercent: 90 },
      { stepNumber: 9, sv: 0, timeSeconds: 0, airPercent: 0 },
      { stepNumber: 10, sv: 0, timeSeconds: 0, airPercent: 0 },
    ],
  },
  {
    id: 2,
    name: '中焙範本 (可編輯)',
    description: '均衡焦糖化配方：適合單品與配方豆',
    steps: [
      { stepNumber: 1, sv: 190, timeSeconds: 90, airPercent: 40 },
      { stepNumber: 2, sv: 168, timeSeconds: 90, airPercent: 45 },
      { stepNumber: 3, sv: 180, timeSeconds: 90, airPercent: 50 },
      { stepNumber: 4, sv: 192, timeSeconds: 90, airPercent: 60 },
      { stepNumber: 5, sv: 200, timeSeconds: 75, airPercent: 65 },
      { stepNumber: 6, sv: 207, timeSeconds: 75, airPercent: 75 },
      { stepNumber: 7, sv: 212, timeSeconds: 60, airPercent: 80 },
      { stepNumber: 8, sv: 216, timeSeconds: 45, airPercent: 85 },
      { stepNumber: 9, sv: 218, timeSeconds: 30, airPercent: 90 },
      { stepNumber: 10, sv: 0, timeSeconds: 0, airPercent: 0 },
    ],
  },
];

function clamp(v, min, max) {
  const n = Number(v);
  if (!Number.isFinite(n)) return min;
  return Math.min(max, Math.max(min, Math.round(n)));
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function loadPersistedData() {
  try {
    if (fs.existsSync(DATA_FILE)) {
      const parsed = JSON.parse(fs.readFileSync(DATA_FILE, 'utf8'));
      return {
        config: Object.assign(
          { ip: MODBUS.DEFAULT_IP, port: MODBUS.DEFAULT_PORT, unitId: MODBUS.DEFAULT_UNIT_ID, dropAirPercent: MODBUS.DEFAULT_DROP_AIR },
          parsed.config || {}
        ),
        recipes: Array.isArray(parsed.recipes) && parsed.recipes.length ? parsed.recipes : DEFAULT_RECIPES,
        batches: Array.isArray(parsed.batches) ? parsed.batches : [],
      };
    }
  } catch {
    // Fall back to defaults
  }
  return {
    config: { ip: MODBUS.DEFAULT_IP, port: MODBUS.DEFAULT_PORT, unitId: MODBUS.DEFAULT_UNIT_ID, dropAirPercent: MODBUS.DEFAULT_DROP_AIR },
    recipes: JSON.parse(JSON.stringify(DEFAULT_RECIPES)),
    batches: [],
  };
}

const persisted = loadPersistedData();
function savePersistedData() {
  try {
    fs.writeFileSync(
      DATA_FILE,
      JSON.stringify({ config: state.connectionConfig, recipes: state.recipes, batches: state.batches }, null, 2),
      'utf8'
    );
  } catch (err) {
    console.error('Failed to save data.json:', err.message);
  }
}

const state = {
  connectionConfig: persisted.config,
  connectionState: { status: 'disconnected', target: '', isSimulated: false, message: '' },
  isSimulationEnabled: false,
  activeControlMode: 'MANUAL',
  lockedRunMode: null,
  telemetry: {
    hasData: false,
    btCelsius: 0,
    statusFlags: 0,
    airflow: 0,
    sv: 0,
    manualAirPercent: 0,
    totalSeconds: 0,
    stepSeconds: 0,
    stepNumber: 0,
    actualSv: 0,
    dropAirReadback: null,
    rorCelsiusPerMin: null,
  },
  manualSvDraft: 190,
  manualAirDraft: 50,
  manualHistory: [],
  autoHistory: [],
  manualEvents: {},
  autoEvents: {},
  recipes: persisted.recipes,
  batches: persisted.batches,
  diagnostics: { txCount: 0, rxCount: 0, errorCount: 0, lastRttMs: 0, avgRttMs: 0 },
  packetLogs: [],
};

let logId = 1;
let rttSum = 0;
let rttCount = 0;
let sawRoastingAfterStart = false;
let pollTimer = null;

function recordLog(direction, fnLabel, detail, rttMs = null) {
  if (direction === 'TX' || direction === 'RST') state.diagnostics.txCount += 1;
  if (direction === 'RX') state.diagnostics.rxCount += 1;
  if (direction === 'ERR') state.diagnostics.errorCount += 1;
  if (typeof rttMs === 'number') {
    rttSum += rttMs;
    rttCount += 1;
    state.diagnostics.lastRttMs = rttMs;
    state.diagnostics.avgRttMs = Math.round(rttSum / rttCount);
  }
  state.packetLogs.unshift({
    id: logId++,
    timestampMs: Date.now(),
    direction,
    functionLabel: fnLabel,
    detail,
    rttMs,
  });
  if (state.packetLogs.length > 60) state.packetLogs.pop();
}

function buildRamps(steps) {
  const active = (steps || []).filter((s) => Number(s.timeSeconds) > 0);
  const ramps = [];
  let cursor = 0;
  let prev = null;
  for (const step of active) {
    const duration = Math.max(1, Number(step.timeSeconds) || 1);
    const startSv = prev ? Number(prev.sv) : Number(step.sv);
    ramps.push({
      toStepNumber: step.stepNumber,
      startSecond: cursor,
      endSecond: cursor + duration,
      durationSeconds: duration,
      startSv,
      endSv: Number(step.sv),
      endAir: Number(step.airPercent),
    });
    cursor += duration;
    prev = step;
  }
  return ramps;
}

function interpolateAt(steps, elapsed) {
  const ramps = buildRamps(steps);
  if (!ramps.length) return null;
  const safe = Math.max(0, Number(elapsed) || 0);
  for (const r of ramps) {
    if (safe <= r.endSecond) {
      const local = Math.min(r.durationSeconds, Math.max(0, safe - r.startSecond));
      const frac = local / r.durationSeconds;
      return {
        stepNumber: r.toStepNumber,
        stepElapsedSeconds: local,
        targetSv: r.startSv + (r.endSv - r.startSv) * frac,
        targetAir: r.endAir,
        isCompleted: false,
      };
    }
  }
  const last = ramps[ramps.length - 1];
  return {
    stepNumber: last.toStepNumber,
    stepElapsedSeconds: last.durationSeconds,
    targetSv: last.endSv,
    targetAir: last.endAir,
    isCompleted: safe > last.endSecond,
  };
}

function packRecipe(steps) {
  const out = [];
  for (let i = 0; i < MODBUS.RECIPE_STEPS; i++) {
    const s = steps[i] || { sv: 0, timeSeconds: 0, airPercent: 0 };
    out.push(clamp(s.sv, 0, 250));
    out.push(clamp(s.timeSeconds, 0, 3600));
    out.push(clamp(s.airPercent, 0, 100));
  }
  return out;
}

function unpackRecipe(words) {
  const steps = [];
  for (let i = 0; i < MODBUS.RECIPE_STEPS; i++) {
    steps.push({
      stepNumber: i + 1,
      sv: clamp(words[i * 3] || 0, 0, 250),
      timeSeconds: clamp(words[i * 3 + 1] || 0, 0, 3600),
      airPercent: clamp(words[i * 3 + 2] || 0, 0, 100),
    });
  }
  return steps;
}

// Mutex-serialized Raw Modbus TCP Client
class ModbusTcpBridgeClient {
  constructor() {
    this.socket = null;
    this.tid = 1;
    this.queue = Promise.resolve();
    this.rxBuffer = Buffer.alloc(0);
    this.pendingResolve = null;
    this.pendingReject = null;
  }

  get isConnected() {
    return Boolean(this.socket && !this.socket.destroyed && this.socket.readyState === 'open');
  }

  serialized(fn) {
    const next = this.queue.then(fn, fn);
    this.queue = next.catch(() => {});
    return next;
  }

  nextTid() {
    this.tid = (this.tid + 1) & 0xffff;
    return this.tid || 1;
  }

  connect(host, port, timeoutMs = 2500) {
    return this.serialized(
      () =>
        new Promise((resolve, reject) => {
          this.closeSocket();
          const sock = new net.Socket();
          sock.setNoDelay(true);
          let settled = false;

          const timer = setTimeout(() => {
            if (!settled) {
              settled = true;
              sock.destroy();
              reject(new Error(`TCP 連線逾時 (${host}:${port})`));
            }
          }, timeoutMs);

          sock.once('connect', () => {
            clearTimeout(timer);
            settled = true;
            this.socket = sock;
            this.rxBuffer = Buffer.alloc(0);
            sock.on('data', (chunk) => this.handleData(chunk));
            sock.on('close', () => {
              if (this.pendingReject) {
                const rj = this.pendingReject;
                this.pendingResolve = null;
                this.pendingReject = null;
                rj(new Error('TCP 連線已中斷'));
              }
            });
            sock.on('error', () => {});
            recordLog('INFO', 'TCP OPEN', `已連線至 ${host}:${port}`);
            resolve();
          });

          sock.once('error', (err) => {
            clearTimeout(timer);
            if (!settled) {
              settled = true;
              sock.destroy();
              reject(err);
            }
          });

          sock.connect(port, host);
        })
    );
  }

  closeSocket() {
    if (this.socket) {
      try {
        this.socket.destroy();
      } catch {}
      this.socket = null;
    }
    this.rxBuffer = Buffer.alloc(0);
    if (this.pendingReject) {
      const rj = this.pendingReject;
      this.pendingResolve = null;
      this.pendingReject = null;
      rj(new Error('連線已關閉'));
    }
  }

  disconnect() {
    return this.serialized(async () => {
      const had = Boolean(this.socket);
      this.closeSocket();
      if (had) recordLog('INFO', 'TCP CLOSE', '已中斷 TCP 連線');
    });
  }

  handleData(chunk) {
    this.rxBuffer = Buffer.concat([this.rxBuffer, chunk]);
    if (this.rxBuffer.length < 7) return;
    const mbapLen = this.rxBuffer.readUInt16BE(4);
    const totalLen = 6 + mbapLen;
    if (this.rxBuffer.length < totalLen) return;
    const frame = this.rxBuffer.subarray(0, totalLen);
    this.rxBuffer = this.rxBuffer.subarray(totalLen);
    if (this.pendingResolve) {
      const rs = this.pendingResolve;
      this.pendingResolve = null;
      this.pendingReject = null;
      rs(frame);
    }
  }

  exchange(request, timeoutMs = 2000) {
    return new Promise((resolve, reject) => {
      if (!this.isConnected) return reject(new Error('尚未連線至 PLC'));
      const timer = setTimeout(() => {
        if (this.pendingReject) {
          this.pendingResolve = null;
          this.pendingReject = null;
          reject(new Error('Modbus 回應逾時'));
        }
      }, timeoutMs);
      this.pendingResolve = (frame) => {
        clearTimeout(timer);
        resolve(frame);
      };
      this.pendingReject = (err) => {
        clearTimeout(timer);
        reject(err);
      };
      this.socket.write(request, (err) => {
        if (err) {
          clearTimeout(timer);
          this.pendingResolve = null;
          this.pendingReject = null;
          reject(err);
        }
      });
    });
  }

  readHoldingRegisters(unitId, startAddr, qty) {
    return this.serialized(async () => {
      const tid = this.nextTid();
      const buf = Buffer.alloc(12);
      buf.writeUInt16BE(tid, 0);
      buf.writeUInt16BE(0, 2);
      buf.writeUInt16BE(6, 4);
      buf.writeUInt8(unitId & 0xff, 6);
      buf.writeUInt8(MODBUS.FC_READ_HOLDING, 7);
      buf.writeUInt16BE(startAddr & 0xffff, 8);
      buf.writeUInt16BE(qty & 0xffff, 10);
      const t0 = Date.now();
      const frame = await this.exchange(buf);
      const rtt = Date.now() - t0;
      const rxTid = frame.readUInt16BE(0);
      const fc = frame.readUInt8(7);
      if (rxTid !== tid) throw new Error(`TID 不符: ${rxTid} != ${tid}`);
      if (fc === (MODBUS.FC_READ_HOLDING | 0x80)) {
        const code = frame.readUInt8(8);
        throw new Error(`Modbus 異常碼 0x${code.toString(16).toUpperCase()}`);
      }
      if (fc !== MODBUS.FC_READ_HOLDING) throw new Error(`非預期功能碼 0x${fc.toString(16)}`);
      const words = [];
      for (let i = 0; i < qty; i++) {
        words.push(frame.readUInt16BE(9 + i * 2));
      }
      recordLog('RX', 'FC 0x03', `讀取 ${startAddr}..${startAddr + qty - 1} (${qty} 字組)`, rtt);
      return words;
    });
  }

  async writeMultipleUnlocked(unitId, startAddr, values, label, dir = 'TX') {
    const tid = this.nextTid();
    const byteCount = values.length * 2;
    const buf = Buffer.alloc(13 + byteCount);
    buf.writeUInt16BE(tid, 0);
    buf.writeUInt16BE(0, 2);
    buf.writeUInt16BE(7 + byteCount, 4);
    buf.writeUInt8(unitId & 0xff, 6);
    buf.writeUInt8(MODBUS.FC_WRITE_MULTIPLE, 7);
    buf.writeUInt16BE(startAddr & 0xffff, 8);
    buf.writeUInt16BE(values.length & 0xffff, 10);
    buf.writeUInt8(byteCount, 12);
    values.forEach((v, i) => buf.writeUInt16BE(v & 0xffff, 13 + i * 2));
    const t0 = Date.now();
    recordLog(dir, 'FC 0x10', label);
    const frame = await this.exchange(buf);
    const rtt = Date.now() - t0;
    const rxTid = frame.readUInt16BE(0);
    const fc = frame.readUInt8(7);
    if (rxTid !== tid) throw new Error(`TID 不符: ${rxTid} != ${tid}`);
    if (fc === (MODBUS.FC_WRITE_MULTIPLE | 0x80)) {
      const code = frame.readUInt8(8);
      throw new Error(`Modbus 異常碼 0x${code.toString(16).toUpperCase()}`);
    }
    recordLog('RX', 'FC 0x10', `確認寫入 ${startAddr} (${values.length} 字組)`, rtt);
  }

  writeMultipleRegisters(unitId, startAddr, values, label) {
    return this.serialized(() => this.writeMultipleUnlocked(unitId, startAddr, values, label, 'TX'));
  }

  sendPulseCommand(unitId, code, label) {
    return this.serialized(async () => {
      await this.writeMultipleUnlocked(unitId, MODBUS.ADDR_COMMAND, [code], `脈衝指令: ${label} (${code} → 4098)`, 'TX');
      await sleep(MODBUS.PULSE_RESET_DELAY_MS);
      await this.writeMultipleUnlocked(unitId, MODBUS.ADDR_COMMAND, [0], '40ms 復歸: 0 → 4098', 'RST');
    });
  }
}

const tcpClient = new ModbusTcpBridgeClient();

// Offline Safety Simulator
const sim = {
  bt: 25.0,
  flags: MODBUS.FLAG_GATE_CLOSED,
  lastCmd: 0,
  airflow: 50,
  manualSv: 190,
  manualAir: 50,
  totalSeconds: 0,
  stepSeconds: 0,
  stepNumber: 1,
  actualSv: 190,
  dropAir: MODBUS.DEFAULT_DROP_AIR,
  autoMode: false,
  recipeSteps: state.recipes[0] ? state.recipes[0].steps : [],

  poll() {
    const isRoasting = (this.flags & MODBUS.FLAG_ROASTING) !== 0;
    const isDropping = (this.flags & MODBUS.FLAG_GATE_OPEN) !== 0;
    if (isRoasting) {
      this.totalSeconds += 1;
      this.stepSeconds += 1;
      if (this.autoMode) {
        const pt = interpolateAt(this.recipeSteps, this.totalSeconds);
        if (pt && !pt.isCompleted) {
          this.stepNumber = pt.stepNumber;
          this.stepSeconds = pt.stepElapsedSeconds;
          this.actualSv = Math.round(pt.targetSv);
          this.airflow = isDropping ? this.dropAir : Math.round(pt.targetAir);
          const diff = pt.targetSv - this.bt;
          this.bt = Math.min(260, Math.max(25, this.bt + Math.max(-2, Math.min(2, diff)) + (Math.random() - 0.5) * 0.16));
        } else {
          this.flags = (this.flags & ~3) | MODBUS.FLAG_GATE_CLOSED;
          this.autoMode = false;
        }
      } else {
        this.actualSv = this.manualSv;
        this.airflow = isDropping ? this.dropAir : this.manualAir;
        const diff = this.actualSv - this.bt;
        this.bt = Math.min(260, Math.max(25, this.bt + Math.max(-2, Math.min(2, diff)) + (Math.random() - 0.5) * 0.16));
      }
    } else {
      this.bt = Math.min(260, Math.max(25, this.bt + (25 - this.bt) * 0.015));
    }
    recordLog('RX', 'SIM FC03', `[模擬] BT=${this.bt.toFixed(1)}°C Flag=0x${this.flags.toString(16)}`, 3);
    return [
      Math.round(this.bt * 10),
      this.flags,
      this.lastCmd,
      this.airflow,
      this.manualSv,
      this.manualAir,
      this.totalSeconds,
      this.stepSeconds,
      this.stepNumber,
      this.actualSv,
      this.dropAir,
    ];
  },

  async pulse(key) {
    const info = MODBUS.CMD[key];
    if (!info) return;
    this.lastCmd = info.code;
    recordLog('TX', 'SIM FC10', `[模擬] 脈衝指令: ${info.label} (${info.code} → 4098)`);
    if (key === 'AUTO_START') {
      this.autoMode = true;
      this.totalSeconds = 0;
      this.stepSeconds = 0;
      this.stepNumber = 1;
      const pt = interpolateAt(this.recipeSteps, 0);
      this.actualSv = pt ? Math.round(pt.targetSv) : 185;
      this.airflow = pt ? Math.round(pt.targetAir) : 50;
      this.flags = ((this.flags & ~2) | 4) | 1;
    } else if (key === 'AUTO_STOP') {
      this.autoMode = false;
      this.flags = (this.flags & ~3) | 4;
    } else if (key === 'MANUAL_START') {
      this.autoMode = false;
      this.totalSeconds = 0;
      this.stepSeconds = 0;
      this.stepNumber = 1;
      this.actualSv = this.manualSv;
      this.airflow = this.manualAir;
      this.flags = ((this.flags & ~2) | 4) | 1;
    } else if (key === 'MANUAL_STOP') {
      this.autoMode = false;
      this.flags = (this.flags & ~3) | 4;
    } else if (key === 'DROP_START' && (this.flags & 1) !== 0) {
      this.flags = (this.flags & ~4) | 2;
      this.airflow = this.dropAir;
    }
    await sleep(MODBUS.PULSE_RESET_DELAY_MS);
    this.lastCmd = 0;
    recordLog('RST', 'SIM FC10', '[模擬] 40ms 復歸: 0 → 4098', 3);
  },
};

function applyPolledWords(words) {
  if (!words || words.length < 10) return;
  const now = Date.now();
  const btRaw = words[0] > 32767 ? words[0] - 65536 : words[0];
  const bt = btRaw / 10.0;
  const statusFlags = words[1];
  const airflow = words[3];
  const sv = words[4];
  const manualAir = words[5];
  const totalSec = words[6];
  const stepSec = words[7];
  const stepNo = words[8];
  const actualSv = words[9];
  const dropAirReadback = words.length > 10 ? words[10] : null;
  const isRoasting = (statusFlags & MODBUS.FLAG_ROASTING) !== 0;

  const targetMode = state.lockedRunMode || state.activeControlMode;
  const hist = targetMode === 'MANUAL' ? state.manualHistory : state.autoHistory;
  const shouldRecord = Boolean(state.lockedRunMode) || isRoasting;
  if (shouldRecord) {
    const last = hist[hist.length - 1];
    if (!last || now - last.timestampMs >= 800 || totalSec !== last.elapsedSeconds) {
      hist.push({
        elapsedSeconds: totalSec,
        btCelsius: Number(bt.toFixed(1)),
        sv,
        actualSv: targetMode === 'MANUAL' ? sv : actualSv,
        airflow: targetMode === 'MANUAL' ? manualAir : airflow,
        timestampMs: now,
      });
      if (hist.length > 3600) hist.shift();
    }
  }

  let ror = null;
  if (shouldRecord && hist.length >= 3) {
    const ref = hist.find((s) => now - s.timestampMs <= 65000 && now - s.timestampMs >= 12000) || hist[0];
    const dt = (now - ref.timestampMs) / 1000;
    if (dt >= 5) ror = ((bt - ref.btCelsius) / dt) * 60;
  }

  const wasEmpty = !state.telemetry.hasData;
  state.telemetry = {
    hasData: true,
    btCelsius: Number(bt.toFixed(1)),
    statusFlags,
    airflow,
    sv,
    manualAirPercent: manualAir,
    totalSeconds: totalSec,
    stepSeconds: stepSec,
    stepNumber: stepNo,
    actualSv,
    dropAirReadback,
    rorCelsiusPerMin: ror,
  };
  if (wasEmpty) {
    state.manualSvDraft = clamp(sv, 0, 250);
    state.manualAirDraft = clamp(manualAir, 0, 100);
  }
  if (state.lockedRunMode) {
    if (isRoasting) sawRoastingAfterStart = true;
    else if (sawRoastingAfterStart) {
      state.lockedRunMode = null;
      sawRoastingAfterStart = false;
    }
  }
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer);
    pollTimer = null;
  }
}

function startPolling() {
  stopPolling();
  let errs = 0;
  pollTimer = setInterval(async () => {
    try {
      const words = state.isSimulationEnabled
        ? sim.poll()
        : await tcpClient.readHoldingRegisters(state.connectionConfig.unitId, MODBUS.POLL_START, MODBUS.POLL_WORDS);
      errs = 0;
      applyPolledWords(words);
    } catch (err) {
      errs += 1;
      recordLog('ERR', 'FC 0x03', err.message);
      if (!state.isSimulationEnabled && errs >= 3) {
        stopPolling();
        state.connectionState = { status: 'error', target: '', isSimulated: false, message: '與烘豆機的連線已中斷' };
        tcpClient.disconnect();
      }
    }
  }, 500);
}

// HTTP Server Helpers
const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon',
};

function setCorsHeaders(res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type');
}

function sendJson(res, status, payload) {
  setCorsHeaders(res);
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify(payload));
}

function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    let raw = '';
    req.on('data', (chunk) => {
      raw += chunk;
      if (raw.length > 1024 * 1024) reject(new Error('Body too large'));
    });
    req.on('end', () => {
      if (!raw) return resolve({});
      try {
        resolve(JSON.parse(raw));
      } catch (err) {
        reject(err);
      }
    });
    req.on('error', reject);
  });
}

async function handleApi(req, res, pathname) {
  if (req.method === 'GET' && pathname === '/api/state') {
    return sendJson(res, 200, state);
  }

  const body = req.method === 'POST' ? await readJsonBody(req) : {};

  if (pathname === '/api/connect') {
    const ip = String(body.ip || state.connectionConfig.ip).trim();
    const port = clamp(body.port || state.connectionConfig.port, 1, 65535);
    const unitId = clamp(body.unitId ?? state.connectionConfig.unitId, 0, 247);
    state.connectionConfig = Object.assign({}, state.connectionConfig, { ip, port, unitId });
    savePersistedData();
    if (state.isSimulationEnabled) {
      state.connectionState = { status: 'connected', target: '本機示範模式', isSimulated: true, message: '' };
      startPolling();
      return sendJson(res, 200, { ok: true, message: '已啟動示範模式' });
    }
    state.connectionState = { status: 'connecting', target: `${ip}:${port}`, isSimulated: false, message: '' };
    try {
      await tcpClient.connect(ip, port);
      state.connectionState = { status: 'connected', target: `${ip}:${port}`, isSimulated: false, message: '' };
      startPolling();
      return sendJson(res, 200, { ok: true, message: '已連線至烘豆機' });
    } catch (err) {
      state.connectionState = { status: 'error', target: `${ip}:${port}`, isSimulated: false, message: `無法連線至烘豆機 (${err.message})` };
      recordLog('ERR', 'TCP ERR', err.message);
      return sendJson(res, 200, { ok: false, message: state.connectionState.message });
    }
  }

  if (pathname === '/api/disconnect') {
    stopPolling();
    state.lockedRunMode = null;
    sawRoastingAfterStart = false;
    state.connectionState = { status: 'disconnected', target: '', isSimulated: false, message: '' };
    await tcpClient.disconnect();
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/sim') {
    const enabled = Boolean(body.enabled);
    state.isSimulationEnabled = enabled;
    state.lockedRunMode = null;
    sawRoastingAfterStart = false;
    stopPolling();
    await tcpClient.disconnect();
    if (enabled) {
      state.connectionState = { status: 'connected', target: '本機示範模式', isSimulated: true, message: '' };
      startPolling();
    } else {
      state.connectionState = { status: 'disconnected', target: '', isSimulated: false, message: '' };
      state.telemetry.hasData = false;
    }
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/sim/fault') {
    if (state.isSimulationEnabled) sim.flags ^= MODBUS.FLAG_VFD_FAULT;
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/mode') {
    const mode = body.mode === 'AUTO' ? 'AUTO' : 'MANUAL';
    if (!state.lockedRunMode || state.lockedRunMode === mode) {
      state.activeControlMode = mode;
    }
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/command') {
    const key = String(body.command || '');
    const info = MODBUS.CMD[key];
    if (!info) return sendJson(res, 400, { ok: false, message: '無效指令' });
    if (state.connectionState.status !== 'connected') return sendJson(res, 200, { ok: false, message: '請先連線烘豆機' });
    if (key === 'MANUAL_START' || key === 'AUTO_START') {
      if (state.lockedRunMode) return sendJson(res, 200, { ok: false, message: '目前烘焙執行中，已鎖定' });
      const targetMode = key === 'MANUAL_START' ? 'MANUAL' : 'AUTO';
      state.lockedRunMode = targetMode;
      state.activeControlMode = targetMode;
      sawRoastingAfterStart = false;
    }
    try {
      if (state.isSimulationEnabled) {
        if (key === 'AUTO_START' && state.recipes[0]) sim.recipeSteps = state.recipes[0].steps;
        await sim.pulse(key);
      } else {
        await tcpClient.sendPulseCommand(state.connectionConfig.unitId, info.code, info.label);
      }
      if (key === 'MANUAL_START') { state.manualHistory = []; state.manualEvents = {}; }
      if (key === 'AUTO_START') { state.autoHistory = []; state.autoEvents = {}; }
      if (key === 'MANUAL_STOP' && state.lockedRunMode === 'MANUAL') { state.lockedRunMode = null; sawRoastingAfterStart = false; }
      if (key === 'AUTO_STOP' && state.lockedRunMode === 'AUTO') { state.lockedRunMode = null; sawRoastingAfterStart = false; }
      return sendJson(res, 200, { ok: true, message: `已執行「${info.label}」` });
    } catch (err) {
      if (key === 'MANUAL_START' || key === 'AUTO_START') state.lockedRunMode = null;
      return sendJson(res, 200, { ok: false, message: err.message });
    }
  }

  if (pathname === '/api/manual/sv') {
    const val = clamp(body.value, 0, 250);
    state.manualSvDraft = val;
    if (state.isSimulationEnabled) {
      sim.manualSv = val;
      if (!sim.autoMode) sim.actualSv = val;
      recordLog('TX', 'SIM FC10', `[模擬] 手動 SV=${val}°C → 4100`, 3);
    } else {
      await tcpClient.writeMultipleRegisters(state.connectionConfig.unitId, MODBUS.ADDR_MANUAL_SV, [val], `手動溫度設定 ${val}°C`);
    }
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/manual/air') {
    const val = clamp(body.value, 0, 100);
    state.manualAirDraft = val;
    if (state.isSimulationEnabled) {
      sim.manualAir = val;
      if (!sim.autoMode) sim.airflow = val;
      recordLog('TX', 'SIM FC10', `[模擬] 手動 AIR=${val}% → 4101`, 3);
    } else {
      await tcpClient.writeMultipleRegisters(state.connectionConfig.unitId, MODBUS.ADDR_MANUAL_AIR, [val], `手動風量設定 ${val}%`);
    }
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/drop-air') {
    const val = clamp(body.value, 0, 100);
    state.connectionConfig.dropAirPercent = val;
    savePersistedData();
    if (state.isSimulationEnabled) {
      sim.dropAir = val;
      if ((sim.flags & MODBUS.FLAG_GATE_OPEN) !== 0) sim.airflow = val;
      recordLog('TX', 'SIM FC10', `[模擬] 下豆風量=${val}% → 4106`, 3);
    } else if (state.connectionState.status === 'connected') {
      await tcpClient.writeMultipleRegisters(state.connectionConfig.unitId, MODBUS.ADDR_DROP_AIR, [val], `下豆風量 ${val}%`);
    }
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/recipe/sync') {
    const steps = (body.recipe && body.recipe.steps) || [];
    const dropAir = clamp(body.dropAirPercent ?? state.connectionConfig.dropAirPercent, 0, 100);
    if (state.isSimulationEnabled) {
      sim.recipeSteps = steps;
      sim.dropAir = dropAir;
      recordLog('TX', 'SIM FC10', '[模擬] 同步配方 30 字組 → 6096..6125', 5);
    } else {
      const packed = packRecipe(steps);
      await tcpClient.writeMultipleRegisters(state.connectionConfig.unitId, MODBUS.ADDR_RECIPE_START, packed, '同步烘焙配方 (6096..6125)');
      await tcpClient.writeMultipleRegisters(state.connectionConfig.unitId, MODBUS.ADDR_DROP_AIR, [dropAir], `同步下豆風量 ${dropAir}%`);
    }
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/recipe/read') {
    if (state.isSimulationEnabled) {
      return sendJson(res, 200, { ok: true, steps: sim.recipeSteps });
    }
    const words = await tcpClient.readHoldingRegisters(state.connectionConfig.unitId, MODBUS.ADDR_RECIPE_START, MODBUS.RECIPE_WORDS);
    return sendJson(res, 200, { ok: true, steps: unpackRecipe(words) });
  }

  if (pathname === '/api/events/mark') {
    const type = String(body.type || '');
    if (['YELLOWING', 'FIRST_CRACK', 'DROP'].includes(type) && state.telemetry.hasData) {
      const target = state.activeControlMode === 'MANUAL' ? state.manualEvents : state.autoEvents;
      target[type] = { type, elapsedSeconds: state.telemetry.totalSeconds, btCelsius: state.telemetry.btCelsius, recordedAtMs: Date.now() };
    }
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/history/clear') {
    if (state.activeControlMode === 'MANUAL') {
      state.manualHistory = [];
      state.manualEvents = {};
    } else {
      state.autoHistory = [];
      state.autoEvents = {};
    }
    if (state.isSimulationEnabled && !state.lockedRunMode) {
      sim.totalSeconds = 0;
      sim.stepSeconds = 0;
      sim.stepNumber = 1;
      sim.bt = 25;
    }
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/recipes/save') {
    const r = body || {};
    const name = String(r.name || '未命名配方').trim() || '未命名配方';
    const steps = Array.isArray(r.steps) ? r.steps : [];
    if (r.id && state.recipes.some((x) => x.id === r.id)) {
      state.recipes = state.recipes.map((x) => (x.id === r.id ? { ...x, name, description: r.description || '', steps } : x));
    } else {
      state.recipes.unshift({ id: Date.now(), name, description: r.description || '', steps });
    }
    savePersistedData();
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/recipes/delete') {
    state.recipes = state.recipes.filter((x) => x.id !== body.id);
    savePersistedData();
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/batches/save') {
    const events = state.activeControlMode === 'MANUAL' ? state.manualEvents : state.autoEvents;
    const samples = state.activeControlMode === 'MANUAL' ? state.manualHistory : state.autoHistory;
    if (!samples.length && !Object.keys(events).length) return sendJson(res, 200, { ok: false });
    const totalSec = (events.DROP && events.DROP.elapsedSeconds) || (samples.length ? samples[samples.length - 1].elapsedSeconds : state.telemetry.totalSeconds);
    const dropTemp = (events.DROP && events.DROP.btCelsius) || (samples.length ? samples[samples.length - 1].btCelsius : state.telemetry.btCelsius);
    const fc = events.FIRST_CRACK;
    const dtr = fc && totalSec > fc.elapsedSeconds ? ((totalSec - fc.elapsedSeconds) / totalSec) * 100 : null;
    state.batches.unshift({
      id: Date.now(),
      batchName: String(body.batchName || '烘焙批次').trim() || '烘焙批次',
      recipeName: state.activeControlMode === 'MANUAL' ? '手動模式' : (state.recipes[0] ? state.recipes[0].name : '自動模式'),
      createdAtMs: Date.now(),
      totalSeconds: totalSec,
      dropTempCelsius: dropTemp,
      yellowingSeconds: events.YELLOWING ? events.YELLOWING.elapsedSeconds : null,
      yellowingTempCelsius: events.YELLOWING ? events.YELLOWING.btCelsius : null,
      firstCrackSeconds: fc ? fc.elapsedSeconds : null,
      firstCrackTempCelsius: fc ? fc.btCelsius : null,
      dtrPercent: dtr,
      samplesSummary: samples.slice(-240),
    });
    savePersistedData();
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === '/api/batches/delete') {
    state.batches = state.batches.filter((x) => x.id !== body.id);
    savePersistedData();
    return sendJson(res, 200, { ok: true });
  }

  return sendJson(res, 404, { error: 'Not found' });
}

const server = http.createServer(async (req, res) => {
  if (req.method === 'OPTIONS') {
    setCorsHeaders(res);
    res.writeHead(204);
    return res.end();
  }
  const urlObj = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
  const pathname = urlObj.pathname;

  if (pathname.startsWith('/api/')) {
    try {
      await handleApi(req, res, pathname);
    } catch (err) {
      sendJson(res, 500, { ok: false, message: err.message || 'Server error' });
    }
    return;
  }

  // Static files inside PUBLIC_DIR (with path traversal protection)
  const relPath = pathname === '/' ? '/index.html' : pathname;
  const resolved = path.resolve(PUBLIC_DIR, `.${relPath}`);
  if (!resolved.startsWith(PUBLIC_DIR)) {
    res.writeHead(403);
    return res.end('Forbidden');
  }
  fs.readFile(resolved, (err, content) => {
    if (err) {
      res.writeHead(404);
      return res.end('Not found');
    }
    const ext = path.extname(resolved).toLowerCase();
    res.writeHead(200, { 'Content-Type': MIME[ext] || 'application/octet-stream' });
    res.end(content);
  });
});

function listLanUrls() {
  const urls = [];
  const nets = os.networkInterfaces();
  for (const name of Object.keys(nets)) {
    for (const info of nets[name] || []) {
      if (info.family === 'IPv4' && !info.internal) {
        urls.push(`http://${info.address}:${PORT}`);
      }
    }
  }
  return urls;
}

server.listen(PORT, HOST, () => {
  console.log('====================================================');
  console.log(' RoastLink Web Control Bridge 已啟動');
  console.log(` 本機網址: http://localhost:${PORT}`);
  listLanUrls().forEach((u) => console.log(` 手機同網段開啟: ${u}`));
  console.log(' 按 Ctrl+C 可停止伺服器');
  console.log('====================================================');
});
