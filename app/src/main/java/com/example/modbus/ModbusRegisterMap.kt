package com.example.modbus

/**
 * Pure Kotlin Modbus TCP protocol constants and frame codec for the Coffee Roaster PLC.
 */
object ModbusRegisterMap {
    const val DEFAULT_PORT = 502
    const val DEFAULT_UNIT_ID = 1
    const val DEFAULT_IP = "192.168.1.100"
    const val DEFAULT_DROP_AIR = 80
    const val PULSE_RESET_DELAY_MS = 40L

    // Function Codes
    const val FC_READ_HOLDING_REGISTERS = 0x03
    const val FC_WRITE_MULTIPLE_REGISTERS = 0x10

    // Base Polling Address (4096..4106 = 11 words including drop airflow % at 4106)
    const val POLL_START_ADDRESS = 4096
    const val POLL_WORDS_STANDARD = 10
    const val POLL_WORDS_WITH_DROP_AIR = 11

    // Register Offsets from 4096
    const val OFFSET_BT_X10 = 0          // 4096: Bean Temp * 10
    const val OFFSET_STATUS_FLAGS = 1    // 4097: Bitmask flags
    const val OFFSET_COMMAND = 2         // 4098: Pulse command register
    const val OFFSET_AIR = 3             // 4099: Current airflow
    const val OFFSET_SV = 4              // 4100: SV / Manual SV
    const val OFFSET_MANUAL_AIR = 5      // 4101: Manual AIR %
    const val OFFSET_TOTAL_SECONDS = 6   // 4102: Total roast seconds
    const val OFFSET_STEP_SECONDS = 7    // 4103: Current step seconds
    const val OFFSET_STEP_NUMBER = 8     // 4104: Current step number
    const val OFFSET_ACTUAL_SV = 9       // 4105: Actual active SV
    const val OFFSET_DROP_AIR = 10       // 4106: Drop airflow % setting (0..100)

    // Write Addresses
    const val ADDR_COMMAND = 4098
    const val ADDR_MANUAL_SV = 4100
    const val ADDR_MANUAL_AIR = 4101
    const val ADDR_DROP_AIR = 4106
    const val ADDR_RECIPE_START = 6096

    // Recipe layout: 10 steps x [SV, TIME, AIR] = 30 holding registers
    const val RECIPE_STEP_COUNT = 10
    const val RECIPE_WORDS_PER_STEP = 3
    const val RECIPE_TOTAL_WORDS = RECIPE_STEP_COUNT * RECIPE_WORDS_PER_STEP // 30

    // Value Clamping Bounds
    const val MIN_SV = 0
    const val MAX_SV = 250
    const val MIN_AIR = 0
    const val MAX_AIR = 100
    const val MIN_STEP_TIME = 0
    const val MAX_STEP_TIME = 3600

    // Status Flag Bitmasks (Register 4097 / +1)
    const val FLAG_ROASTING = 1          // bit 0
    const val FLAG_GATE_OPEN = 2         // bit 1 (dropping / discharge active)
    const val FLAG_GATE_CLOSED = 4       // bit 2 (discharge closed)
    const val FLAG_VFD_FAULT = 8         // bit 3

    // Pulse Command Values (Register 4098 / +2) — reset to 0 after 40ms
    const val CMD_RESET = 0
    const val CMD_AUTO_START = 4
    const val CMD_AUTO_STOP = 8
    const val CMD_MANUAL_START = 32
    const val CMD_MANUAL_STOP = 64
    const val CMD_DROP_START = 128

    const val MBAP_HEADER_SIZE = 7
    const val MAX_MODBUS_READ_WORDS = 125
    const val MAX_MODBUS_WRITE_WORDS = 123

    fun buildReadHoldingRegistersRequest(
        transactionId: Int,
        unitId: Int,
        startAddress: Int,
        quantity: Int
    ): ByteArray {
        require(quantity in 1..MAX_MODBUS_READ_WORDS) {
            "Read quantity out of range: $quantity"
        }
        val frame = ByteArray(12)
        // MBAP Header (Transaction ID, Protocol ID=0x0000, Length=6, Unit ID)
        frame[0] = ((transactionId ushr 8) and 0xFF).toByte()
        frame[1] = (transactionId and 0xFF).toByte()
        frame[2] = 0x00
        frame[3] = 0x00
        frame[4] = 0x00
        frame[5] = 0x06
        frame[6] = (unitId and 0xFF).toByte()
        // PDU
        frame[7] = FC_READ_HOLDING_REGISTERS.toByte()
        frame[8] = ((startAddress ushr 8) and 0xFF).toByte()
        frame[9] = (startAddress and 0xFF).toByte()
        frame[10] = ((quantity ushr 8) and 0xFF).toByte()
        frame[11] = (quantity and 0xFF).toByte()
        return frame
    }

