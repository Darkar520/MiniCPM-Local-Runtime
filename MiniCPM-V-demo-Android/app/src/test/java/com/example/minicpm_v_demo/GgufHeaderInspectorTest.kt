package com.example.minicpm_v_demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GgufHeaderInspectorTest {

    @Test
    fun inspect_syntheticLesModel_classifiesAsCompatibleLesAndRequiresNoExtraBufts() {
        val bytes = buildSyntheticGguf(
            kvs = listOf(
                KvEntry.Str("general.architecture", "minicpm5_moe"),
                KvEntry.Str("general.name", "MiniCPM5-15B-A2.5B-Q3_gud-LCO"),
                KvEntry.Str("general.size_label", "15B-A2.5B"),
                KvEntry.U32("general.file_type", 23),
                KvEntry.U32("minicpm5_moe.block_count", 28),
                KvEntry.U32("minicpm5_moe.context_length", 32768),
                KvEntry.U32("minicpm5_moe.expert_count", 64),
                KvEntry.U32("minicpm5_moe.expert_used_count", 8),
                KvEntry.Str("les.moe.layout", "packed_v1"),
                KvEntry.U32("les.moe.expert_slots", 256),
            ),
            tensors = listOf(
                TensorEntry("blk.0.attn_q.weight", listOf(2048L, 2048L), 14), // Q6_K
                TensorEntry("blk.0.ffn_exps.weight", listOf(1024L, 1024L, 64L), 11), // Q3_K
                TensorEntry("blk.0.attn_norm.weight", listOf(2048L), 0), // F32
            ),
        )

        val res = GgufHeaderInspector.inspect(ByteArrayInputStream(bytes), bytes.size.toLong(), "minicpm-les.gguf")
        assertEquals(GgufCompatibility.COMPATIBLE_LES, res.compatibility)
        assertTrue(res.isCompatible)
        assertTrue(res.hasLesLayout)
        assertTrue(res.recommendedNoExtraBufts)
        assertTrue(res.supportsSlotBank(descriptorBacked = false))
        assertFalse(res.supportsSlotBank(descriptorBacked = true))
        assertEquals("GGUF", res.magic)
        assertEquals(3, res.version)
        assertEquals(3L, res.tensorCount)
        assertEquals(10L, res.kvCount)
        assertEquals("minicpm5_moe", res.architecture)
        assertEquals(28, res.blockCount)
        assertEquals(32768, res.contextLength)
        assertEquals(64, res.expertCount)
        assertEquals(8, res.expertUsedCount)
        assertEquals(listOf("les.moe.layout", "les.moe.expert_slots"), res.lesKeys)
        assertEquals(1, res.repackEligibleTensorCount) // Q6_K
        assertEquals(0, res.kleidiAiEligibleTensorCount)
    }

    @Test
    fun inspect_syntheticStandardModelWithLargeVocabArray_classifiesAsStandardAndEnablesExtraBufts() {
        val vocabTokens = (0 until 2000).map { "tok_$it" }
        val scores = FloatArray(2000) { it * 0.1f }
        val bytes = buildSyntheticGguf(
            kvs = listOf(
                KvEntry.Str("general.architecture", "minicpm5_moe"),
                KvEntry.Str("general.name", "MiniCPM5-15B-A2.5B-AD-IQ3_XXS"),
                KvEntry.U32("general.file_type", 23),
                KvEntry.U32("minicpm5_moe.block_count", 28),
                KvEntry.U32("minicpm5_moe.context_length", 32768),
                KvEntry.U32("minicpm5_moe.expert_count", 64),
                KvEntry.U32("minicpm5_moe.expert_used_count", 8),
                KvEntry.StrArray("tokenizer.ggml.tokens", vocabTokens),
                KvEntry.F32Array("tokenizer.ggml.scores", scores),
            ),
            tensors = listOf(
                TensorEntry("blk.0.ffn_gate_exps.weight", listOf(1024L, 1024L, 64L), 18), // IQ3_XXS
                TensorEntry("blk.0.ffn_up_exps.weight", listOf(1024L, 1024L, 64L), 18),   // IQ3_XXS
                TensorEntry("blk.0.attn_q.weight", listOf(2048L, 2048L), 14),             // Q6_K
                TensorEntry("blk.0.attn_k.weight", listOf(2048L, 1024L), 12),             // Q4_K
                TensorEntry("blk.0.attn_norm.weight", listOf(2048L), 0),                  // F32
            ),
        )

        val tmp = File.createTempFile("gguf_std_", ".gguf")
        try {
            tmp.writeBytes(bytes)
            val res = GgufHeaderInspector.inspect(tmp)
            assertEquals(GgufCompatibility.COMPATIBLE_STANDARD, res.compatibility)
            assertTrue(res.isCompatible)
            assertFalse(res.hasLesLayout)
            assertFalse(res.recommendedNoExtraBufts)
            assertFalse(res.supportsSlotBank(descriptorBacked = false))
            assertEquals(2, res.tensorTypeCounts[18]) // IQ3_XXS
            assertEquals(1, res.tensorTypeCounts[14]) // Q6_K
            assertEquals(1, res.tensorTypeCounts[12]) // Q4_K
            assertEquals(1, res.tensorTypeCounts[0])  // F32
            assertEquals(2, res.repackEligibleTensorCount) // Q6_K + Q4_K (not IQ3_XXS)
            assertEquals(0, res.kleidiAiEligibleTensorCount)
            assertTrue("Expected fast header parse (<500ms), got ${res.inspectionTimeMs}ms", res.inspectionTimeMs < 500L)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun inspect_syntheticPrismBonsaiModel_classifiesAsIncompatibleWithPrismDiagnostic() {
        val bytes = buildSyntheticGguf(
            kvs = listOf(
                KvEntry.Str("general.architecture", "qwen35"),
                KvEntry.Str("general.name", "Ternary-Bonsai-2.5-27B-PTQ1_0"),
                KvEntry.Str("general.size_label", "27B"),
                KvEntry.U32("qwen35.block_count", 64),
                KvEntry.U32("qwen35.context_length", 32768),
                KvEntry.U32("prism.hadamard.block_size", 128),
                KvEntry.BoolVal("prism.hadamard.enabled", true),
            ),
            tensors = listOf(
                TensorEntry("blk.0.attn_q.weight", listOf(5120L, 5120L), 143), // PTQ1_0
                TensorEntry("blk.0.attn_k.weight", listOf(5120L, 1024L), 143), // PTQ1_0
                TensorEntry("blk.0.attn_norm.weight", listOf(5120L), 0),       // F32
            ),
        )

        val res = GgufHeaderInspector.inspect(ByteArrayInputStream(bytes), bytes.size.toLong(), "Ternary-Bonsai-2.5-27B-PTQ1_0.gguf")
        assertEquals(GgufCompatibility.INCOMPATIBLE_FORMAT, res.compatibility)
        assertFalse(res.isCompatible)
        assertTrue(res.hasPrismHadamard)
        assertEquals("qwen35", res.architecture)
        assertEquals(2, res.unsupportedTensorTypes[143])
        assertNotNull(res.requiredBackend)
        assertTrue(res.requiredBackend!!.contains("Prism"))
        assertTrue(res.requiredBackend!!.contains("BONSAI-001"))
        val diag = res.rejectionDialogMessage()
        assertTrue(diag.contains("qwen35"))
        assertTrue(diag.contains("PTQ1_0"))
        assertTrue(diag.contains("143"))
        assertTrue(diag.contains("Prism"))
    }

    @Test
    fun negativeControls_invalidMagicTruncatedAndCorruptCounts_failSafelyWithoutCrashOrOom() {
        // 1. Bad magic
        val badMagic = "NOTG\u0003\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII)
        val rMagic = GgufHeaderInspector.inspect(ByteArrayInputStream(badMagic), badMagic.size.toLong(), "bad.gguf")
        assertEquals(GgufCompatibility.INCOMPATIBLE_FORMAT, rMagic.compatibility)
        assertTrue(rMagic.failureReason!!.contains("magic", ignoreCase = true))

        // 2. Truncated header (< 24 bytes)
        val truncated = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0)
        val rTrunc = GgufHeaderInspector.inspect(ByteArrayInputStream(truncated), truncated.size.toLong(), "trunc.gguf")
        assertEquals(GgufCompatibility.INCOMPATIBLE_FORMAT, rTrunc.compatibility)
        assertFalse(rTrunc.isCompatible)

        // 3. Corrupt huge kvCount (must reject without allocating or looping)
        val corruptKv = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .put("GGUF".toByteArray(Charsets.US_ASCII))
            .putInt(3)
            .putLong(10L)
            .putLong(999_999_999L)
            .array()
        val rCorruptKv = GgufHeaderInspector.inspect(ByteArrayInputStream(corruptKv), corruptKv.size.toLong(), "corrupt_kv.gguf")
        assertEquals(GgufCompatibility.INCOMPATIBLE_FORMAT, rCorruptKv.compatibility)
        assertTrue(rCorruptKv.failureReason!!.contains("Corrupt", ignoreCase = true))

        // 4. Unsupported version (v1)
        val badVer = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .put("GGUF".toByteArray(Charsets.US_ASCII))
            .putInt(1)
            .putLong(0L)
            .putLong(0L)
            .array()
        val rVer = GgufHeaderInspector.inspect(ByteArrayInputStream(badVer), badVer.size.toLong(), "v1.gguf")
        assertEquals(GgufCompatibility.INCOMPATIBLE_FORMAT, rVer.compatibility)
        assertTrue(rVer.failureReason!!.contains("version", ignoreCase = true))

        // 5. Truncated mid-tensor table
        val valid = buildSyntheticGguf(
            kvs = listOf(KvEntry.Str("general.architecture", "llama")),
            tensors = listOf(TensorEntry("blk.0.weight", listOf(128L, 128L), 12)),
        )
        val midTrunc = valid.copyOf(valid.size - 10)
        val rMid = GgufHeaderInspector.inspect(ByteArrayInputStream(midTrunc), midTrunc.size.toLong(), "mid_trunc.gguf")
        assertEquals(GgufCompatibility.INCOMPATIBLE_FORMAT, rMid.compatibility)
        assertFalse(rMid.isCompatible)

        // 6. Removed legacy ggml_type=31
        val legacyType = buildSyntheticGguf(
            kvs = listOf(KvEntry.Str("general.architecture", "llama")),
            tensors = listOf(TensorEntry("blk.0.weight", listOf(128L, 128L), 31)),
        )
        val rLegacy = GgufHeaderInspector.inspect(ByteArrayInputStream(legacyType), legacyType.size.toLong(), "legacy.gguf")
        assertEquals(GgufCompatibility.INCOMPATIBLE_FORMAT, rLegacy.compatibility)
        assertEquals(1, rLegacy.unsupportedTensorTypes[31])
    }

    @Test
    fun recommendedNoExtraBuftsForMemory_guardsLargeModelsAgainstLmkWhileAllowingSmallModels() {
        val ram8Gb = 7_806_455_808L // Huawei P50 Pro MemTotal (7,623,492 KiB)
        val ram16Gb = 16L * 1024L * 1024L * 1024L

        // Large 6.19 GB standard GGUF with repack-eligible tensors (AD-IQ3_XXS) -> guarded OFF on 8 GB, ON on 16 GB
        val largeStd = GgufInspectionResult(
            compatibility = GgufCompatibility.COMPATIBLE_STANDARD,
            fileSizeBytes = 6_192_101_696L,
            hasLesLayout = false,
            tensorTypeCounts = mapOf(18 to 165, 14 to 112, 12 to 28), // 140 repack-eligible
        )
        assertFalse(largeStd.recommendedNoExtraBufts) // format allows it
        assertTrue(largeStd.recommendedNoExtraBuftsForMemory(ram8Gb)) // 79% RAM > 45% -> RAM-guarded OFF
        assertTrue(largeStd.extraBuftsDecisionReason(ram8Gb).contains("RAM-guarded"))
        assertFalse(largeStd.recommendedNoExtraBuftsForMemory(ram16Gb)) // 36% RAM <= 45% -> ON

        // Compact 2.0 GB standard GGUF on 8 GB -> safely enables CPU_REPACK / KleidiAI
        val compactStd = largeStd.copy(fileSizeBytes = 2_000_000_000L)
        assertFalse(compactStd.recommendedNoExtraBuftsForMemory(ram8Gb))
        assertTrue(compactStd.extraBuftsDecisionReason(ram8Gb).contains("within RAM budget"))

        // Standard GGUF with zero repack-eligible tensors -> never incurs anon RAM overhead
        val noRepackTensors = largeStd.copy(tensorTypeCounts = mapOf(18 to 300, 0 to 100))
        assertFalse(noRepackTensors.recommendedNoExtraBuftsForMemory(ram8Gb))

        // LES/LCO model -> ALWAYS requires noExtraBufts=true regardless of RAM size
        val lesModel = compactStd.copy(compatibility = GgufCompatibility.COMPATIBLE_LES, hasLesLayout = true)
        assertTrue(lesModel.recommendedNoExtraBuftsForMemory(ram8Gb))
        assertTrue(lesModel.recommendedNoExtraBuftsForMemory(ram16Gb))
    }

    private sealed class KvEntry(val key: String) {
        class Str(key: String, val value: String) : KvEntry(key)
        class U32(key: String, val value: Int) : KvEntry(key)
        class BoolVal(key: String, val value: Boolean) : KvEntry(key)
        class StrArray(key: String, val values: List<String>) : KvEntry(key)
        class F32Array(key: String, val values: FloatArray) : KvEntry(key)
    }

    private data class TensorEntry(val name: String, val dims: List<Long>, val typeId: Int, val offset: Long = 0L)

    private fun buildSyntheticGguf(
        version: Int = 3,
        kvs: List<KvEntry>,
        tensors: List<TensorEntry>,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeU32(v: Int) {
            val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
            out.write(b)
        }
        fun writeU64(v: Long) {
            val b = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()
            out.write(b)
        }
        fun writeF32(v: Float) {
            val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(v).array()
            out.write(b)
        }
        fun writeStr(s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            writeU64(bytes.size.toLong())
            out.write(bytes)
        }

        out.write("GGUF".toByteArray(Charsets.US_ASCII))
        writeU32(version)
        writeU64(tensors.size.toLong())
        writeU64(kvs.size.toLong())

        for (kv in kvs) {
            writeStr(kv.key)
            when (kv) {
                is KvEntry.Str -> {
                    writeU32(8)
                    writeStr(kv.value)
                }
                is KvEntry.U32 -> {
                    writeU32(4)
                    writeU32(kv.value)
                }
                is KvEntry.BoolVal -> {
                    writeU32(7)
                    out.write(if (kv.value) 1 else 0)
                }
                is KvEntry.StrArray -> {
                    writeU32(9)
                    writeU32(8)
                    writeU64(kv.values.size.toLong())
                    for (s in kv.values) writeStr(s)
                }
                is KvEntry.F32Array -> {
                    writeU32(9)
                    writeU32(6)
                    writeU64(kv.values.size.toLong())
                    for (f in kv.values) writeF32(f)
                }
            }
        }

        for (t in tensors) {
            writeStr(t.name)
            writeU32(t.dims.size)
            for (d in t.dims) writeU64(d)
            writeU32(t.typeId)
            writeU64(t.offset)
        }
        return out.toByteArray()
    }
}
