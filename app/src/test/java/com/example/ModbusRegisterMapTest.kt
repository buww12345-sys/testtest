package com.example

import com.example.modbus.ModbusExceptionResponse
import com.example.modbus.ModbusRegisterMap
import com.example.modbus.RecipeStep
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ModbusRegisterMapTest {

    @Test
    fun buildReadHoldingRegisters_encodesExactMbapAndPdu() {
        val frame = ModbusRegisterMap.buildReadHoldingRegistersRequest(
            transactionId = 0x001A,
            unitId = 1,
            startAddress = 4096, // 0x1000
            quantity = 11        // 0x000B
        )
        val expected = byteArrayOf(
            0x00, 0x1A, // TID
            0x00, 0x00, // Protocol ID
            0x00, 0x06, // Length
            0x01,       // Unit ID
            0x03,       // FC 0x03
            0x10, 0x00, // Start 4096
            0x00, 0x0B  // Qty 11
        )
        assertArrayEquals(expected, frame)
    }

    @Test
    fun buildWriteMultipleRegisters_command4098_encodesExactFrame() {
        val frame = ModbusRegisterMap.buildWriteMultipleRegistersRequest(
            transactionId = 0x0005,
            unitId = 1,
            startAddress = ModbusRegisterMap.ADDR_COMMAND, // 4098 = 0x1002
            values = intArrayOf(ModbusRegisterMap.CMD_DROP_START) // 128 = 0x0080
        )
        val expected = byteArrayOf(
            0x00, 0x05, // TID
            0x00, 0x00, // Protocol ID
            0x00, 0x09, // Length = 1 + 1 + 2 + 2 + 1 + 2
            0x01,       // Unit ID
            0x10,       // FC 0x10
            0x10, 0x02, // Start 4098
            0x00, 0x01, // Qty 1
            0x02,       // Byte count 2
            0x00, 0x80.toByte()  // Value 128
        )
        assertArrayEquals(expected, frame)
    }

    @Test
    fun parseReadResponse_decodesRegistersAndExceptions() {
        val mbap = byteArrayOf(0x00, 0x07, 0x00, 0x00, 0x00, 0x17, 0x01)
        val pdu = byteArrayOf(
            0x03, 20,
            0x07, 0x40, // +0 BT raw = 1856 -> 185.6°C
            0x00, 0x09, // +1 Flags = 1 (roasting) | 8 (VFD fault) = 9
            0x00, 0x00, // +2 cmd
            0x00, 0x46, // +3 airflow 70
            0x00, 0xC8.toByte(), // +4 SV 200
            0x00, 0x3C, // +5 manual air 60
            0x01, 0x2C, // +6 total sec 300
            0x00, 0x2D, // +7 step sec 45
            0x00, 0x03, // +8 step no 3
            0x00, 0xC3.toByte()  // +9 actual SV 195
        )
        val regs = ModbusRegisterMap.parseReadHoldingRegistersResponse(7, 10, mbap, pdu)
        assertEquals(1856, regs[0])
        assertEquals(9, regs[1])
        assertEquals(70, regs[3])
        assertEquals(200, regs[4])
        assertEquals(60, regs[5])
        assertEquals(300, regs[6])
        assertEquals(45, regs[7])
        assertEquals(3, regs[8])
        assertEquals(195, regs[9])

        // Exception 0x02 Illegal Data Address
        val exMbap = byteArrayOf(0x00, 0x08, 0x00, 0x00, 0x00, 0x03, 0x01)
        val exPdu = byteArrayOf(0x83.toByte(), 0x02)
        val ex = assertThrows(ModbusExceptionResponse::class.java) {
            ModbusRegisterMap.parseReadHoldingRegistersResponse(8, 11, exMbap, exPdu)
        }
        assertEquals(0x02, ex.exceptionCode)
    }

    @Test
    fun recipePackUnpack_30WordsRoundTripAndClamp() {
        val steps = (1..10).map { i ->
            RecipeStep(
                stepNumber = i,
                sv = if (i == 1) 300 else 150 + i * 5, // clamped to 250
                timeSeconds = i * 30,
                airPercent = if (i == 10) 150 else i * 8 // clamped to 100
            )
        }
        val packed = ModbusRegisterMap.packRecipeRegisters(steps)
        assertEquals(30, packed.size)
        assertEquals(250, packed[0])
        assertEquals(30, packed[1])
        assertEquals(8, packed[2])
        assertEquals(100, packed[29])

        val unpacked = ModbusRegisterMap.unpackRecipeRegisters(packed)
        assertEquals(10, unpacked.size)
        assertEquals(250, unpacked[0].sv)
        assertEquals(100, unpacked[9].airPercent)
        assertEquals(300, unpacked[9].timeSeconds)
    }
}