    fun buildWriteMultipleRegistersRequest(
        transactionId: Int,
        unitId: Int,
        startAddress: Int,
        values: IntArray
    ): ByteArray {
        require(values.size in 1..MAX_MODBUS_WRITE_WORDS) {
            "Write quantity out of range: ${values.size}"
        }
        val byteCount = values.size * 2
        val pduLength = 6 + byteCount // FC(1) + Addr(2) + Qty(2) + ByteCount(1) + Data
        val mbapLength = 1 + pduLength // UnitID(1) + PDU
        val frame = ByteArray(MBAP_HEADER_SIZE + pduLength)

        frame[0] = ((transactionId ushr 8) and 0xFF).toByte()
        frame[1] = (transactionId and 0xFF).toByte()
        frame[2] = 0x00
        frame[3] = 0x00
        frame[4] = ((mbapLength ushr 8) and 0xFF).toByte()
        frame[5] = (mbapLength and 0xFF).toByte()
        frame[6] = (unitId and 0xFF).toByte()

        frame[7] = FC_WRITE_MULTIPLE_REGISTERS.toByte()
        frame[8] = ((startAddress ushr 8) and 0xFF).toByte()
        frame[9] = (startAddress and 0xFF).toByte()
        frame[10] = ((values.size ushr 8) and 0xFF).toByte()
        frame[11] = (values.size and 0xFF).toByte()
        frame[12] = (byteCount and 0xFF).toByte()

        var idx = 13
        for (value in values) {
            val u16 = value and 0xFFFF
            frame[idx++] = ((u16 ushr 8) and 0xFF).toByte()
            frame[idx++] = (u16 and 0xFF).toByte()
        }
        return frame
    }

    fun parseReadHoldingRegistersResponse(
        expectedTransactionId: Int,
        expectedQuantity: Int,
        mbapHeader: ByteArray,
        pdu: ByteArray
    ): IntArray {
        validateTransactionId(expectedTransactionId, mbapHeader)
        if (pdu.isEmpty()) throw ModbusProtocolException("空的 Modbus 回應 PDU")
        val fc = pdu[0].toInt() and 0xFF
        if (fc == (FC_READ_HOLDING_REGISTERS or 0x80)) {
            val exCode = if (pdu.size >= 2) pdu[1].toInt() and 0xFF else -1
            throw ModbusExceptionResponse(fc, exCode)
        }
        if (fc != FC_READ_HOLDING_REGISTERS) {
            throw ModbusProtocolException("非預期功能碼: 0x${fc.toString(16).uppercase()}")
        }
        if (pdu.size < 2) throw ModbusProtocolException("FC 0x03 回應長度不足")
        val byteCount = pdu[1].toInt() and 0xFF
        val expectedBytes = expectedQuantity * 2
        if (byteCount != expectedBytes || pdu.size < 2 + expectedBytes) {
            throw ModbusProtocolException("暫存器位元組數不符: 預期 $expectedBytes，實際 $byteCount")
        }
        val result = IntArray(expectedQuantity)
        for (i in 0 until expectedQuantity) {
            val hi = pdu[2 + i * 2].toInt() and 0xFF
            val lo = pdu[3 + i * 2].toInt() and 0xFF
            result[i] = (hi shl 8) or lo
        }
        return result
    }

    fun parseWriteMultipleRegistersResponse(
        expectedTransactionId: Int,
        expectedStartAddress: Int,
        expectedQuantity: Int,
        mbapHeader: ByteArray,
        pdu: ByteArray
    ) {
        validateTransactionId(expectedTransactionId, mbapHeader)
        if (pdu.isEmpty()) throw ModbusProtocolException("空的 Modbus 回應 PDU")
        val fc = pdu[0].toInt() and 0xFF
        if (fc == (FC_WRITE_MULTIPLE_REGISTERS or 0x80)) {
            val exCode = if (pdu.size >= 2) pdu[1].toInt() and 0xFF else -1
            throw ModbusExceptionResponse(fc, exCode)
        }
        if (fc != FC_WRITE_MULTIPLE_REGISTERS) {
            throw ModbusProtocolException("非預期功能碼: 0x${fc.toString(16).uppercase()}")
        }
        if (pdu.size < 5) throw ModbusProtocolException("FC 0x10 回應長度不足")
        val echoAddr = ((pdu[1].toInt() and 0xFF) shl 8) or (pdu[2].toInt() and 0xFF)
        val echoQty = ((pdu[3].toInt() and 0xFF) shl 8) or (pdu[4].toInt() and 0xFF)
        if (echoAddr != expectedStartAddress || echoQty != expectedQuantity) {
            throw ModbusProtocolException(
                "FC 0x10 回應確認不符: addr=$echoAddr (預期 $expectedStartAddress), qty=$echoQty (預期 $expectedQuantity)"
            )
        }
    }

