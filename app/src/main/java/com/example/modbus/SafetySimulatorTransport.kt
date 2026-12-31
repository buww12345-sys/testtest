package com.example.modbus

import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Isolated offline safety-bench simulator for UI & protocol verification
 * when a live physical coffee roaster PLC is not reachable.
 * Never active unless explicitly toggled ON by the operator.
 */
class SafetySimulatorTransport(
    private val onPacketLog: (PacketDirection, String, String, String, Long?) -> Unit
) {
    private var btCelsius = 25.0
    private var statusFlags = ModbusRegisterMap.FLAG_GATE_CLOSED
    private var lastCommand = 0
    private var airflow = 50
    private var manualSv = 195
    private var manualAir = 50
    private var totalSeconds = 0
    private var stepSeconds = 0
    private var stepNumber = 1
    private var actualSv = 195
    private var dropAirPercent = ModbusRegisterMap.DEFAULT_DROP_AIR
    private var autoMode = false
    private var lastTickMs = System.currentTimeMillis()
    private val recipeRegisters = IntArray(ModbusRegisterMap.RECIPE_TOTAL_WORDS)

    init {
        val defaultSteps = listOf(
            RecipeStep(1, 185, 90, 40),
            RecipeStep(2, 165, 90, 45),
            RecipeStep(3, 178, 90, 50),
            RecipeStep(4, 190, 90, 60),
            RecipeStep(5, 198, 75, 65),
            RecipeStep(6, 205, 75, 75),
            RecipeStep(7, 210, 60, 80),
            RecipeStep(8, 214, 45, 85),
            RecipeStep(9, 216, 30, 90),
            RecipeStep(10, 0, 0, 0)
        )
        ModbusRegisterMap.packRecipeRegisters(defaultSteps).copyInto(recipeRegisters)
    }

    fun pollHoldingRegisters(unitId: Int, wordCount: Int): IntArray {
        val now = System.currentTimeMillis()
        val dtSec = ((now - lastTickMs).coerceIn(100L, 2000L)) / 1000.0
        lastTickMs = now

        val isRoasting = (statusFlags and ModbusRegisterMap.FLAG_ROASTING) != 0
        if (isRoasting) {
            totalSeconds += 1
            stepSeconds += 1
            if (autoMode) {
                val recipeSteps = ModbusRegisterMap.unpackRecipeRegisters(recipeRegisters)
                val ramps = RecipeCurveMath.buildRamps(recipeSteps)
                val point = RecipeCurveMath.interpolateAt(recipeSteps, totalSeconds)
                if (ramps.isNotEmpty() && point != null && !point.isCompleted) {
                    stepNumber = point.stepNumber
                    stepSeconds = point.stepElapsedSeconds
                    val targetSvExact = point.targetSv
                    actualSv = targetSvExact.roundToInt()
                    airflow = if ((statusFlags and ModbusRegisterMap.FLAG_GATE_OPEN) != 0) {
                        dropAirPercent
                    } else {
                        point.targetAir.roundToInt()
                    }
                    // Simulate steady 2°C/sec max temperature rise/fall toward the recipe setpoint
                    val diff = targetSvExact - btCelsius
                    val delta = diff.coerceIn(-2.0, 2.0)
                    val jitter = Random.nextDouble(-0.08, 0.08)
                    btCelsius = (btCelsius + delta + jitter).coerceIn(25.0, 260.0)
                } else {
                    statusFlags = (statusFlags and ModbusRegisterMap.FLAG_ROASTING.inv() and ModbusRegisterMap.FLAG_GATE_OPEN.inv()) or ModbusRegisterMap.FLAG_GATE_CLOSED
                    autoMode = false
                }
            } else {
                actualSv = manualSv
                airflow = if ((statusFlags and ModbusRegisterMap.FLAG_GATE_OPEN) != 0) {
                    dropAirPercent
                } else {
                    manualAir
                }
                // Simulate steady 2°C/sec max temperature rise/fall toward manual SV
                val diff = actualSv - btCelsius
                val delta = diff.coerceIn(-2.0, 2.0)
                val jitter = Random.nextDouble(-0.08, 0.08)
                btCelsius = (btCelsius + delta + jitter).coerceIn(25.0, 260.0)
            }
        } else {
            // Ambient cooling back toward room temperature (25°C) when not roasting
            val coolingTarget = 25.0
            val diff = coolingTarget - btCelsius
            btCelsius = (btCelsius + diff * 0.02 * dtSec).coerceIn(25.0, 260.0)
        }

        val req = ModbusRegisterMap.buildReadHoldingRegistersRequest(
            transactionId = 1,
            unitId = unitId,
            startAddress = ModbusRegisterMap.POLL_START_ADDRESS,
            quantity = wordCount
        )
        onPacketLog(
            PacketDirection.TX,
            "SIM FC03",
            ModbusRegisterMap.formatHexBytes(req),
            "[模擬] 讀取 4096 ($wordCount 字組)",
            null
        )

        val base = intArrayOf(
            (btCelsius * 10.0).toInt().coerceIn(0, 3500),
            statusFlags,
            lastCommand,
            airflow,
            manualSv,
            manualAir,
            totalSeconds,
            stepSeconds,
            stepNumber,
            actualSv,
            dropAirPercent
        )
        val sliced = base.copyOfRange(0, wordCount.coerceIn(1, base.size))
        val previewHex = sliced.joinToString(" ") { "%04X".format(it and 0xFFFF) }
        onPacketLog(
            PacketDirection.RX,
            "SIM FC03",
            previewHex,
            "[模擬] BT=${"%.1f".format(btCelsius)}°C Flag=0x${statusFlags.toString(16)}",
            4L
        )
        return sliced
    }

    suspend fun sendPulseCommand(unitId: Int, commandCode: Int, label: String) {
        val req = ModbusRegisterMap.buildWriteMultipleRegistersRequest(
            transactionId = 2,
            unitId = unitId,
            startAddress = ModbusRegisterMap.ADDR_COMMAND,
            values = intArrayOf(commandCode)
        )
        onPacketLog(
            PacketDirection.TX,
            "SIM FC10",
            ModbusRegisterMap.formatHexBytes(req),
            "[模擬] 指令脈衝: $label ($commandCode → 4098)",
            null
        )
        lastCommand = commandCode
        when (commandCode) {
            ModbusRegisterMap.CMD_AUTO_START -> {
                autoMode = true
                stepNumber = 1
                stepSeconds = 0
                totalSeconds = 0
                val recipeSteps = ModbusRegisterMap.unpackRecipeRegisters(recipeRegisters)
                val startPoint = RecipeCurveMath.interpolateAt(recipeSteps, 0)
                val startSvExact = startPoint?.targetSv ?: recipeRegisters[0].toDouble()
                actualSv = startSvExact.roundToInt()
                airflow = startPoint?.targetAir?.roundToInt() ?: recipeRegisters[2]
                statusFlags = ((statusFlags and ModbusRegisterMap.FLAG_GATE_OPEN.inv()) or ModbusRegisterMap.FLAG_GATE_CLOSED) or ModbusRegisterMap.FLAG_ROASTING
            }
            ModbusRegisterMap.CMD_AUTO_STOP -> {
                autoMode = false
                statusFlags = (statusFlags and ModbusRegisterMap.FLAG_ROASTING.inv() and ModbusRegisterMap.FLAG_GATE_OPEN.inv()) or ModbusRegisterMap.FLAG_GATE_CLOSED
            }
            ModbusRegisterMap.CMD_MANUAL_START -> {
                autoMode = false
                stepNumber = 1
                stepSeconds = 0
                totalSeconds = 0
                actualSv = manualSv
                airflow = manualAir
                statusFlags = ((statusFlags and ModbusRegisterMap.FLAG_GATE_OPEN.inv()) or ModbusRegisterMap.FLAG_GATE_CLOSED) or ModbusRegisterMap.FLAG_ROASTING
            }
            ModbusRegisterMap.CMD_MANUAL_STOP -> {
                autoMode = false
                statusFlags = (statusFlags and ModbusRegisterMap.FLAG_ROASTING.inv() and ModbusRegisterMap.FLAG_GATE_OPEN.inv()) or ModbusRegisterMap.FLAG_GATE_CLOSED
            }
            ModbusRegisterMap.CMD_DROP_START -> {
                if ((statusFlags and ModbusRegisterMap.FLAG_ROASTING) != 0) {
                    statusFlags = (statusFlags and ModbusRegisterMap.FLAG_GATE_CLOSED.inv()) or ModbusRegisterMap.FLAG_GATE_OPEN
                    airflow = dropAirPercent
                }
            }
        }
        delay(ModbusRegisterMap.PULSE_RESET_DELAY_MS)
        lastCommand = 0
        val resetReq = ModbusRegisterMap.buildWriteMultipleRegistersRequest(
            transactionId = 3,
            unitId = unitId,
            startAddress = ModbusRegisterMap.ADDR_COMMAND,
            values = intArrayOf(0)
        )
        onPacketLog(
            PacketDirection.RST,
            "SIM FC10",
            ModbusRegisterMap.formatHexBytes(resetReq),
            "[模擬] 40ms 復歸: 0 → 4098",
            3L
        )
    }

    fun writeManualSv(unitId: Int, sv: Int) {
        manualSv = sv.coerceIn(ModbusRegisterMap.MIN_SV, ModbusRegisterMap.MAX_SV)
        if (!autoMode) actualSv = manualSv
        val req = ModbusRegisterMap.buildWriteMultipleRegistersRequest(
            transactionId = 4,
            unitId = unitId,
            startAddress = ModbusRegisterMap.ADDR_MANUAL_SV,
            values = intArrayOf(manualSv)
        )
        onPacketLog(
            PacketDirection.TX,
            "SIM FC10",
            ModbusRegisterMap.formatHexBytes(req),
            "[模擬] 手動 SV=$manualSv°C → 4100",
            3L
        )
    }

    fun writeManualAir(unitId: Int, air: Int) {
        manualAir = air.coerceIn(ModbusRegisterMap.MIN_AIR, ModbusRegisterMap.MAX_AIR)
        if (!autoMode) airflow = manualAir
        val req = ModbusRegisterMap.buildWriteMultipleRegistersRequest(
            transactionId = 5,
            unitId = unitId,
            startAddress = ModbusRegisterMap.ADDR_MANUAL_AIR,
            values = intArrayOf(manualAir)
        )
        onPacketLog(
            PacketDirection.TX,
            "SIM FC10",
            ModbusRegisterMap.formatHexBytes(req),
            "[模擬] 手動 AIR=$manualAir% → 4101",
            3L
        )
    }

    fun writeDropAir(unitId: Int, airPercent: Int) {
        dropAirPercent = airPercent.coerceIn(
            ModbusRegisterMap.MIN_AIR,
            ModbusRegisterMap.MAX_AIR
        )
        if ((statusFlags and ModbusRegisterMap.FLAG_GATE_OPEN) != 0) {
            airflow = dropAirPercent
        }
        val req = ModbusRegisterMap.buildWriteMultipleRegistersRequest(
            transactionId = 6,
            unitId = unitId,
            startAddress = ModbusRegisterMap.ADDR_DROP_AIR,
            values = intArrayOf(dropAirPercent)
        )
        onPacketLog(
            PacketDirection.TX,
            "SIM FC10",
            ModbusRegisterMap.formatHexBytes(req),
            "[模擬] 下豆風量=$dropAirPercent% → 4106",
            3L
        )
    }

    fun writeRecipe(unitId: Int, steps: List<RecipeStep>) {
        val packed = ModbusRegisterMap.packRecipeRegisters(steps)
        packed.copyInto(recipeRegisters)
        val req = ModbusRegisterMap.buildWriteMultipleRegistersRequest(
            transactionId = 7,
            unitId = unitId,
            startAddress = ModbusRegisterMap.ADDR_RECIPE_START,
            values = packed
        )
        onPacketLog(
            PacketDirection.TX,
            "SIM FC10",
            ModbusRegisterMap.formatHexBytes(req.copyOf(minOf(24, req.size))) + " … (${req.size}B)",
            "[模擬] 同步配方 30 字組 → 6096..6125",
            6L
        )
    }

    fun readRecipe(unitId: Int): List<RecipeStep> {
        val req = ModbusRegisterMap.buildReadHoldingRegistersRequest(
            transactionId = 8,
            unitId = unitId,
            startAddress = ModbusRegisterMap.ADDR_RECIPE_START,
            quantity = ModbusRegisterMap.RECIPE_TOTAL_WORDS
        )
        onPacketLog(
            PacketDirection.RX,
            "SIM FC03",
            ModbusRegisterMap.formatHexBytes(req),
            "[模擬] 讀回配方 30 字組 ← 6096..6125",
            5L
        )
        return ModbusRegisterMap.unpackRecipeRegisters(recipeRegisters)
    }

    fun toggleVfdFaultForTest() {
        statusFlags = statusFlags xor ModbusRegisterMap.FLAG_VFD_FAULT
    }

    fun seedRecipe(steps: List<RecipeStep>) {
        if (RecipeCurveMath.buildRamps(steps).isEmpty()) return
        val packed = ModbusRegisterMap.packRecipeRegisters(steps)
        packed.copyInto(recipeRegisters)
    }

    fun resetRoastTimer() {
        totalSeconds = 0
        stepSeconds = 0
        stepNumber = 1
        btCelsius = 25.0
    }
}
