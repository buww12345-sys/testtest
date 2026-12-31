(function () {
  'use strict';

  const STORAGE_KEYS = {
    config: 'roastlink_web_config_v1',
    recipes: 'roastlink_web_recipes_v1',
    batches: 'roastlink_web_batches_v1',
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
    {
      id: 3,
      name: '深焙範本 (可編輯)',
      description: '義式濃縮配方：飽滿醇厚、二爆前出豆',
      steps: [
        { stepNumber: 1, sv: 195, timeSeconds: 90, airPercent: 40 },
        { stepNumber: 2, sv: 170, timeSeconds: 90, airPercent: 45 },
        { stepNumber: 3, sv: 184, timeSeconds: 95, airPercent: 50 },
        { stepNumber: 4, sv: 196, timeSeconds: 95, airPercent: 55 },
        { stepNumber: 5, sv: 205, timeSeconds: 90, airPercent: 65 },
        { stepNumber: 6, sv: 214, timeSeconds: 80, airPercent: 70 },
        { stepNumber: 7, sv: 220, timeSeconds: 70, airPercent: 75 },
        { stepNumber: 8, sv: 224, timeSeconds: 60, airPercent: 80 },
        { stepNumber: 9, sv: 227, timeSeconds: 45, airPercent: 85 },
        { stepNumber: 10, sv: 229, timeSeconds: 30, airPercent: 90 },
      ],
    },
  ];

  const COMMANDS = {
    AUTO_START: { code: 4, label: '自動開始', confirm: true, destructive: false },
    AUTO_STOP: { code: 8, label: '自動停止', confirm: true, destructive: true },
    MANUAL_START: { code: 32, label: '手動開始', confirm: false, destructive: false },
    MANUAL_STOP: { code: 64, label: '手動停止', confirm: false, destructive: true },
    DROP_START: { code: 128, label: '下豆開始', confirm: true, destructive: false },
  };

  function clone(obj) {
    return JSON.parse(JSON.stringify(obj));
  }

  function clamp(val, min, max) {
    const n = Number(val);
    if (!Number.isFinite(n)) return min;
    return Math.min(max, Math.max(min, Math.round(n)));
  }

  function formatDuration(sec) {
    const s = Math.max(0, Math.floor(sec || 0));
    const m = Math.floor(s / 60);
    const r = s % 60;
    return `${String(m).padStart(2, '0')}:${String(r).padStart(2, '0')}`;
  }

  function formatDateTime(ts) {
    const d = new Date(ts || Date.now());
    const pad = (n) => String(n).padStart(2, '0');
    return `${d.getFullYear()}/${pad(d.getMonth() + 1)}/${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
  }

  function safeLoad(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      if (!raw) return clone(fallback);
      return JSON.parse(raw);
    } catch {
      return clone(fallback);
    }
  }

  function safeSave(key, value) {
    try {
      localStorage.setItem(key, JSON.stringify(value));
    } catch {
      // Ignore quota errors on restricted mobile storage
    }
  }

  // Exact port of RecipeCurveMath.kt
  function buildRamps(steps) {
    const active = (steps || []).filter((s) => Number(s.timeSeconds) > 0);
    const ramps = [];
    let cursor = 0;
    let prev = null;
    for (const step of active) {
      const duration = Math.max(1, Number(step.timeSeconds) || 1);
      const startSv = prev ? Number(prev.sv) : Number(step.sv);
      const endSv = Number(step.sv);
      const endAir = Number(step.airPercent);
      ramps.push({
        fromStepNumber: prev ? prev.stepNumber : null,
        toStepNumber: step.stepNumber,
        startSecond: cursor,
        endSecond: cursor + duration,
        durationSeconds: duration,
        startSv,
        endSv,
        endAir,
        ratePerSecond: duration > 0 ? (endSv - startSv) / duration : 0,
      });
      cursor += duration;
      prev = step;
    }
    return ramps;
  }

  function interpolateAt(steps, elapsedSeconds) {
    const ramps = buildRamps(steps);
    if (!ramps.length) return null;
    const safeElapsed = Math.max(0, Number(elapsedSeconds) || 0);
    const total = ramps[ramps.length - 1].endSecond;
    for (const ramp of ramps) {
      if (safeElapsed <= ramp.endSecond) {
        const local = Math.min(ramp.durationSeconds, Math.max(0, safeElapsed - ramp.startSecond));
        const frac = local / ramp.durationSeconds;
        return {
          elapsedSeconds: safeElapsed,
          stepNumber: ramp.toStepNumber,
          stepElapsedSeconds: local,
          stepDurationSeconds: ramp.durationSeconds,
          targetSv: ramp.startSv + (ramp.endSv - ramp.startSv) * frac,
          targetAir: ramp.endAir,
          ratePerSecond: ramp.ratePerSecond,
          isCompleted: false,
        };
      }
    }
    const last = ramps[ramps.length - 1];
    return {
      elapsedSeconds: total,
      stepNumber: last.toStepNumber,
      stepElapsedSeconds: last.durationSeconds,
      stepDurationSeconds: last.durationSeconds,
      targetSv: last.endSv,
      targetAir: last.endAir,
      ratePerSecond: 0,
      isCompleted: safeElapsed > total,
    };
  }

  function formatRate(ratePerSec) {
    const r = Math.round(ratePerSec * 100) / 100;
    if (r > 0) return `+${r.toFixed(2)}°C/s`;
    if (r < 0) return `${r.toFixed(2)}°C/s`;
    return '恆溫';
  }

  // Application State
  const state = {
    mode: 'detecting', // 'bridge' | 'static'
    bridgeUrl: '',
    activeTab: 'dashboard',
    config: Object.assign(
      { ip: '192.168.1.100', port: 502, unitId: 1, dropAirPercent: 80, bridgeUrl: '' },
      safeLoad(STORAGE_KEYS.config, {})
    ),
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
    recipes: safeLoad(STORAGE_KEYS.recipes, DEFAULT_RECIPES),
    editingRecipe: null,
    batches: safeLoad(STORAGE_KEYS.batches, []),
    diagnostics: { txCount: 0, rxCount: 0, errorCount: 0, lastRttMs: 0, avgRttMs: 0 },
    packetLogs: [],
  };

  if (!Array.isArray(state.recipes) || state.recipes.length === 0) {
    state.recipes = clone(DEFAULT_RECIPES);
  }
  state.editingRecipe = clone(state.recipes[0]);

  // Built-in pure-browser simulator for GitHub Pages / standalone static mode
  const localSim = {
    timer: null,
    bt: 25.0,
    flags: 4, // FLAG_GATE_CLOSED
    lastCmd: 0,
    airflow: 50,
    manualSv: 190,
    manualAir: 50,
    totalSeconds: 0,
    stepSeconds: 0,
    stepNumber: 1,
    actualSv: 190,
    dropAir: 80,
    autoMode: false,
    recipeSteps: clone(state.editingRecipe.steps),
    logId: 1,
    addLog(direction, fnLabel, detail, rttMs) {
      if (direction === 'TX' || direction === 'RST') state.diagnostics.txCount += 1;
      if (direction === 'RX') state.diagnostics.rxCount += 1;
      if (direction === 'ERR') state.diagnostics.errorCount += 1;
      if (typeof rttMs === 'number') {
        state.diagnostics.lastRttMs = rttMs;
        state.diagnostics.avgRttMs = Math.round(
          state.diagnostics.avgRttMs ? state.diagnostics.avgRttMs * 0.8 + rttMs * 0.2 : rttMs
        );
      }
      state.packetLogs.unshift({
        id: this.logId++,
        timestampMs: Date.now(),
        direction,
        functionLabel: fnLabel,
        detail,
        rttMs: rttMs ?? null,
      });
      if (state.packetLogs.length > 50) state.packetLogs.pop();
    },
    start() {
      this.stop();
      state.isSimulationEnabled = true;
      state.connectionState = { status: 'connected', target: '瀏覽器示範模式', isSimulated: true, message: '' };
      this.recipeSteps = clone(state.editingRecipe.steps);
      this.addLog('INFO', 'SIM', '已啟動瀏覽器本機示範模式', 0);
      this.tick();
      this.timer = setInterval(() => this.tick(), 500);
    },
    stop() {
      if (this.timer) {
        clearInterval(this.timer);
        this.timer = null;
      }
    },
    tick() {
      const isRoasting = (this.flags & 1) !== 0;
      const isDropping = (this.flags & 2) !== 0;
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
            this.flags = (this.flags & ~3) | 4;
            this.autoMode = false;
            state.lockedRunMode = null;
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

      const targetMode = state.lockedRunMode || state.activeControlMode;
      const hist = targetMode === 'MANUAL' ? state.manualHistory : state.autoHistory;
      const now = Date.now();
      if (isRoasting || state.lockedRunMode) {
        const last = hist[hist.length - 1];
        if (!last || now - last.timestampMs >= 800 || this.totalSeconds !== last.elapsedSeconds) {
          hist.push({
            elapsedSeconds: this.totalSeconds,
            btCelsius: Number(this.bt.toFixed(1)),
            sv: this.manualSv,
            actualSv: targetMode === 'MANUAL' ? this.manualSv : this.actualSv,
            airflow: targetMode === 'MANUAL' ? this.manualAir : this.airflow,
            timestampMs: now,
          });
          if (hist.length > 3600) hist.shift();
        }
      }

      let ror = null;
      if ((isRoasting || state.lockedRunMode) && hist.length >= 3) {
        const ref = hist.find((s) => now - s.timestampMs <= 65000 && now - s.timestampMs >= 12000) || hist[0];
        const dt = (now - ref.timestampMs) / 1000;
        if (dt >= 5) ror = ((this.bt - ref.btCelsius) / dt) * 60;
      }

      state.telemetry = {
        hasData: true,
        btCelsius: Number(this.bt.toFixed(1)),
        statusFlags: this.flags,
        airflow: this.airflow,
        sv: this.manualSv,
        manualAirPercent: this.manualAir,
        totalSeconds: this.totalSeconds,
        stepSeconds: this.stepSeconds,
        stepNumber: this.stepNumber,
        actualSv: this.actualSv,
        dropAirReadback: this.dropAir,
        rorCelsiusPerMin: ror,
      };
      this.addLog('RX', 'SIM FC03', `BT=${this.bt.toFixed(1)}°C Flag=0x${this.flags.toString(16)}`, 3);
      render();
    },
    command(key) {
      const cmd = COMMANDS[key];
      if (!cmd) return;
      this.lastCmd = cmd.code;
      this.addLog('TX', 'SIM FC10', `脈衝: ${cmd.label} (${cmd.code} → 4098)`, 2);
      if (key === 'AUTO_START') {
        this.autoMode = true;
        this.recipeSteps = clone(state.editingRecipe.steps);
        this.totalSeconds = 0;
        this.stepSeconds = 0;
        this.stepNumber = 1;
        const pt = interpolateAt(this.recipeSteps, 0);
        this.actualSv = pt ? Math.round(pt.targetSv) : 185;
        this.airflow = pt ? Math.round(pt.targetAir) : 50;
        this.flags = ((this.flags & ~2) | 4) | 1;
        state.autoHistory = [];
        state.autoEvents = {};
        state.lockedRunMode = 'AUTO';
        state.activeControlMode = 'AUTO';
      } else if (key === 'AUTO_STOP') {
        this.autoMode = false;
        this.flags = (this.flags & ~3) | 4;
        if (state.lockedRunMode === 'AUTO') state.lockedRunMode = null;
      } else if (key === 'MANUAL_START') {
        this.autoMode = false;
        this.totalSeconds = 0;
        this.stepSeconds = 0;
        this.stepNumber = 1;
        this.actualSv = this.manualSv;
        this.airflow = this.manualAir;
        this.flags = ((this.flags & ~2) | 4) | 1;
        state.manualHistory = [];
        state.manualEvents = {};
        state.lockedRunMode = 'MANUAL';
        state.activeControlMode = 'MANUAL';
      } else if (key === 'MANUAL_STOP') {
        this.autoMode = false;
        this.flags = (this.flags & ~3) | 4;
        if (state.lockedRunMode === 'MANUAL') state.lockedRunMode = null;
      } else if (key === 'DROP_START' && (this.flags & 1) !== 0) {
        this.flags = (this.flags & ~4) | 2;
        this.airflow = this.dropAir;
      }
      setTimeout(() => {
        this.lastCmd = 0;
        this.addLog('RST', 'SIM FC10', '40ms 復歸: 0 → 4098', 2);
        renderPacketLogs();
      }, 40);
      showToast(`已執行「${cmd.label}」`, 'success');
      render();
    },
  };

  // DOM helpers
  const $ = (id) => document.getElementById(id);

  let toastTimer = null;
  function showToast(msg, kind = 'success') {
    const el = $('feedbackToast');
    el.textContent = msg;
    el.className = `feedback-toast show ${kind}`;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
      el.classList.remove('show');
    }, 2600);
  }

  let modalHandler = null;
  function openModal({ title, body, confirmText = '確認執行', destructive = false, showInput = false, placeholder = '', initialValue = '', onConfirm }) {
    $('modalTitle').textContent = title;
    $('modalBody').textContent = body;
    const btn = $('modalConfirm');
    btn.textContent = confirmText;
    btn.className = `btn sm ${destructive ? 'danger' : 'primary'}`;
    const inputWrap = $('modalInputWrap');
    const input = $('modalInput');
    if (showInput) {
      inputWrap.classList.remove('hidden');
      input.placeholder = placeholder;
      input.value = initialValue;
      setTimeout(() => input.focus(), 60);
    } else {
      inputWrap.classList.add('hidden');
    }
    modalHandler = () => {
      const val = showInput ? input.value : undefined;
      closeModal();
      onConfirm(val);
    };
    $('modalBackdrop').classList.remove('hidden');
  }

  function closeModal() {
    $('modalBackdrop').classList.add('hidden');
    modalHandler = null;
  }

  // Bridge API helper
  function getApiBase() {
    const custom = (state.config.bridgeUrl || '').trim().replace(/\/+$/, '');
    return custom || '';
  }

  async function apiRequest(path, method = 'GET', body = null) {
    const url = `${getApiBase()}${path}`;
    const opts = {
      method,
      headers: body ? { 'Content-Type': 'application/json' } : undefined,
      body: body ? JSON.stringify(body) : undefined,
    };
    const res = await fetch(url, opts);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return res.json();
  }

  let pollTimer = null;
  async function detectBackend() {
    try {
      const data = await apiRequest('/api/state');
      if (data && typeof data === 'object' && 'telemetry' in data) {
        state.mode = 'bridge';
        localSim.stop();
        applyBridgeState(data);
        startBridgePolling();
        return true;
      }
    } catch {
      // Static hosting (GitHub Pages) fallback
    }
    state.mode = 'static';
    stopBridgePolling();
    render();
    return false;
  }

  function startBridgePolling() {
    stopBridgePolling();
    pollTimer = setInterval(async () => {
      try {
        const data = await apiRequest('/api/state');
        applyBridgeState(data);
      } catch {
        // Keep last state briefly
      }
    }, 500);
  }

  function stopBridgePolling() {
    if (pollTimer) {
      clearInterval(pollTimer);
      pollTimer = null;
    }
  }

  function applyBridgeState(data) {
    if (data.connectionConfig) {
      state.config = Object.assign({}, state.config, data.connectionConfig);
    }
    if (data.connectionState) state.connectionState = data.connectionState;
    if (typeof data.isSimulationEnabled === 'boolean') state.isSimulationEnabled = data.isSimulationEnabled;
    if (data.activeControlMode) state.activeControlMode = data.activeControlMode;
    state.lockedRunMode = data.lockedRunMode || null;
    if (data.telemetry) {
      const first = !state.telemetry.hasData && data.telemetry.hasData;
      state.telemetry = data.telemetry;
      if (first) {
        state.manualSvDraft = clamp(data.telemetry.sv, 0, 250);
        state.manualAirDraft = clamp(data.telemetry.manualAirPercent, 0, 100);
      }
    }
    if (Array.isArray(data.manualHistory)) state.manualHistory = data.manualHistory;
    if (Array.isArray(data.autoHistory)) state.autoHistory = data.autoHistory;
    if (data.manualEvents) state.manualEvents = data.manualEvents;
    if (data.autoEvents) state.autoEvents = data.autoEvents;
    if (Array.isArray(data.recipes) && data.recipes.length > 0) {
      state.recipes = data.recipes;
      if (!state.editingRecipe || !state.recipes.some((r) => r.id === state.editingRecipe.id)) {
        if (!state.editingRecipe || state.editingRecipe.id !== 0) {
          state.editingRecipe = clone(state.recipes[0]);
        }
      }
    }
    if (Array.isArray(data.batches)) state.batches = data.batches;
    if (data.diagnostics) state.diagnostics = data.diagnostics;
    if (Array.isArray(data.packetLogs)) state.packetLogs = data.packetLogs;
    if (typeof data.manualSvDraft === 'number' && !isDraggingSv) state.manualSvDraft = data.manualSvDraft;
    if (typeof data.manualAirDraft === 'number' && !isDraggingAir) state.manualAirDraft = data.manualAirDraft;
    render();
  }

  let isDraggingSv = false;
  let isDraggingAir = false;

  // Actions
  async function handleConnect() {
    readConnectionInputs();
    safeSave(STORAGE_KEYS.config, state.config);
    if (state.mode === 'bridge' || getApiBase()) {
      const ok = state.mode === 'bridge' ? true : await detectBackend();
      if (ok) {
        try {
          const res = await apiRequest('/api/connect', 'POST', state.config);
          showToast(res.message || '已送出連線指令', res.ok === false ? 'failure' : 'success');
          return;
        } catch (err) {
          showToast('無法連線至橋接伺服器', 'failure');
          return;
        }
      }
    }
    showToast('靜態網頁無法直連 Port 502，請開啟「示範模式」或填入橋接伺服器網址', 'warning');
  }

  async function handleDisconnect() {
    if (state.mode === 'bridge') {
      await apiRequest('/api/disconnect', 'POST').catch(() => {});
      showToast('已中斷連線', 'success');
    } else {
      localSim.stop();
      state.isSimulationEnabled = false;
      state.lockedRunMode = null;
      state.connectionState = { status: 'disconnected', target: '', isSimulated: false, message: '' };
      showToast('已停止示範模式', 'success');
      render();
    }
  }

  async function handleToggleSim(enabled) {
    if (state.mode === 'bridge') {
      try {
        await apiRequest('/api/sim', 'POST', { enabled });
        showToast(enabled ? '已啟動示範模式' : '已切回實機連線模式', enabled ? 'warning' : 'success');
      } catch {
        showToast('切換示範模式失敗', 'failure');
      }
      return;
    }
    if (enabled) {
      localSim.start();
      showToast('已啟動瀏覽器示範模式', 'warning');
    } else {
      localSim.stop();
      state.isSimulationEnabled = false;
      state.lockedRunMode = null;
      state.connectionState = { status: 'disconnected', target: '', isSimulated: false, message: '' };
      state.telemetry.hasData = false;
      showToast('已關閉示範模式', 'success');
      render();
    }
  }

  async function handleToggleFault() {
    if (state.mode === 'bridge') {
      await apiRequest('/api/sim/fault', 'POST').catch(() => {});
      showToast('已切換變頻器異常警示', 'warning');
    } else {
      localSim.flags ^= 8;
      render();
      showToast('已切換變頻器異常警示', 'warning');
    }
  }

  async function executeCommand(key) {
    const cmd = COMMANDS[key];
    if (!cmd) return;
    if (state.connectionState.status !== 'connected') {
      showToast('請先連線烘豆機或開啟示範模式', 'warning');
      return;
    }
    if (state.mode === 'bridge') {
      try {
        const res = await apiRequest('/api/command', 'POST', { command: key });
        showToast(res.message || `已執行「${cmd.label}」`, res.ok === false ? 'warning' : 'success');
      } catch {
        showToast('指令傳送失敗', 'failure');
      }
    } else {
      localSim.command(key);
    }
  }

  function requestCommand(key) {
    const cmd = COMMANDS[key];
    if (!cmd) return;
    if (cmd.confirm) {
      openModal({
        title: `確認執行「${cmd.label}」？`,
        body: `確認後烘豆機將立即執行「${cmd.label}」40ms 脈衝操作，請留意現場安全。`,
        confirmText: '確認執行',
        destructive: cmd.destructive,
        onConfirm: () => executeCommand(key),
      });
    } else {
      executeCommand(key);
    }
  }

  async function handleSelectMode(mode) {
    if (state.lockedRunMode && state.lockedRunMode !== mode) {
      showToast(
        state.lockedRunMode === 'MANUAL' ? '手動烘焙執行中，已鎖定自動頁面' : '自動烘焙執行中，已鎖定手動頁面',
        'warning'
      );
      return;
    }
    state.activeControlMode = mode;
    if (state.mode === 'bridge') {
      await apiRequest('/api/mode', 'POST', { mode }).catch(() => {});
    }
    render();
  }

  async function applyManualSv() {
    const val = clamp(state.manualSvDraft, 0, 250);
    state.manualSvDraft = val;
    if (state.connectionState.status !== 'connected') {
      showToast('請先連線烘豆機', 'warning');
      return;
    }
    if (state.mode === 'bridge') {
      const res = await apiRequest('/api/manual/sv', 'POST', { value: val }).catch(() => ({ ok: false }));
      showToast(res.ok === false ? '設定溫度套用失敗' : `已套用手動設定溫度 ${val}°C`, res.ok === false ? 'failure' : 'success');
    } else {
      localSim.manualSv = val;
      if (!localSim.autoMode) localSim.actualSv = val;
      localSim.addLog('TX', 'SIM FC10', `手動 SV=${val}°C → 4100`, 2);
      showToast(`已套用手動設定溫度 ${val}°C`, 'success');
      render();
    }
  }

  async function applyManualAir() {
    const val = clamp(state.manualAirDraft, 0, 100);
    state.manualAirDraft = val;
    if (state.connectionState.status !== 'connected') {
      showToast('請先連線烘豆機', 'warning');
      return;
    }
    if (state.mode === 'bridge') {
      const res = await apiRequest('/api/manual/air', 'POST', { value: val }).catch(() => ({ ok: false }));
      showToast(res.ok === false ? '風量設定套用失敗' : `已套用手動風量 ${val}%`, res.ok === false ? 'failure' : 'success');
    } else {
      localSim.manualAir = val;
      if (!localSim.autoMode) localSim.airflow = val;
      localSim.addLog('TX', 'SIM FC10', `手動 AIR=${val}% → 4101`, 2);
      showToast(`已套用手動風量 ${val}%`, 'success');
      render();
    }
  }

  async function applyDropAir() {
    const val = clamp($('dropAirInput').value, 0, 100);
    state.config.dropAirPercent = val;
    safeSave(STORAGE_KEYS.config, state.config);
    if (state.connectionState.status !== 'connected') {
      showToast(`已儲存下豆風量 ${val}%`, 'warning');
      return;
    }
    if (state.mode === 'bridge') {
      const res = await apiRequest('/api/drop-air', 'POST', { value: val }).catch(() => ({ ok: false }));
      showToast(res.ok === false ? '下豆風量套用失敗' : `已套用下豆風量 ${val}%`, res.ok === false ? 'failure' : 'success');
    } else {
      localSim.dropAir = val;
      if ((localSim.flags & 2) !== 0) localSim.airflow = val;
      localSim.addLog('TX', 'SIM FC10', `下豆風量=${val}% → 4106`, 2);
      showToast(`已套用下豆風量 ${val}%`, 'success');
    }
  }

  async function markEvent(type) {
    if (!state.telemetry.hasData) {
      showToast('請先連線烘豆機後再標記事件', 'warning');
      return;
    }
    const labels = { YELLOWING: '轉黃', FIRST_CRACK: '一爆', DROP: '下豆' };
    if (state.mode === 'bridge') {
      await apiRequest('/api/events/mark', 'POST', { type }).catch(() => {});
    } else {
      const target = state.activeControlMode === 'MANUAL' ? state.manualEvents : state.autoEvents;
      target[type] = {
        type,
        elapsedSeconds: state.telemetry.totalSeconds,
        btCelsius: state.telemetry.btCelsius,
        recordedAtMs: Date.now(),
      };
    }
    showToast(`已標記${labels[type]}：${formatDuration(state.telemetry.totalSeconds)} / ${state.telemetry.btCelsius.toFixed(1)}°C`, 'success');
    render();
  }

  async function clearCurrentChart() {
    if (state.mode === 'bridge') {
      await apiRequest('/api/history/clear', 'POST').catch(() => {});
    } else {
      if (state.activeControlMode === 'MANUAL') {
        state.manualHistory = [];
        state.manualEvents = {};
      } else {
        state.autoHistory = [];
        state.autoEvents = {};
      }
      if (!state.lockedRunMode) {
        localSim.totalSeconds = 0;
        localSim.stepSeconds = 0;
        localSim.stepNumber = 1;
        localSim.bt = 25;
      }
    }
    showToast('已重設曲線與標記', 'success');
    render();
  }

  function computeDtr(events, samples, fallbackSec) {
    const fc = events && events.FIRST_CRACK;
    if (!fc) return null;
    const endSec = (events.DROP && events.DROP.elapsedSeconds) ||
      (samples.length ? samples[samples.length - 1].elapsedSeconds : fallbackSec);
    if (!endSec || endSec <= fc.elapsedSeconds) return null;
    return ((endSec - fc.elapsedSeconds) / endSec) * 100;
  }

  function promptSaveBatch() {
    openModal({
      title: '儲存本次烘焙紀錄',
      body: '輸入批次或豆種名稱，將儲存本次曲線與轉黃、一爆、下豆時間點。',
      confirmText: '儲存紀錄',
      showInput: true,
      placeholder: '例：衣索比亞 日曬 #01',
      onConfirm: async (name) => {
        const safeName = (name || '').trim() || '烘焙批次';
        if (state.mode === 'bridge') {
          const res = await apiRequest('/api/batches/save', 'POST', { batchName: safeName }).catch(() => ({ ok: false }));
          showToast(res.ok === false ? '尚無資料可供儲存' : `已儲存「${safeName}」`, res.ok === false ? 'warning' : 'success');
          return;
        }
        const events = state.activeControlMode === 'MANUAL' ? state.manualEvents : state.autoEvents;
        const samples = state.activeControlMode === 'MANUAL' ? state.manualHistory : state.autoHistory;
        if (!samples.length && !Object.keys(events).length) {
          showToast('尚無曲線資料可供儲存', 'warning');
          return;
        }
        const totalSec = (events.DROP && events.DROP.elapsedSeconds) ||
          (samples.length ? samples[samples.length - 1].elapsedSeconds : state.telemetry.totalSeconds);
        const dropTemp = (events.DROP && events.DROP.btCelsius) ||
          (samples.length ? samples[samples.length - 1].btCelsius : state.telemetry.btCelsius);
        const record = {
          id: Date.now(),
          batchName: safeName,
          recipeName: state.activeControlMode === 'MANUAL' ? '手動模式' : (state.editingRecipe ? state.editingRecipe.name : '自動模式'),
          createdAtMs: Date.now(),
          totalSeconds: totalSec,
          dropTempCelsius: dropTemp,
          yellowingSeconds: events.YELLOWING ? events.YELLOWING.elapsedSeconds : null,
          yellowingTempCelsius: events.YELLOWING ? events.YELLOWING.btCelsius : null,
          firstCrackSeconds: events.FIRST_CRACK ? events.FIRST_CRACK.elapsedSeconds : null,
          firstCrackTempCelsius: events.FIRST_CRACK ? events.FIRST_CRACK.btCelsius : null,
          dtrPercent: computeDtr(events, samples, totalSec),
          samplesSummary: samples.slice(-240),
        };
        state.batches.unshift(record);
        safeSave(STORAGE_KEYS.batches, state.batches);
        showToast(`已儲存烘焙紀錄「${safeName}」`, 'success');
        renderHistory();
      },
    });
  }

  function readConnectionInputs() {
    state.config.ip = ($('inputIp').value || '192.168.1.100').trim();
    state.config.port = clamp($('inputPort').value || 502, 1, 65535);
    state.config.unitId = clamp($('inputUnitId').value || 1, 0, 247);
    state.config.bridgeUrl = ($('inputBridgeUrl').value || '').trim();
  }

  // Recipe actions
  async function saveEditingRecipe() {
    if (!state.editingRecipe) return;
    state.editingRecipe.name = ($('recipeNameInput').value || '').trim() || '未命名配方';
    if (state.mode === 'bridge') {
      await apiRequest('/api/recipes/save', 'POST', state.editingRecipe).catch(() => {});
      showToast(`已儲存配方「${state.editingRecipe.name}」`, 'success');
      return;
    }
    const existingIdx = state.recipes.findIndex((r) => r.id === state.editingRecipe.id && r.id !== 0);
    if (existingIdx >= 0) {
      state.recipes[existingIdx] = clone(state.editingRecipe);
    } else {
      state.editingRecipe.id = Date.now();
      state.recipes.unshift(clone(state.editingRecipe));
    }
    safeSave(STORAGE_KEYS.recipes, state.recipes);
    showToast(`已儲存配方「${state.editingRecipe.name}」`, 'success');
    renderRecipes();
  }

  async function deleteEditingRecipe() {
    if (!state.editingRecipe || !state.editingRecipe.id) return;
    const id = state.editingRecipe.id;
    const name = state.editingRecipe.name;
    if (state.mode === 'bridge') {
      await apiRequest('/api/recipes/delete', 'POST', { id }).catch(() => {});
    } else {
      state.recipes = state.recipes.filter((r) => r.id !== id);
      safeSave(STORAGE_KEYS.recipes, state.recipes);
      state.editingRecipe = state.recipes[0] ? clone(state.recipes[0]) : createEmptyRecipe();
    }
    showToast(`已刪除配方「${name}」`, 'success');
    renderRecipes();
  }

  async function syncRecipeToPlc() {
    if (state.connectionState.status !== 'connected') {
      showToast('請先連線烘豆機再傳送配方', 'warning');
      return;
    }
    if (state.mode === 'bridge') {
      const res = await apiRequest('/api/recipe/sync', 'POST', {
        recipe: state.editingRecipe,
        dropAirPercent: state.config.dropAirPercent,
      }).catch(() => ({ ok: false }));
      showToast(res.ok === false ? '配方傳送失敗' : `已寫入配方「${state.editingRecipe.name}」至 PLC`, res.ok === false ? 'failure' : 'success');
    } else {
      localSim.recipeSteps = clone(state.editingRecipe.steps);
      localSim.dropAir = clamp($('dropAirInput').value, 0, 100);
      localSim.addLog('TX', 'SIM FC10', '同步配方 30 字組 → 6096..6125', 5);
      showToast(`已同步配方「${state.editingRecipe.name}」`, 'success');
    }
  }

  async function readRecipeFromPlc() {
    if (state.connectionState.status !== 'connected') {
      showToast('請先連線烘豆機', 'warning');
      return;
    }
    if (state.mode === 'bridge') {
      const res = await apiRequest('/api/recipe/read', 'POST').catch(() => null);
      if (res && Array.isArray(res.steps)) {
        state.editingRecipe = { id: 0, name: '設備現行配方', description: '從 PLC 讀回', steps: res.steps };
        showToast('已從 PLC 讀回現行配方', 'success');
        renderRecipes();
      } else {
        showToast('讀取配方失敗', 'failure');
      }
    } else {
      state.editingRecipe = { id: 0, name: '設備現行配方', description: '模擬讀回', steps: clone(localSim.recipeSteps) };
      localSim.addLog('RX', 'SIM FC03', '讀回配方 30 字組 ← 6096..6125', 4);
      showToast('已從示範模式讀回現行配方', 'success');
      renderRecipes();
    }
  }

  function createEmptyRecipe() {
    return {
      id: 0,
      name: '新烘焙配方',
      description: '10 步自動烘焙曲線',
      steps: Array.from({ length: 10 }, (_, i) => ({
        stepNumber: i + 1,
        sv: 0,
        timeSeconds: 0,
        airPercent: 0,
      })),
    };
  }

  // Canvas Curve Renderer
  function drawRoastCurve(canvas, samples, events, recipeSteps, compact = false) {
    if (!canvas) return;
    const rect = canvas.parentElement.getBoundingClientRect();
    const w = Math.max(200, Math.floor(rect.width));
    const h = Math.max(100, Math.floor(rect.height));
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    if (canvas.width !== w * dpr || canvas.height !== h * dpr) {
      canvas.width = w * dpr;
      canvas.height = h * dpr;
    }
    const ctx = canvas.getContext('2d');
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, w, h);

    const padL = compact ? 30 : 38;
    const padR = 10;
    const padT = 12;
    const padB = compact ? 18 : 24;
    const cw = w - padL - padR;
    const ch = h - padT - padB;

    const minTemp = 20;
    const maxTemp = 250;
    const ramps = recipeSteps ? buildRamps(recipeSteps) : [];
    const recipeTotal = ramps.length ? ramps[ramps.length - 1].endSecond : 0;
    const lastSampleSec = samples.length ? samples[samples.length - 1].elapsedSeconds : 0;
    const maxSec = Math.max(180, lastSampleSec, recipeTotal);

    const xOf = (sec) => padL + (sec / maxSec) * cw;
    const yOf = (temp) => padT + ch - ((temp - minTemp) / (maxTemp - minTemp)) * ch;

    // Gridlines
    ctx.strokeStyle = 'rgba(46, 58, 76, 0.45)';
    ctx.lineWidth = 1;
    ctx.fillStyle = '#6B788A';
    ctx.font = '10px ui-monospace, monospace';

    const tempTicks = compact ? [50, 150, 250] : [50, 100, 150, 200, 250];
    ctx.textAlign = 'right';
    ctx.textBaseline = 'middle';
    for (const t of tempTicks) {
      const y = yOf(t);
      ctx.beginPath();
      ctx.moveTo(padL, y);
      ctx.lineTo(padL + cw, y);
      ctx.stroke();
      ctx.fillText(`${t}°`, padL - 5, y);
    }

    const timeStep = maxSec > 900 ? 300 : maxSec > 480 ? 120 : 60;
    ctx.textAlign = 'center';
    ctx.textBaseline = 'top';
    for (let s = 0; s <= maxSec; s += timeStep) {
      const x = xOf(s);
      ctx.beginPath();
      ctx.moveTo(x, padT);
      ctx.lineTo(x, padT + ch);
      ctx.stroke();
      ctx.fillText(formatDuration(s), x, padT + ch + 4);
    }

    // Recipe ramp dashed target curve
    if (ramps.length) {
      ctx.save();
      ctx.strokeStyle = 'rgba(255, 214, 0, 0.55)';
      ctx.setLineDash([5, 4]);
      ctx.lineWidth = 1.6;
      ctx.beginPath();
      ctx.moveTo(xOf(ramps[0].startSecond), yOf(ramps[0].startSv));
      for (const r of ramps) {
        ctx.lineTo(xOf(r.endSecond), yOf(r.endSv));
      }
      ctx.stroke();
      ctx.setLineDash([]);
      ctx.fillStyle = '#FFD600';
      for (const r of ramps) {
        ctx.beginPath();
        ctx.arc(xOf(r.endSecond), yOf(r.endSv), 2.5, 0, Math.PI * 2);
        ctx.fill();
      }
      ctx.restore();
    }

    // Live SV line
    if (samples.length >= 2) {
      ctx.strokeStyle = '#00D1FF';
      ctx.lineWidth = 1.5;
      ctx.beginPath();
      samples.forEach((s, i) => {
        const x = xOf(s.elapsedSeconds);
        const y = yOf(s.actualSv ?? s.sv);
        if (i === 0) ctx.moveTo(x, y);
        else ctx.lineTo(x, y);
      });
      ctx.stroke();

      // Live BT line
      ctx.strokeStyle = '#FF8A00';
      ctx.lineWidth = 2.4;
      ctx.beginPath();
      samples.forEach((s, i) => {
        const x = xOf(s.elapsedSeconds);
        const y = yOf(s.btCelsius);
        if (i === 0) ctx.moveTo(x, y);
        else ctx.lineTo(x, y);
      });
      ctx.stroke();
    } else if (!ramps.length) {
      ctx.fillStyle = '#6B788A';
      ctx.font = '12px sans-serif';
      ctx.textAlign = 'center';
      ctx.textBaseline = 'middle';
      ctx.fillText('開始烘焙後即時繪製曲線', padL + cw / 2, padT + ch / 2);
    }

    // Milestone markers
    const eventMeta = {
      YELLOWING: { color: '#FFD600', label: '黃' },
      FIRST_CRACK: { color: '#FF6D00', label: '爆' },
      DROP: { color: '#00D1FF', label: '下' },
    };
    if (events) {
      Object.entries(events).forEach(([k, ev]) => {
        const meta = eventMeta[k];
        if (!meta || !ev) return;
        const x = xOf(ev.elapsedSeconds);
        const y = yOf(ev.btCelsius);
        ctx.strokeStyle = meta.color;
        ctx.lineWidth = 1;
        ctx.beginPath();
        ctx.moveTo(x, padT);
        ctx.lineTo(x, padT + ch);
        ctx.stroke();
        ctx.fillStyle = meta.color;
        ctx.beginPath();
        ctx.arc(x, y, 4.5, 0, Math.PI * 2);
        ctx.fill();
        ctx.font = 'bold 10px sans-serif';
        ctx.textAlign = 'center';
        ctx.textBaseline = 'bottom';
        ctx.fillText(meta.label, x, Math.max(padT + 10, y - 6));
      });
    }
  }

  // Rendering Functions
  function render() {
    const cs = state.connectionState;
    const isConnected = cs.status === 'connected';
    const isSim = isConnected && cs.isSimulated;
    const t = state.telemetry;
    const isRoasting = (t.statusFlags & 1) !== 0;
    const isDropping = (t.statusFlags & 2) !== 0;
    const isFault = (t.statusFlags & 8) !== 0;

    // Header
    const dot = $('statusDot');
    const pill = $('statusPill');
    dot.className = 'brand-dot';
    pill.className = 'status-pill';
    if (isSim) {
      dot.classList.add('simulated');
      pill.classList.add('simulated');
      $('statusText').textContent = '示範模式';
    } else if (isConnected) {
      dot.classList.add('connected');
      pill.classList.add('connected');
      $('statusText').textContent = '已連線';
    } else if (cs.status === 'connecting') {
      dot.classList.add('connecting');
      $('statusText').textContent = '連線中';
    } else if (cs.status === 'error') {
      dot.classList.add('error');
      pill.classList.add('error');
      $('statusText').textContent = '連線異常';
    } else {
      $('statusText').textContent = '未連線';
    }
    $('backendBadge').textContent = state.mode === 'bridge' ? 'BRIDGE' : 'LOCAL SIM';

    // Alerts
    $('vfdFaultBanner').classList.toggle('hidden', !isFault);
    $('connectPrompt').classList.toggle('hidden', isConnected);

    // Telemetry strip
    $('btValue').textContent = t.hasData ? t.btCelsius.toFixed(1) : '--.-';
    const rorEl = $('statRor');
    if (typeof t.rorCelsiusPerMin === 'number') {
      rorEl.textContent = `${t.rorCelsiusPerMin >= 0 ? '+' : ''}${t.rorCelsiusPerMin.toFixed(1)}°`;
      rorEl.className = `mini-stat-value ${t.rorCelsiusPerMin >= 0 ? 'text-green' : 'text-cyan'}`;
    } else {
      rorEl.textContent = '--.-°';
      rorEl.className = 'mini-stat-value text-muted';
    }
    const mode = state.activeControlMode;
    $('statSv').textContent = t.hasData ? `${mode === 'MANUAL' ? t.sv : t.actualSv}°` : '--°';
    $('statAir').textContent = t.hasData ? `${mode === 'MANUAL' ? t.manualAirPercent : t.airflow}%` : '--%';
    $('statTime').textContent = t.hasData ? formatDuration(t.totalSeconds) : '--:--';

    const activeHistory = mode === 'MANUAL' ? state.manualHistory : state.autoHistory;
    const activeEvents = mode === 'MANUAL' ? state.manualEvents : state.autoEvents;
    const dtr = computeDtr(activeEvents, activeHistory, t.totalSeconds);
    const dtrEl = $('statDtr');
    dtrEl.textContent = dtr !== null ? `${dtr.toFixed(1)}%` : '--.-%';
    dtrEl.className = `mini-stat-value ${dtr !== null ? 'text-fc' : 'text-muted'}`;

    // Milestones
    $('chartPointCount').textContent = `${activeHistory.length} 點`;
    const setChip = (btnId, valId, ev) => {
      const btn = $(btnId);
      btn.disabled = !t.hasData;
      btn.classList.toggle('active', Boolean(ev));
      $(valId).textContent = ev ? `${formatDuration(ev.elapsedSeconds)} ${ev.btCelsius.toFixed(0)}°` : '點擊標記';
    };
    setChip('btnMarkYellow', 'valYellow', activeEvents.YELLOWING);
    setChip('btnMarkFc', 'valFc', activeEvents.FIRST_CRACK);
    setChip('btnMarkDrop', 'valDrop', activeEvents.DROP);
    $('btnSaveBatch').disabled = !(t.hasData || activeHistory.length > 0 || Object.keys(activeEvents).length > 0);

    // Mode tabs & locking
    const manualLocked = state.lockedRunMode === 'AUTO';
    const autoLocked = state.lockedRunMode === 'MANUAL';
    $('btnModeManual').disabled = manualLocked;
    $('btnModeAuto').disabled = autoLocked;
    $('btnModeManual').classList.toggle('active', mode === 'MANUAL');
    $('btnModeAuto').classList.toggle('active', mode === 'AUTO');
    $('btnModeManual').textContent = manualLocked ? '手動模式 (鎖定)' : '手動模式';
    $('btnModeAuto').textContent = autoLocked ? '自動模式 (鎖定)' : '自動模式';
    $('manualPane').classList.toggle('hidden', mode !== 'MANUAL');
    $('autoPane').classList.toggle('hidden', mode !== 'AUTO');

    // LEDs
    $('ledRoasting').className = `led-pill ${isRoasting ? 'on-amber' : ''}`;
    $('ledDropping').className = `led-pill ${isDropping ? 'on-cyan' : ''}`;
    $('ledFault').className = `led-pill ${isFault ? 'on-red' : ''}`;

    // Manual buttons & sliders
    const startLocked = Boolean(state.lockedRunMode);
    $('btnManualStart').disabled = !isConnected || startLocked;
    $('btnManualStop').disabled = !isConnected;
    $('btnManualDropStart').disabled = !isConnected || (!isRoasting && !startLocked);
    $('btnApplySv').disabled = !isConnected;
    $('btnApplyAir').disabled = !isConnected;
    $('manualLockLabel').textContent = manualLocked ? '自動執行中 · 已鎖定' : startLocked ? '執行中 · 開始鍵鎖定' : '獨立手動控制';

    $('readbackSv').textContent = t.hasData ? `現行 ${t.sv}°C` : '現行 --';
    $('readbackAir').textContent = t.hasData ? `現行 ${t.manualAirPercent}%` : '現行 --';
    if (!isDraggingSv) {
      $('sliderSv').value = state.manualSvDraft;
      $('badgeSvDraft').textContent = `${state.manualSvDraft}°C`;
    }
    if (!isDraggingAir) {
      $('sliderAir').value = state.manualAirDraft;
      $('badgeAirDraft').textContent = `${state.manualAirDraft}%`;
    }

    // Auto panel
    $('btnAutoStart').disabled = !isConnected || startLocked;
    $('btnAutoStop').disabled = !isConnected;
    $('btnAutoDropStart').disabled = !isConnected || (!isRoasting && !startLocked);
    $('autoLockLabel').textContent = autoLocked ? '手動執行中 · 已鎖定' : startLocked ? '執行中 · 開始鍵鎖定' : '依平滑配方執行';

    const recipeSteps = state.editingRecipe ? state.editingRecipe.steps : [];
    const ramps = buildRamps(recipeSteps);
    const totalDur = ramps.length ? ramps[ramps.length - 1].endSecond : 0;
    const interp = interpolateAt(recipeSteps, t.totalSeconds);
    $('autoRecipeName').textContent = `目前配方：${state.editingRecipe ? state.editingRecipe.name : '--'}`;
    $('autoRecipeTotal').textContent = `總時長 ${formatDuration(totalDur)}`;
    const pct = totalDur > 0 ? Math.min(100, (t.totalSeconds / totalDur) * 100) : 0;
    $('autoProgressFill').style.width = `${pct.toFixed(1)}%`;
    $('autoStepNo').textContent = interp ? `第 ${interp.stepNumber} 步` : '--';
    $('autoTargetSv').textContent = interp ? `${interp.targetSv.toFixed(1)}°C` : '--°C';
    $('autoTargetAir').textContent = interp ? `${Math.round(interp.targetAir)}%` : '--%';

    // Live chart
    if (state.activeTab === 'dashboard') {
      drawRoastCurve(
        $('liveChartCanvas'),
        activeHistory,
        activeEvents,
        mode === 'AUTO' ? recipeSteps : null,
        false
      );
    }

    // Connection screen state
    $('bridgeTypeLabel').textContent = state.mode === 'bridge' ? '橋接 / 內嵌伺服器' : '靜態瀏覽器模式';
    $('toggleSimMode').checked = state.isSimulationEnabled;
    $('simCard').classList.toggle('sim-active', state.isSimulationEnabled);
    $('simFaultWrap').classList.toggle('hidden', !state.isSimulationEnabled);
    const connBtn = $('btnConnectToggle');
    if (isConnected) {
      connBtn.textContent = '中斷連線';
      connBtn.className = 'btn danger';
    } else {
      connBtn.textContent = '連線烘豆機';
      connBtn.className = 'btn primary';
    }
    const errBanner = $('connErrorBanner');
    if (cs.status === 'error' && cs.message) {
      errBanner.textContent = cs.message;
      errBanner.classList.remove('hidden');
    } else {
      errBanner.classList.add('hidden');
    }

    // Diagnostics & packets
    $('histBatchCount').textContent = `${state.batches.length} 批`;
    $('histLastRtt').textContent = `${state.diagnostics.lastRttMs || 0} ms`;
    $('histAvgRtt').textContent = `${state.diagnostics.avgRttMs || 0} ms`;
    $('diagTxRx').textContent = `TX ${state.diagnostics.txCount} / RX ${state.diagnostics.rxCount} / ERR ${state.diagnostics.errorCount}`;

    if (state.activeTab === 'connection') {
      renderPacketLogs();
    }
  }

  function renderPacketLogs() {
    const list = $('packetLogList');
    list.textContent = '';
    if (!state.packetLogs.length) {
      const empty = document.createElement('div');
      empty.className = 'text-muted';
      empty.style.cssText = 'padding:10px;text-align:center;';
      empty.textContent = '尚無通訊封包';
      list.appendChild(empty);
      return;
    }
    state.packetLogs.slice(0, 30).forEach((entry) => {
      const row = document.createElement('div');
      row.className = 'packet-item';

      const meta = document.createElement('div');
      meta.className = 'packet-meta';
      const dir = document.createElement('span');
      dir.className = `dir-${entry.direction}`;
      dir.textContent = `[${entry.direction}] ${entry.functionLabel}`;
      const rtt = document.createElement('span');
      rtt.className = 'text-muted';
      rtt.textContent = entry.rttMs !== null && entry.rttMs !== undefined ? `${entry.rttMs} ms` : '';
      meta.append(dir, rtt);

      const detail = document.createElement('div');
      detail.style.color = '#9BA8BA';
      detail.textContent = entry.detail || '';

      row.append(meta, detail);
      list.appendChild(row);
    });
  }

  function renderRecipes() {
    const pills = $('recipePills');
    pills.textContent = '';
    state.recipes.forEach((r) => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `recipe-pill ${state.editingRecipe && r.id === state.editingRecipe.id ? 'active' : ''}`;
      btn.textContent = r.name;
      btn.addEventListener('click', () => {
        state.editingRecipe = clone(r);
        renderRecipes();
        render();
      });
      pills.appendChild(btn);
    });

    const er = state.editingRecipe || createEmptyRecipe();
    state.editingRecipe = er;
    $('recipeNameInput').value = er.name || '';
    $('dropAirInput').value = state.config.dropAirPercent ?? 80;
    const ramps = buildRamps(er.steps);
    const total = ramps.length ? ramps[ramps.length - 1].endSecond : 0;
    $('recipeSummaryLabel').textContent = `總計 ${formatDuration(total)}`;

    const tbody = $('recipeStepsBody');
    tbody.textContent = '';
    er.steps.forEach((step, idx) => {
      const tr = document.createElement('tr');
      const tdNo = document.createElement('td');
      tdNo.className = 'mono text-muted';
      tdNo.textContent = `#${step.stepNumber}`;

      const makeInput = (field, min, max) => {
        const td = document.createElement('td');
        const input = document.createElement('input');
        input.type = 'number';
        input.className = 'recipe-num-input';
        input.min = min;
        input.max = max;
        input.value = step[field];
        input.addEventListener('change', () => {
          er.steps[idx][field] = clamp(input.value, min, max);
          input.value = er.steps[idx][field];
          drawRoastCurve($('recipePreviewCanvas'), [], {}, er.steps, true);
          const nextRamps = buildRamps(er.steps);
          const nextTotal = nextRamps.length ? nextRamps[nextRamps.length - 1].endSecond : 0;
          $('recipeSummaryLabel').textContent = `總計 ${formatDuration(nextTotal)}`;
          const slopeCell = tr.lastElementChild;
          const ramp = nextRamps.find((x) => x.toStepNumber === step.stepNumber);
          slopeCell.textContent = ramp ? formatRate(ramp.ratePerSecond) : '--';
        });
        td.appendChild(input);
        return td;
      };

      const tdSlope = document.createElement('td');
      tdSlope.className = 'mono card-subtitle';
      const ramp = ramps.find((x) => x.toStepNumber === step.stepNumber);
      tdSlope.textContent = ramp ? formatRate(ramp.ratePerSecond) : '--';

      tr.append(tdNo, makeInput('sv', 0, 250), makeInput('timeSeconds', 0, 3600), makeInput('airPercent', 0, 100), tdSlope);
      tbody.appendChild(tr);
    });

    if (state.activeTab === 'recipes') {
      drawRoastCurve($('recipePreviewCanvas'), [], {}, er.steps, true);
    }
  }

  function renderHistory() {
    const container = $('batchListContainer');
    container.textContent = '';
    if (!state.batches.length) {
      const empty = document.createElement('div');
      empty.className = 'card empty-state';
      empty.textContent = '尚無已儲存的烘焙紀錄。在「即時監控」標記轉黃、一爆與下豆後，點擊右下角儲存按鈕即可保存。';
      container.appendChild(empty);
      return;
    }

    state.batches.forEach((b) => {
      const card = document.createElement('div');
      card.className = 'card';

      const header = document.createElement('div');
      header.className = 'card-header';
      const info = document.createElement('div');
      const title = document.createElement('h3');
      title.className = 'card-title';
      title.textContent = b.batchName;
      const sub = document.createElement('div');
      sub.className = 'card-subtitle';
      sub.textContent = `${formatDateTime(b.createdAtMs)} · ${b.recipeName === '手動模式' ? '手動模式' : `使用配方：${b.recipeName}`}`;
      info.append(title, sub);

      const delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'btn outline-danger sm';
      delBtn.textContent = '刪除';
      delBtn.addEventListener('click', () => {
        openModal({
          title: '刪除此筆烘焙紀錄？',
          body: '刪除後將無法復原。',
          confirmText: '刪除',
          destructive: true,
          onConfirm: async () => {
            if (state.mode === 'bridge') {
              await apiRequest('/api/batches/delete', 'POST', { id: b.id }).catch(() => {});
            } else {
              state.batches = state.batches.filter((x) => x.id !== b.id);
              safeSave(STORAGE_KEYS.batches, state.batches);
              renderHistory();
            }
            showToast('已刪除烘焙紀錄', 'success');
          },
        });
      });
      header.append(info, delBtn);

      const grid = document.createElement('div');
      grid.className = 'milestone-grid-4';
      const makePill = (label, color, time, temp) => {
        const pill = document.createElement('div');
        pill.className = 'ms-pill';
        const l = document.createElement('div');
        l.className = 'ms-label';
        l.style.color = color;
        l.textContent = label;
        const tm = document.createElement('div');
        tm.className = 'ms-time';
        tm.textContent = time;
        const tp = document.createElement('div');
        tp.className = 'ms-temp';
        tp.textContent = temp;
        pill.append(l, tm, tp);
        return pill;
      };
      grid.append(
        makePill('轉黃', '#FFD600', b.yellowingSeconds != null ? formatDuration(b.yellowingSeconds) : '--:--', b.yellowingTempCelsius != null ? `${Number(b.yellowingTempCelsius).toFixed(1)}°` : '--'),
        makePill('一爆', '#FF6D00', b.firstCrackSeconds != null ? formatDuration(b.firstCrackSeconds) : '--:--', b.firstCrackTempCelsius != null ? `${Number(b.firstCrackTempCelsius).toFixed(1)}°` : '--'),
        makePill('下豆', '#00D1FF', formatDuration(b.totalSeconds), `${Number(b.dropTempCelsius || 0).toFixed(1)}°`),
        makePill('發展率', '#FF8A00', b.dtrPercent != null ? `${Number(b.dtrPercent).toFixed(1)}%` : '--%', 'DTR')
      );

      card.append(header, grid);
      if (Array.isArray(b.samplesSummary) && b.samplesSummary.length >= 2) {
        const wrap = document.createElement('div');
        wrap.className = 'chart-wrap compact';
        const canvas = document.createElement('canvas');
        wrap.appendChild(canvas);
        card.appendChild(wrap);
        const evMap = {};
        if (b.yellowingSeconds != null && b.yellowingTempCelsius != null) {
          evMap.YELLOWING = { elapsedSeconds: b.yellowingSeconds, btCelsius: b.yellowingTempCelsius };
        }
        if (b.firstCrackSeconds != null && b.firstCrackTempCelsius != null) {
          evMap.FIRST_CRACK = { elapsedSeconds: b.firstCrackSeconds, btCelsius: b.firstCrackTempCelsius };
        }
        evMap.DROP = { elapsedSeconds: b.totalSeconds, btCelsius: b.dropTempCelsius };
        requestAnimationFrame(() => drawRoastCurve(canvas, b.samplesSummary, evMap, null, true));
      }
      container.appendChild(card);
    });
  }

  function switchTab(tab) {
    state.activeTab = tab;
    document.querySelectorAll('.nav-btn').forEach((btn) => {
      btn.classList.toggle('active', btn.dataset.tab === tab);
    });
    document.querySelectorAll('.tab-panel').forEach((panel) => {
      panel.classList.toggle('active', panel.id === `tab-${tab}`);
    });
    if (tab === 'recipes') renderRecipes();
    if (tab === 'history') renderHistory();
    render();
  }

  function bindEvents() {
    document.querySelectorAll('.nav-btn').forEach((btn) => {
      btn.addEventListener('click', () => switchTab(btn.dataset.tab));
    });
    $('statusPill').addEventListener('click', () => switchTab('connection'));
    $('connectPrompt').addEventListener('click', () => switchTab('connection'));
    $('btnGotoRecipes').addEventListener('click', () => switchTab('recipes'));

    // Mode tabs
    $('btnModeManual').addEventListener('click', () => handleSelectMode('MANUAL'));
    $('btnModeAuto').addEventListener('click', () => handleSelectMode('AUTO'));

    // Commands
    $('btnManualStart').addEventListener('click', () => requestCommand('MANUAL_START'));
    $('btnManualStop').addEventListener('click', () => requestCommand('MANUAL_STOP'));
    $('btnManualDropStart').addEventListener('click', () => requestCommand('DROP_START'));
    $('btnAutoStart').addEventListener('click', () => requestCommand('AUTO_START'));
    $('btnAutoStop').addEventListener('click', () => requestCommand('AUTO_STOP'));
    $('btnAutoDropStart').addEventListener('click', () => requestCommand('DROP_START'));

    // Milestones
    $('btnMarkYellow').addEventListener('click', () => markEvent('YELLOWING'));
    $('btnMarkFc').addEventListener('click', () => markEvent('FIRST_CRACK'));
    $('btnMarkDrop').addEventListener('click', () => markEvent('DROP'));
    $('btnSaveBatch').addEventListener('click', promptSaveBatch);
    $('btnClearChart').addEventListener('click', clearCurrentChart);

    // Sliders & Steppers
    const sliderSv = $('sliderSv');
    sliderSv.addEventListener('pointerdown', () => { isDraggingSv = true; });
    sliderSv.addEventListener('pointerup', () => { isDraggingSv = false; });
    sliderSv.addEventListener('input', () => {
      state.manualSvDraft = clamp(sliderSv.value, 0, 250);
      $('badgeSvDraft').textContent = `${state.manualSvDraft}°C`;
    });

    const sliderAir = $('sliderAir');
    sliderAir.addEventListener('pointerdown', () => { isDraggingAir = true; });
    sliderAir.addEventListener('pointerup', () => { isDraggingAir = false; });
    sliderAir.addEventListener('input', () => {
      state.manualAirDraft = clamp(sliderAir.value, 0, 100);
      $('badgeAirDraft').textContent = `${state.manualAirDraft}%`;
    });

    $('badgeSvDraft').addEventListener('click', () => {
      openModal({
        title: '輸入目標溫度 SV',
        body: '範圍 0 ~ 250 °C',
        confirmText: '確定',
        showInput: true,
        initialValue: String(state.manualSvDraft),
        onConfirm: (val) => {
          state.manualSvDraft = clamp(val, 0, 250);
          render();
        },
      });
    });

    $('badgeAirDraft').addEventListener('click', () => {
      openModal({
        title: '輸入風量 AIR',
        body: '範圍 0 ~ 100 %',
        confirmText: '確定',
        showInput: true,
        initialValue: String(state.manualAirDraft),
        onConfirm: (val) => {
          state.manualAirDraft = clamp(val, 0, 100);
          render();
        },
      });
    });

    document.querySelectorAll('.step-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        const delta = Number(btn.dataset.delta || 0);
        if (btn.dataset.target === 'sv') {
          state.manualSvDraft = clamp(state.manualSvDraft + delta, 0, 250);
        } else {
          state.manualAirDraft = clamp(state.manualAirDraft + delta, 0, 100);
        }
        render();
      });
    });

    $('btnApplySv').addEventListener('click', applyManualSv);
    $('btnApplyAir').addEventListener('click', applyManualAir);

    // Recipes
    $('btnNewRecipe').addEventListener('click', () => {
      state.editingRecipe = createEmptyRecipe();
      renderRecipes();
    });
    $('btnSaveRecipe').addEventListener('click', saveEditingRecipe);
    $('btnDeleteRecipe').addEventListener('click', deleteEditingRecipe);
    $('btnSyncRecipe').addEventListener('click', syncRecipeToPlc);
    $('btnReadRecipe').addEventListener('click', readRecipeFromPlc);
    $('btnApplyDropAir').addEventListener('click', applyDropAir);

    // History export
    $('btnExportBatches').addEventListener('click', () => {
      const blob = new Blob([JSON.stringify(state.batches, null, 2)], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `roastlink-batches-${new Date().toISOString().slice(0, 10)}.json`;
      a.click();
      URL.revokeObjectURL(url);
      showToast('已匯出烘焙紀錄 JSON', 'success');
    });

    // Connection
    $('inputIp').value = state.config.ip || '192.168.1.100';
    $('inputPort').value = state.config.port || 502;
    $('inputUnitId').value = state.config.unitId ?? 1;
    $('inputBridgeUrl').value = state.config.bridgeUrl || '';

    $('btnSaveConfig').addEventListener('click', () => {
      readConnectionInputs();
      safeSave(STORAGE_KEYS.config, state.config);
      showToast('已儲存連線設定', 'success');
      if (state.config.bridgeUrl) detectBackend();
    });
    $('btnConnectToggle').addEventListener('click', () => {
      if (state.connectionState.status === 'connected') handleDisconnect();
      else handleConnect();
    });
    $('toggleSimMode').addEventListener('change', (e) => handleToggleSim(e.target.checked));
    $('btnToggleFault').addEventListener('click', handleToggleFault);

    // Modal
    $('modalCancel').addEventListener('click', closeModal);
    $('modalConfirm').addEventListener('click', () => {
      if (modalHandler) modalHandler();
    });
    $('modalBackdrop').addEventListener('click', (e) => {
      if (e.target === $('modalBackdrop')) closeModal();
    });

    window.addEventListener('resize', () => {
      render();
      if (state.activeTab === 'recipes') {
        drawRoastCurve($('recipePreviewCanvas'), [], {}, state.editingRecipe.steps, true);
      }
    });
  }

  // PWA Service Worker & Add-to-Home-Screen Support
  let deferredInstallPrompt = null;
  function initPwa() {
    if ('serviceWorker' in navigator && (location.protocol === 'https:' || location.hostname === 'localhost' || location.hostname === '127.0.0.1')) {
      navigator.serviceWorker.register('./sw.js').catch(() => {});
    }
    const btn = $('btnInstallPwa');
    const hint = $('pwaInstallHint');
    const isStandalone = window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true;
    if (isStandalone && hint) {
      hint.textContent = '目前已在桌面獨立 App 模式中運作。';
    }
    window.addEventListener('beforeinstallprompt', (e) => {
      e.preventDefault();
      deferredInstallPrompt = e;
      if (btn) btn.classList.remove('hidden');
    });
    if (btn) {
      btn.addEventListener('click', async () => {
        if (!deferredInstallPrompt) return;
        deferredInstallPrompt.prompt();
        const choice = await deferredInstallPrompt.userChoice.catch(() => null);
        if (choice && choice.outcome === 'accepted') {
          showToast('已加入手機主畫面', 'success');
          btn.classList.add('hidden');
        }
        deferredInstallPrompt = null;
      });
    }
    window.addEventListener('appinstalled', () => {
      if (btn) btn.classList.add('hidden');
      if (hint) hint.textContent = '已成功安裝到手機主畫面！';
      showToast('已安裝 RoastLink 網頁版', 'success');
    });
  }

  // Boot
  bindEvents();
  initPwa();
  renderRecipes();
  render();
  detectBackend();
})();
