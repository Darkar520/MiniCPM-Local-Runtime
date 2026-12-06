package com.example.minicpm_v_demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CpuFeaturesTest {

    @Test
    fun selectGgmlCpuVariant_prioritizesV86ThenV82ThenBaseline() {
        // ARMv8.6-a (e.g. Snapdragon 8 Gen 2/3)
        assertEquals(
            "v86",
            CpuFeatures.selectGgmlCpuVariant(hasI8mm = true, hasBf16 = true, hasDotprod = true, hasFp16 = true),
        )
        // ARMv8.2-a (e.g. Huawei P50 Pro / Snapdragon 888)
        assertEquals(
            "v82",
            CpuFeatures.selectGgmlCpuVariant(hasI8mm = false, hasBf16 = false, hasDotprod = true, hasFp16 = true),
        )
        // Partial v86 without bf16 still falls back to v82 when dotprod + fp16 are present
        assertEquals(
            "v82",
            CpuFeatures.selectGgmlCpuVariant(hasI8mm = true, hasBf16 = false, hasDotprod = true, hasFp16 = true),
        )
        // Missing fp16 vector arithmetic or dotprod -> baseline
        assertNull(
            CpuFeatures.selectGgmlCpuVariant(hasI8mm = false, hasBf16 = false, hasDotprod = true, hasFp16 = false),
        )
        assertNull(
            CpuFeatures.selectGgmlCpuVariant(hasI8mm = false, hasBf16 = false, hasDotprod = false, hasFp16 = true),
        )
        assertNull(
            CpuFeatures.selectGgmlCpuVariant(hasI8mm = false, hasBf16 = false, hasDotprod = false, hasFp16 = false),
        )
    }

    @Test
    fun parseCpuInfoFeatures_matchesRealHuaweiP50ProSnapdragon888Line() {
        val p50CpuInfo = """
            processor	: 0
            BogoMIPS	: 38.40
            Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp
            CPU implementer	: 0x41
            CPU part	: 0xd05
        """.trimIndent()

        val feats = CpuFeatures.parseCpuInfoFeatures(p50CpuInfo)
        val hasDotprod = "asimddp" in feats
        val hasFp16 = "fphp" in feats && "asimdhp" in feats
        val hasI8mm = "i8mm" in feats
        val hasBf16 = "bf16" in feats

        assertTrue(hasDotprod)
        assertTrue(hasFp16)
        assertFalse(hasI8mm)
        assertFalse(hasBf16)
        assertEquals("v82", CpuFeatures.selectGgmlCpuVariant(hasI8mm, hasBf16, hasDotprod, hasFp16))
    }

    @Test
    fun autoNoExtraBufts_matchesCompatibilityContract() {
        val les = GgufInspectionResult(compatibility = GgufCompatibility.COMPATIBLE_LES, hasLesLayout = true)
        val std = GgufInspectionResult(compatibility = GgufCompatibility.COMPATIBLE_STANDARD, hasLesLayout = false)
        assertTrue(les.recommendedNoExtraBufts)
        assertFalse(std.recommendedNoExtraBufts)
    }
}