    private fun validateTransactionId(expectedTransactionId: Int, mbapHeader: ByteArray) {
        if (mbapHeader.size < MBAP_HEADER_SIZE) {
            throw ModbusProtocolException("MBAP 標頭長度錯誤: ${mbapHeader.size}")
        }
        val rxTid = ((mbapHeader[0].toInt() and 0xFF) shl 8) or (mbapHeader[1].toInt() and 0xFF)
        val protocolId = ((mbapHeader[2].toInt() and 0xFF) shl 8) or (mbapHeader[3].toInt() and 0xFF)
        if (protocolId != 0) {
            throw ModbusProtocolException("無效的 Modbus TCP Protocol ID: $protocolId")
        }
        if (rxTid != (expectedTransactionId and 0xFFFF)) {
            throw ModbusProtocolException("Transaction ID 不符: RX=$rxTid, 預期=${expectedTransactionId and 0xFFFF}")
        }
    }

    fun packRecipeRegisters(steps: List<RecipeStep>): IntArray {
        val values = IntArray(RECIPE_TOTAL_WORDS)
        for (i in 0 until RECIPE_STEP_COUNT) {
            val step = steps.getOrNull(i) ?: RecipeStep(stepNumber = i + 1, sv = 0, timeSeconds = 0, airPercent = 0)
            values[i * 3] = step.sv.coerceIn(MIN_SV, MAX_SV)
            values[i * 3 + 1] = step.timeSeconds.coerceIn(MIN_STEP_TIME, MAX_STEP_TIME)
            values[i * 3 + 2] = step.airPercent.coerceIn(MIN_AIR, MAX_AIR)
        }
        return values
    }

    fun unpackRecipeRegisters(rawRegisters: IntArray): List<RecipeStep> {
        return (0 until RECIPE_STEP_COUNT).map { i ->
            val base = i * 3
            val sv = rawRegisters.getOrElse(base) { 0 }.coerceIn(MIN_SV, MAX_SV)
            val time = rawRegisters.getOrElse(base + 1) { 0 }.coerceIn(MIN_STEP_TIME, MAX_STEP_TIME)
            val air = rawRegisters.getOrElse(base + 2) { 0 }.coerceIn(MIN_AIR, MAX_AIR)
            RecipeStep(stepNumber = i + 1, sv = sv, timeSeconds = time, airPercent = air)
        }
    }

    fun exceptionDescription(code: Int): String = when (code) {
        0x01 -> "0x01 不支援的功能碼 (Illegal Function)"
        0x02 -> "0x02 位址越界 (Illegal Data Address) — 請確認 PLC 是否支援 4096~4106 (10/11 字組)"
        0x03 -> "0x03 無效的資料值 (Illegal Data Value)"
        0x04 -> "0x04 PLC 裝置故障 (Server Device Failure)"
        0x05 -> "0x05 已確認處理中 (Acknowledge)"
        0x06 -> "0x06 PLC 忙碌中 (Server Device Busy)"
        0x0A -> "0x0A 閘道路徑不可用 (Gateway Path Unavailable)"
        0x0B -> "0x0B 目標裝置無回應 (Gateway Target Failed)"
        else -> "0x${code.toString(16).uppercase()} 未知 Modbus 異常碼"
    }

    fun formatHexBytes(bytes: ByteArray): String =
        bytes.joinToString(" ") { b -> "%02X".format(b.toInt() and 0xFF) }

    fun toSignedShort(unsignedWord: Int): Int =
        (unsignedWord and 0xFFFF).toShort().toInt()
}

open class ModbusProtocolException(message: String) : Exception(message)

class ModbusExceptionResponse(
    val functionCode: Int,
    val exceptionCode: Int
) : ModbusProtocolException(
    "Modbus 例外回應 (FC=0x${functionCode.toString(16).uppercase()}): ${ModbusRegisterMap.exceptionDescription(exceptionCode)}"
)
