package com.example

import com.example.core.model.CameraFormatters
import com.example.core.model.CaptureFormat
import com.example.core.model.ColorProfile
import com.example.engine.rcse.LutEngine
import com.example.engine.rcse.RanzorrColorScience
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RanzorrEngineUnitTest {

    @Test
    fun rlog1_encodeDecode_roundTripAccuracy() {
        val testValues = listOf(0.0f, 0.005f, 0.05f, 0.18f, 0.5f, 1.0f, 2.5f, 6.0f)
        for (lin in testValues) {
            val encoded = RanzorrColorScience.encodeRLOG1(lin)
            assertTrue("R-LOG 1 encoded value in [0,1]", encoded in 0f..1f)
            val decoded = RanzorrColorScience.decodeRLOG1(encoded)
            assertEquals("Round-trip mismatch for $lin", lin, decoded, 0.04f)
        }
    }

    @Test
    fun rlog2_encodeDecode_roundTripAccuracy() {
        val testValues = listOf(0.0f, 0.008f, 0.08f, 0.18f, 0.6f, 1.5f, 4.0f, 8.0f)
        for (lin in testValues) {
            val encoded = RanzorrColorScience.encodeRLOG2(lin)
            assertTrue("R-LOG 2 encoded value in [0,1]", encoded in 0f..1f)
            val decoded = RanzorrColorScience.decodeRLOG2(encoded)
            assertEquals("Round-trip mismatch for $lin", lin, decoded, 0.05f)
        }
    }

    @Test
    fun lutEngine_builtInLuts_exportAndParseCube() {
        val tech = LutEngine.getBuiltInLut("rlog1_to_709")
        assertNotNull(tech)
        val cubeText = tech!!.toCubeString()
        assertTrue(cubeText.contains("LUT_3D_SIZE 17"))
        val reparsed = LutEngine.parseCubeLut("test_id", "Test", cubeText)
        assertTrue("Re-parsing exported .cube should succeed", reparsed.isSuccess)
        assertEquals(tech.size, reparsed.getOrThrow().size)
    }

    @Test
    fun lutEngine_compatibilityGuard_preventsDoubleLut() {
        val rlog1Lut = LutEngine.builtInMetadata.first { it.id == "rlog1_to_709" }
        assertTrue(LutEngine.isCompatible(rlog1Lut, CaptureFormat.R_LOG_1).first)
        assertFalse(LutEngine.isCompatible(rlog1Lut, CaptureFormat.REC709).first)
        assertFalse(LutEngine.isCompatible(rlog1Lut, CaptureFormat.R_LOG_2).first)
    }

    @Test
    fun colorScience_vividProfileIncreasesVibranceWithoutClipping() {
        val outNat = FloatArray(3)
        val outViv = FloatArray(3)
        // Muted sky blue sample
        RanzorrColorScience.applyProfileLinear(0.18f, 0.25f, 0.36f, ColorProfile.NATURAL, outNat)
        RanzorrColorScience.applyProfileLinear(0.18f, 0.25f, 0.36f, ColorProfile.VIVID, outViv)
        assertTrue(outViv[2] in 0f..1f)
        assertTrue("Vivid should deepen chroma separation", (outViv[2] - outViv[0]) >= (outNat[2] - outNat[0]))
    }

    @Test
    fun shutterRule180_calculatesExpectedValues() {
        assertEquals(20_833_333L, CameraFormatters.target180ShutterNs(24))
        assertEquals(20_000_000L, CameraFormatters.target180ShutterNs(25))
        assertEquals(16_666_666L, CameraFormatters.target180ShutterNs(30))
        assertEquals(8_333_333L, CameraFormatters.target180ShutterNs(60))
        assertTrue(CameraFormatters.isNear180Shutter(16_666_667L, 30))
        assertFalse(CameraFormatters.isNear180Shutter(1_000_000L, 30))
    }
}
