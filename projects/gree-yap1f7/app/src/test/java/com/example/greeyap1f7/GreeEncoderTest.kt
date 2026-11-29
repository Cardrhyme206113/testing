package com.example.greeyap1f7

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class GreeEncoderTest {
    @Test fun knownGoodCandidateBytes() {
        val t = GreeEncoder.encode(
            GreeEncoder.State(power = true, temp = 30, mode = 4, fan = 3, swingV = 1),
            useYaw1f = true,
        )
        assertArrayEquals(intArrayOf(0x7C, 0x0E, 0x60, 0x50, 0x01, 0x20, 0, 0x60), t.bytes)
        assertEquals(38_000, t.frequency)
        assertEquals(140, t.pattern.size)
        assertEquals(9000, t.pattern[0])
        assertEquals(4500, t.pattern[1])
        assertEquals(19980, t.pattern.last())
    }

    @Test fun dryLocksFanAndAutoLocksTemperature() {
        val dry = GreeEncoder.encode(GreeEncoder.State(mode = 2, fan = 3), true)
        assertEquals(1, (dry.bytes[0] shr 4) and 3)
        val auto = GreeEncoder.encode(GreeEncoder.State(mode = 0, temp = 30), true)
        assertEquals(9, auto.bytes[1] and 15)
    }

    @Test fun modelSelectionChangesPowerDiscriminator() {
        val s = GreeEncoder.State(power = true)
        val y1 = GreeEncoder.encode(s, true)
        val y2 = GreeEncoder.encode(s, false)
        assertNotEquals(y1.bytes[2], y2.bytes[2])
    }


    @Test fun tenVerticalSwingSettingsHaveDistinctPackedCommands() {
        val positions = listOf(0, 1, 2, 3, 4, 5, 6, 11, 9, 7)
        val encoded = positions.map { code ->
            GreeEncoder.encode(GreeEncoder.State(power = true, swingV = code), true)
        }
        assertEquals(positions.size, encoded.map { it.bytes[4] and 0x0F }.distinct().size)
        for ((i, candidate) in encoded.withIndex()) {
            val code = positions[i]
            assertEquals(code, candidate.bytes[4] and 0x0F)
            val isAuto = code in setOf(1, 7, 9, 11)
            assertEquals(if (isAuto) 1 else 0, (candidate.bytes[0] shr 6) and 1)
            // New packets keep the standard Gree checksum valid.
            val bytes = candidate.bytes
            val checksum = (10 + (0..3).sumOf { bytes[it] and 15 } +
                (4..6).sumOf { bytes[it] shr 4 }) and 15
            assertEquals(checksum, bytes[7] shr 4)
        }
    }

    @Test fun checksumUsesPublishedNibbleSums() {
        val t = GreeEncoder.encode(
            GreeEncoder.State(power = true, mode = 1, temp = 20, timerOff = 90),
            useYaw1f = true,
        )
        val b = t.bytes
        val sum = (10 + (0..3).sumOf { b[it] and 15 } + (4..6).sumOf { b[it] shr 4 }) and 15
        assertEquals(sum, b[7] shr 4)
        assertEquals(1, (b[1] shr 7) and 1)
    }
}
