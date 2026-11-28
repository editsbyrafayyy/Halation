package dev.halation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMathTest {
    private fun close(a: Int, b: Int) {
        for (shift in intArrayOf(16, 8, 0)) {
            val d = kotlin.math.abs(((a shr shift) and 0xFF) - ((b shr shift) and 0xFF))
            assertTrue("channel off by $d: ${Integer.toHexString(a)} vs ${Integer.toHexString(b)}", d <= 1)
        }
    }

    @Test fun roundTrips() {
        for (c in intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF2040A0.toInt(), 0xFF808080.toInt(), 0xFFFFFFFF.toInt())) {
            val l = ColorMath.toLch(c)
            close(c, ColorMath.fromLch(l.l, l.c, l.h))
        }
    }

    @Test fun greyHasNoChroma() {
        assertEquals(0f, ColorMath.toLch(0xFF777777.toInt()).c, 0.002f)
        assertEquals(1f, ColorMath.toLch(0xFFFFFFFF.toInt()).l, 0.002f)
    }

    @Test fun outOfGamutIsPulledIn() {
        val c = ColorMath.fromLch(0.9f, 0.4f, 30f)  // far too colourful for that lightness
        assertTrue(ColorMath.toLch(c).l in 0.85f..0.95f)
    }

    @Test fun signaturePrefersColourOverGrey() {
        val orange = 0xFFE8712A.toInt()
        val picked = ColorMath.signature(listOf(0xFF6B6B6B.toInt() to 600, 0xFF202020.toInt() to 300, orange to 100))
        assertEquals(orange, picked)
    }

    @Test fun signatureWeighsShareOfTheImage() {
        val bigBlue = 0xFF3A5BA8.toInt()
        val speckRed = 0xFFFF1010.toInt()
        assertEquals(bigBlue, ColorMath.signature(listOf(bigBlue to 900, speckRed to 20)))
    }

    @Test fun allGreyHasNoSignature() {
        assertNull(ColorMath.signature(listOf(0xFF111111.toInt() to 500, 0xFFEEEEEE.toInt() to 500)))
    }
}
