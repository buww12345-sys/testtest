package com.example.modbus

data class ConnectionConfig(
    val ip: String = ModbusRegisterMap.DEFAULT_IP,
    val port: Int = ModbusRegisterMap.DEFAULT_PORT,
    val unitId: Int = ModbusRegisterMap.DEFAULT_UNIT_ID,
    val dropAirPercent: Int = ModbusRegisterMap.DEFAULT_DROP_AIR,
    val pollWordCount: Int = ModbusRegisterMap.POLL_WORDS_WITH_DROP_AIR, // Fixed 11 words (4096..4106)
    val pollIntervalMs: Long = 500L, // Fixed standard polling interval
    val connectTimeoutMs: Int = 2500,
    val readTimeoutMs: Int = 2000
) {
    val isValidIp: Boolean
        get() = ip.trim().isNotEmpty() && !ip.contains(" ")

    val isValidPort: Boolean
        get() = port in 1..65535

    val isValidUnitId: Boolean
        get() = unitId in 0..247

    val isValidDropAir: Boolean
        get() = dropAirPercent in ModbusRegisterMap.MIN_AIR..ModbusRegisterMap.MAX_AIR
}

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val target: String) : ConnectionState
    data class Connected(val target: String, val isSimulated: Boolean) : ConnectionState
    data class Error(val message: String, val isAddressOutOfBounds: Boolean = false) : ConnectionState
}

enum class RoasterCommand(
    val code: Int,
    val label: String,
    val requiresConfirmation: Boolean,
    val isDestructive: Boolean = false
) {
    AUTO_START(ModbusRegisterMap.CMD_AUTO_START, "自動開始", true, false),
    AUTO_STOP(ModbusRegisterMap.CMD_AUTO_STOP, "自動停止", true, true),
    MANUAL_START(ModbusRegisterMap.CMD_MANUAL_START, "手動開始", false, false),
    MANUAL_STOP(ModbusRegisterMap.CMD_MANUAL_STOP, "手動停止", false, true),
    DROP_START(ModbusRegisterMap.CMD_DROP_START, "下豆開始", true, false)
}

enum class ControlMode(val label: String) {
    MANUAL("手動模式"),
    AUTO("自動模式")
}

data class RoasterTelemetry(
    val hasData: Boolean = false,
    val rawRegisters: List<Int> = emptyList(),
    val btCelsius: Double = 0.0,
    val statusFlags: Int = 0,
    val commandRegister: Int = 0,
    val airflow: Int = 0,
    val sv: Int = 0,
    val manualAirPercent: Int = 0,
    val totalSeconds: Int = 0,
    val stepSeconds: Int = 0,
    val stepNumber: Int = 0,
    val actualSv: Int = 0,
    val dropAirReadback: Int? = null,
    val rorCelsiusPerMin: Double? = null,
    val lastUpdatedMs: Long = 0L
) {
    val isRoasting: Boolean get() = (statusFlags and ModbusRegisterMap.FLAG_ROASTING) != 0
    val isDropping: Boolean get() = (statusFlags and ModbusRegisterMap.FLAG_GATE_OPEN) != 0
    val isGateClosed: Boolean get() = (statusFlags and ModbusRegisterMap.FLAG_GATE_CLOSED) != 0
    val isVfdFault: Boolean get() = (statusFlags and ModbusRegisterMap.FLAG_VFD_FAULT) != 0
}

data class TelemetrySample(
    val elapsedSeconds: Int,
    val btCelsius: Double,
    val sv: Int,
    val actualSv: Int,
    val airflow: Int,
    val timestampMs: Long
)

enum class PacketDirection {
    TX, RX, RST, ERR, INFO
}

data class PacketLogEntry(
    val id: Long,
    val timestampMs: Long,
    val direction: PacketDirection,
    val functionLabel: String,
    val hexPayload: String,
    val detail: String,
    val rttMs: Long? = null
)

data class DiagnosticsStats(
    val txCount: Long = 0,
    val rxCount: Long = 0,
    val errorCount: Long = 0,
    val lastRttMs: Long = 0,
    val avgRttMs: Long = 0,
    val lastError: String? = null
)

data class RecipeStep(
    val stepNumber: Int,
    val sv: Int,
    val timeSeconds: Int,
    val airPercent: Int
)

data class RoastRecipe(
    val id: Long = 0,
    val name: String,
    val description: String = "",
    val steps: List<RecipeStep>,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val totalDurationSeconds: Int
        get() = steps.sumOf { it.timeSeconds }
}

enum class RoastEventType(val label: String, val shortLabel: String) {
    YELLOWING("轉黃點", "轉黃"),
    FIRST_CRACK("一爆點", "一爆"),
    DROP("下豆點", "下豆")
}

data class RoastEvent(
    val type: RoastEventType,
    val elapsedSeconds: Int,
    val btCelsius: Double,
    val recordedAtMs: Long = System.currentTimeMillis()
)

data class RoastBatchRecord(
    val id: Long = 0,
    val batchName: String,
    val recipeName: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val totalSeconds: Int,
    val dropTempCelsius: Double,
    val yellowingSeconds: Int?,
    val yellowingTempCelsius: Double?,
    val firstCrackSeconds: Int?,
    val firstCrackTempCelsius: Double?,
    val dtrPercent: Double?,
    val samplesSummary: List<TelemetrySample> = emptyList()
)

sealed interface OperationFeedback {
    data class Success(val message: String, val timestampMs: Long = System.currentTimeMillis()) : OperationFeedback
    data class Warning(val message: String, val timestampMs: Long = System.currentTimeMillis()) : OperationFeedback
    data class Failure(val message: String, val timestampMs: Long = System.currentTimeMillis()) : OperationFeedback
}
