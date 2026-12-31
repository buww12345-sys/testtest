package com.example.modbus

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/**
 * Native raw TCP Socket Modbus TCP client supporting FC 0x03 and FC 0x10.
 * All socket transactions are serialized via a [Mutex] so polling never collides
 * with control writes or 40ms pulse-reset sequences.
 */
class ModbusTcpClient(
    private val onPacketLog: (PacketDirection, String, String, String, Long?) -> Unit
) {
    private val mutex = Mutex()
    private val transactionCounter = AtomicInteger(1)

    @Volatile
    private var socket: Socket? = null
    @Volatile
    private var pendingSocket: Socket? = null
    private var inputStream: DataInputStream? = null
    private var outputStream: OutputStream? = null
    private var activeConfig: ConnectionConfig? = null

    val isConnected: Boolean
        get() = socket?.let { it.isConnected && !it.isClosed } == true

    suspend fun connect(config: ConnectionConfig): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            closeInternal()
            try {
                val targetSocket = Socket()
                pendingSocket = targetSocket
                targetSocket.tcpNoDelay = true
                targetSocket.soTimeout = config.readTimeoutMs
                targetSocket.connect(
                    InetSocketAddress(config.ip.trim(), config.port),
                    config.connectTimeoutMs
                )
                pendingSocket = null
                socket = targetSocket
                inputStream = DataInputStream(targetSocket.getInputStream())
                outputStream = targetSocket.getOutputStream()
                activeConfig = config
                onPacketLog(
                    PacketDirection.INFO,
                    "TCP OPEN",
                    "${config.ip.trim()}:${config.port}",
                    "已建立原生 TCP 連線 (Unit ID=${config.unitId})",
                    null
                )
                Result.success(Unit)
            } catch (e: Exception) {
                closeInternal()
                val msg = when (e) {
                    is java.net.SocketTimeoutException -> "TCP 連線逾時 (${config.ip}:${config.port})"
                    is java.net.UnknownHostException -> "找不到主機位址: ${config.ip}"
                    is java.net.ConnectException -> "無法連線至 ${config.ip}:${config.port} (請確認 PLC 電源與網路)"
                    else -> e.message ?: "TCP 連線失敗"
                }
                onPacketLog(PacketDirection.ERR, "TCP ERR", "${config.ip}:${config.port}", msg, null)
                Result.failure(IOException(msg, e))
            }
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        forceClose()
        mutex.withLock {
            closeInternal()
        }
    }

    /**
     * Immediately closes any active or in-flight TCP socket without waiting on [mutex].
     * Unblocks hanging Socket.connect() or DataInputStream.readFully() calls immediately.
     */
    fun forceClose() {
        val hadActive = socket != null || pendingSocket != null
        try { pendingSocket?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        try { inputStream?.close() } catch (_: Exception) {}
        try { outputStream?.close() } catch (_: Exception) {}
        pendingSocket = null
        if (hadActive) {
            onPacketLog(PacketDirection.INFO, "TCP CLOSE", "", "已中斷 TCP 連線", null)
        }
    }

    suspend fun readHoldingRegisters(
        unitId: Int,
        startAddress: Int,
        quantity: Int
    ): Result<IntArray> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val out = outputStream
            val input = inputStream
            if (out == null || input == null || !isConnected) {
                return@withLock Result.failure(IOException("尚未連線至 PLC"))
            }
            val tid = nextTransactionId()
            val request = ModbusRegisterMap.buildReadHoldingRegistersRequest(
                transactionId = tid,
                unitId = unitId,
                startAddress = startAddress,
                quantity = quantity
            )
            val startNanos = System.nanoTime()
            try {
                out.write(request)
                out.flush()
                onPacketLog(
                    PacketDirection.TX,
                    "FC 0x03",
                    ModbusRegisterMap.formatHexBytes(request),
                    "讀取 $startAddress (共 $quantity 字組, TID=$tid)",
                    null
                )
                val (mbap, pdu) = readResponseFrame(input)
                val rttMs = (System.nanoTime() - startNanos) / 1_000_000L
                val rawFull = mbap + pdu
                val values = ModbusRegisterMap.parseReadHoldingRegistersResponse(
                    expectedTransactionId = tid,
                    expectedQuantity = quantity,
                    mbapHeader = mbap,
                    pdu = pdu
                )
                onPacketLog(
                    PacketDirection.RX,
                    "FC 0x03",
                    ModbusRegisterMap.formatHexBytes(rawFull),
                    "成功讀取 $quantity 字組 ($startAddress..${startAddress + quantity - 1})",
                    rttMs
                )
                Result.success(values)
            } catch (e: ModbusExceptionResponse) {
                val rttMs = (System.nanoTime() - startNanos) / 1_000_000L
                onPacketLog(
                    PacketDirection.ERR,
                    "EX 0x${e.exceptionCode.toString(16).uppercase()}",
                    "",
                    e.message ?: "Modbus 例外",
                    rttMs
                )
                Result.failure(e)
            } catch (e: Exception) {
                val msg = e.message ?: "讀取失敗"
                onPacketLog(PacketDirection.ERR, "FC 0x03", "", msg, null)
                if (e is IOException) {
                    closeInternal()
                }
                Result.failure(e)
            }
        }
    }

    suspend fun writeMultipleRegisters(
        unitId: Int,
        startAddress: Int,
        values: IntArray,
        label: String = "寫入 $startAddress (${values.size} 字組)",
        directionTag: PacketDirection = PacketDirection.TX
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeMultipleRegistersUnlocked(unitId, startAddress, values, label, directionTag)
        }
    }

    /**
     * Executes the required PLC pulse command sequence on register 4098:
     * 1) FC 0x10 write [commandCode] to 4098
     * 2) Wait 40ms
     * 3) FC 0x10 write [0] to 4098 (auto-reset)
     * Holds the mutex for the full sequence so polling never interrupts the 40ms pulse.
     */
    suspend fun sendPulseCommand(
        unitId: Int,
        commandCode: Int,
        commandLabel: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val writeResult = writeMultipleRegistersUnlocked(
                unitId = unitId,
                startAddress = ModbusRegisterMap.ADDR_COMMAND,
                values = intArrayOf(commandCode),
                label = "指令脈衝: $commandLabel ($commandCode → 4098)",
                directionTag = PacketDirection.TX
            )
            if (writeResult.isFailure) return@withLock writeResult

            delay(ModbusRegisterMap.PULSE_RESET_DELAY_MS)

            val resetResult = writeMultipleRegistersUnlocked(
                unitId = unitId,
                startAddress = ModbusRegisterMap.ADDR_COMMAND,
                values = intArrayOf(ModbusRegisterMap.CMD_RESET),
                label = "40ms 復歸: 0 → 4098",
                directionTag = PacketDirection.RST
            )
            resetResult
        }
    }

    private fun writeMultipleRegistersUnlocked(
        unitId: Int,
        startAddress: Int,
        values: IntArray,
        label: String,
        directionTag: PacketDirection
    ): Result<Unit> {
        val out = outputStream
        val input = inputStream
        if (out == null || input == null || !isConnected) {
            return Result.failure(IOException("尚未連線至 PLC"))
        }
        val tid = nextTransactionId()
        val request = ModbusRegisterMap.buildWriteMultipleRegistersRequest(
            transactionId = tid,
            unitId = unitId,
            startAddress = startAddress,
            values = values
        )
        val startNanos = System.nanoTime()
        return try {
            out.write(request)
            out.flush()
            onPacketLog(
                directionTag,
                "FC 0x10",
                ModbusRegisterMap.formatHexBytes(request),
                "$label (TID=$tid)",
                null
            )
            val (mbap, pdu) = readResponseFrame(input)
            val rttMs = (System.nanoTime() - startNanos) / 1_000_000L
            ModbusRegisterMap.parseWriteMultipleRegistersResponse(
                expectedTransactionId = tid,
                expectedStartAddress = startAddress,
                expectedQuantity = values.size,
                mbapHeader = mbap,
                pdu = pdu
            )
            onPacketLog(
                PacketDirection.RX,
                "FC 0x10",
                ModbusRegisterMap.formatHexBytes(mbap + pdu),
                "確認寫入 $startAddress (${values.size} 字組)",
                rttMs
            )
            Result.success(Unit)
        } catch (e: ModbusExceptionResponse) {
            val rttMs = (System.nanoTime() - startNanos) / 1_000_000L
            onPacketLog(
                PacketDirection.ERR,
                "EX 0x${e.exceptionCode.toString(16).uppercase()}",
                "",
                e.message ?: "Modbus 例外",
                rttMs
            )
            Result.failure(e)
        } catch (e: Exception) {
            val msg = e.message ?: "寫入失敗"
            onPacketLog(PacketDirection.ERR, "FC 0x10", "", msg, null)
            if (e is IOException) {
                closeInternal()
            }
            Result.failure(e)
        }
    }

    private fun readResponseFrame(input: DataInputStream): Pair<ByteArray, ByteArray> {
        val mbap = ByteArray(ModbusRegisterMap.MBAP_HEADER_SIZE)
        input.readFully(mbap)
        val remainingLength = ((mbap[4].toInt() and 0xFF) shl 8) or (mbap[5].toInt() and 0xFF)
        if (remainingLength < 2 || remainingLength > 260) {
            throw ModbusProtocolException("無效的 MBAP Length: $remainingLength")
        }
        val pduLength = remainingLength - 1 // subtract Unit ID byte already read
        val pdu = ByteArray(pduLength)
        input.readFully(pdu)
        return mbap to pdu
    }

    private fun nextTransactionId(): Int = transactionCounter.getAndIncrement() and 0xFFFF

    private fun closeInternal() {
        try { pendingSocket?.close() } catch (_: Exception) {}
        try { inputStream?.close() } catch (_: Exception) {}
        try { outputStream?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        pendingSocket = null
        inputStream = null
        outputStream = null
        socket = null
        activeConfig = null
    }
}
