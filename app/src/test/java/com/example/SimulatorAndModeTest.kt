package com.example

import com.example.modbus.ModbusRegisterMap
import com.example.modbus.RecipeStep
import com.example.modbus.SafetySimulatorTransport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimulatorAndModeTest {

    @Test
    fun simulator_autoMode_anchorsStep1At100sAndRampsStep2() = runTest {
        val simulator = SafetySimulatorTransport { _, _, _, _, _ -> }

        val steps = listOf(
            RecipeStep(1, 100, 100, 40),
            RecipeStep(2, 160, 100, 70),
            RecipeStep(3, 0, 0, 0)
        )
        simulator.seedRecipe(steps)

        val idle = simulator.pollHoldingRegisters(1, 11)
        assertEquals(25.0, idle[ModbusRegisterMap.OFFSET_BT_X10] / 10.0, 0.2)

        // Drop airflow register 4106 read/write
        simulator.writeDropAir(1, 88)
        assertEquals(88, simulator.pollHoldingRegisters(1, 11)[ModbusRegisterMap.OFFSET_DROP_AIR])

        // DROP_START must be ignored when neither Manual nor Auto has started
        simulator.sendPulseCommand(1, ModbusRegisterMap.CMD_DROP_START, "下豆開始")
        val stillIdle = simulator.pollHoldingRegisters(1, 11)
        assertFalse((stillIdle[ModbusRegisterMap.OFFSET_STATUS_FLAGS] and ModbusRegisterMap.FLAG_GATE_OPEN) != 0)

        // Start auto roast
        simulator.sendPulseCommand(1, ModbusRegisterMap.CMD_AUTO_START, "自動開始")

        // Verify steady ~2°C/sec climb from 25°C toward 100°C (at t=10s -> ~45°C)
        var latest = IntArray(0)
        repeat(10) {
            latest = simulator.pollHoldingRegisters(1, 11)
        }
        val btAt10 = latest[ModbusRegisterMap.OFFSET_BT_X10] / 10.0
        assertTrue("Expected BT near 45°C at t=10s (+2°C/s), got $btAt10", btAt10 in 42.0..48.0)

        // Remaining 90 ticks reach t=100s, holding at Step 1 anchor (100°C)
        repeat(90) {
            latest = simulator.pollHoldingRegisters(1, 11)
        }
        assertEquals(100, latest[ModbusRegisterMap.OFFSET_TOTAL_SECONDS])
        assertEquals(1, latest[ModbusRegisterMap.OFFSET_STEP_NUMBER])
        assertEquals(100, latest[ModbusRegisterMap.OFFSET_ACTUAL_SV])
        val btAt100 = latest[ModbusRegisterMap.OFFSET_BT_X10] / 10.0
        assertTrue("Expected BT near 100°C at t=100s, got $btAt100", btAt100 in 98.0..102.0)

        // Next 10 ticks enter Step 2 (100s -> 200s, +0.6°C/s): t=110s -> 106°C
        repeat(10) {
            latest = simulator.pollHoldingRegisters(1, 11)
        }
        assertEquals(110, latest[ModbusRegisterMap.OFFSET_TOTAL_SECONDS])
        assertEquals(2, latest[ModbusRegisterMap.OFFSET_STEP_NUMBER])
        assertEquals(106, latest[ModbusRegisterMap.OFFSET_ACTUAL_SV])
        val btAt110 = latest[ModbusRegisterMap.OFFSET_BT_X10] / 10.0
        assertTrue("Expected BT near 106°C at t=110s, got $btAt110", btAt110 in 103.0..108.0)

        // Update recipe live WHILE auto roast is still running (Step 2 changed from 160°C to 200°C)
        val updatedSteps = listOf(
            RecipeStep(1, 100, 100, 40),
            RecipeStep(2, 200, 100, 80),
            RecipeStep(3, 0, 0, 0)
        )
        simulator.writeRecipe(1, updatedSteps)
        latest = simulator.pollHoldingRegisters(1, 11)
        // t=111s => 100 + (200-100)*(11/100) = 111°C, airflow stepped to 80%
        assertEquals(111, latest[ModbusRegisterMap.OFFSET_TOTAL_SECONDS])
        assertEquals(111, latest[ModbusRegisterMap.OFFSET_ACTUAL_SV])
        assertEquals(80, latest[ModbusRegisterMap.OFFSET_AIR])

        // Start drop during auto roast -> sets FLAG_GATE_OPEN and applies drop airflow (88%)
        simulator.sendPulseCommand(1, ModbusRegisterMap.CMD_DROP_START, "下豆開始")
        latest = simulator.pollHoldingRegisters(1, 11)
        assertTrue((latest[ModbusRegisterMap.OFFSET_STATUS_FLAGS] and ModbusRegisterMap.FLAG_GATE_OPEN) != 0)
        assertEquals(88, latest[ModbusRegisterMap.OFFSET_AIR])

        // Auto stop ends BOTH roasting and drop
        simulator.sendPulseCommand(1, ModbusRegisterMap.CMD_AUTO_STOP, "自動停止")
        latest = simulator.pollHoldingRegisters(1, 11)
        assertFalse((latest[ModbusRegisterMap.OFFSET_STATUS_FLAGS] and ModbusRegisterMap.FLAG_ROASTING) != 0)
        assertFalse((latest[ModbusRegisterMap.OFFSET_STATUS_FLAGS] and ModbusRegisterMap.FLAG_GATE_OPEN) != 0)
        assertTrue((latest[ModbusRegisterMap.OFFSET_STATUS_FLAGS] and ModbusRegisterMap.FLAG_GATE_CLOSED) != 0)
    }

    @Test
    fun simulator_manualMode_startStopAndOverrideWork() = runTest {
        val simulator = SafetySimulatorTransport { _, _, _, _, _ -> }

        simulator.writeDropAir(1, 92)
        simulator.writeManualSv(1, 188)
        simulator.writeManualAir(1, 65)
        simulator.sendPulseCommand(1, ModbusRegisterMap.CMD_MANUAL_START, "手動開始")

        val r1 = simulator.pollHoldingRegisters(1, 11)
        assertEquals(11, r1.size)
        assertTrue((r1[ModbusRegisterMap.OFFSET_STATUS_FLAGS] and ModbusRegisterMap.FLAG_ROASTING) != 0)
        assertEquals(188, r1[ModbusRegisterMap.OFFSET_ACTUAL_SV])
        assertEquals(65, r1[ModbusRegisterMap.OFFSET_AIR])
        assertEquals(1, r1[ModbusRegisterMap.OFFSET_TOTAL_SECONDS])
        assertEquals(92, r1[ModbusRegisterMap.OFFSET_DROP_AIR])

        // Advance a few ticks, then press MANUAL_START again -> timer must reset cleanly
        repeat(5) { simulator.pollHoldingRegisters(1, 11) }
        simulator.sendPulseCommand(1, ModbusRegisterMap.CMD_MANUAL_START, "手動開始")
        val restarted = simulator.pollHoldingRegisters(1, 11)
        assertEquals(1, restarted[ModbusRegisterMap.OFFSET_TOTAL_SECONDS])

        // Drop start while manual roasting activates drop airflow (92%)
        simulator.sendPulseCommand(1, ModbusRegisterMap.CMD_DROP_START, "下豆開始")
        val r2 = simulator.pollHoldingRegisters(1, 11)
        assertTrue((r2[ModbusRegisterMap.OFFSET_STATUS_FLAGS] and ModbusRegisterMap.FLAG_GATE_OPEN) != 0)
        assertEquals(92, r2[ModbusRegisterMap.OFFSET_AIR])

        // Manual stop ends BOTH roasting and drop
        simulator.sendPulseCommand(1, ModbusRegisterMap.CMD_MANUAL_STOP, "手動停止")
        val r3 = simulator.pollHoldingRegisters(1, 11)
        assertFalse((r3[ModbusRegisterMap.OFFSET_STATUS_FLAGS] and ModbusRegisterMap.FLAG_ROASTING) != 0)
        assertFalse((r3[ModbusRegisterMap.OFFSET_STATUS_FLAGS] and ModbusRegisterMap.FLAG_GATE_OPEN) != 0)
        assertTrue((r3[ModbusRegisterMap.OFFSET_STATUS_FLAGS] and ModbusRegisterMap.FLAG_GATE_CLOSED) != 0)
    }
}
