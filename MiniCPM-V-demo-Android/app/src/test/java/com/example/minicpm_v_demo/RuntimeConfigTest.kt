package com.example.minicpm_v_demo

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeConfigTest {

    @Test
    fun performanceProfilesKeepLegacyNormalAndPersistIndependentSettings() {
        val data = mutableMapOf<String, Any?>("n_ctx" to 3072, "n_threads" to 2)
        val preferences = inMemoryPreferences(data)
        val legacy = RuntimeConfig.load(preferences)
        assertEquals(RuntimePerformanceProfile.NORMAL, RuntimeConfig.selectedProfile(preferences))
        assertEquals(3072, legacy.nCtx)
        assertEquals(2, legacy.nThreadsBatch)
        assertEquals(legacy, RuntimeConfig.load(preferences, RuntimePerformanceProfile.SAVER))

        val maximum = legacy.copy(nThreads = 4, nThreadsBatch = 4, nUbatch = 1024)
        RuntimeConfig.save(preferences, maximum, RuntimePerformanceProfile.MAXIMUM)
        val reopened = inMemoryPreferences(data)
        assertEquals(RuntimePerformanceProfile.MAXIMUM, RuntimeConfig.selectedProfile(reopened))
        assertEquals(maximum, RuntimeConfig.load(reopened))
        assertEquals(legacy, RuntimeConfig.load(reopened, RuntimePerformanceProfile.NORMAL))

        val saver = legacy.copy(nThreads = 1, nThreadsBatch = 1, nUbatch = 256)
        RuntimeConfig.save(reopened, saver, RuntimePerformanceProfile.SAVER)
        RuntimeConfig.save(reopened, saver.copy(maxTokens = 256))
        assertEquals(256, RuntimeConfig.load(reopened).maxTokens)
        assertEquals(maximum, RuntimeConfig.load(reopened, RuntimePerformanceProfile.MAXIMUM))
        assertEquals(legacy, RuntimeConfig.load(reopened, RuntimePerformanceProfile.NORMAL))
    }

    @Test
    fun unknownPerformanceProfileFallsBackToLegacyNormal() {
        val preferences = inMemoryPreferences(mutableMapOf(
            "selected_performance_profile" to "unknown",
            "n_threads" to 3,
        ))
        assertEquals(RuntimePerformanceProfile.NORMAL, RuntimeConfig.selectedProfile(preferences))
        assertEquals(3, RuntimeConfig.load(preferences).nThreads)
    }

    @Test
    fun standardStorageOnlyWritesLegacyNormalKeys() {
        val data = mutableMapOf<String, Any?>("selected_performance_profile" to "SAVER")
        val preferences = inMemoryPreferences(data)
        RuntimeConfig.save(preferences, RuntimeConfig(nThreads = 2), allowProfiles = false)
        assertEquals(2, data["n_threads"])
        assertEquals("SAVER", data["selected_performance_profile"])
        assertFalse(data.containsKey("profile_saver_n_threads"))
    }

    @Test
    fun profiledLiveChangesCompareTheLoadRequestBeforeNativeClamping() {
        val config = RuntimeConfig(nCtx = 1152, nUbatch = 2048, lesMode = LesMode.MEMORY_SAVER)
        val loadedRequest = RuntimeModelStructure(nCtx = 1152, nUbatch = 2048, moeSlotBank = 256, moePredictor = true)
        assertEquals(loadedRequest, config.copy(nThreads = 2).structureFor(slotBankSupported = true))
        assertFalse(loadedRequest == config.copy(nCtx = 1280).structureFor(slotBankSupported = true))
        assertFalse(loadedRequest == config.copy(nUbatch = 1152).structureFor(slotBankSupported = true))
        assertFalse(loadedRequest == config.copy(moeExpertPredictor = false).structureFor(slotBankSupported = true))
        assertEquals(
            loadedRequest.copy(moeSlotBank = 0, moePredictor = false),
            config.structureFor(slotBankSupported = false),
        )
    }

    private fun inMemoryPreferences(data: MutableMap<String, Any?>): SharedPreferences {
        fun editor(): SharedPreferences.Editor {
            val edits = mutableMapOf<String, Any?>()
            return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
                when (method.name) {
                    "apply" -> data.putAll(edits)
                    "putString", "putInt", "putFloat", "putBoolean" -> {
                        edits[args[0] as String] = args[1]
                        proxy
                    }
                    else -> error("Unexpected editor method: ${method.name}")
                }
            } as SharedPreferences.Editor
        }
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "edit" -> editor()
                "contains" -> data.containsKey(args[0] as String)
                "getString", "getInt", "getFloat", "getBoolean" -> data.getOrDefault(args[0] as String, args[1])
                else -> error("Unexpected preferences method: ${method.name}")
            }
        } as SharedPreferences
    }

    @Test
    fun defaults_promoteMeasuredP50ProParetoWinner() {
        val def = RuntimeConfig()
        assertEquals(4, def.nThreads)
        assertEquals(4, def.nThreadsBatch)
        assertEquals(CpuAffinityMode.BIG_PRIME, def.cpuAffinityMode)
    }

    @Test
    fun sanitized_clampsOutOfBoundsValues() {
        val raw = RuntimeConfig(
            nCtx = 256,
            maxTokens = 99999,
            nThreads = 0,
            nThreadsBatch = 12,
            cpuAffinityMode = CpuAffinityMode.BIG_PRIME,
            nUbatch = 64,
            temperature = -3.5f,
            topK = 500,
            topP = 2.5f,
            minP = 0.99f,
            repeatPenalty = 0.2f,
            seed = -99,
            lesMode = LesMode.MEMORY_SAVER,
            moeSlotBank = 4,
            moeExpertPredictor = true,
            lookaheadPrefetchDepth = 40,
        )
        val clean = raw.sanitized()
        assertEquals(RuntimeConfig.MIN_N_CTX, clean.nCtx)
        assertEquals(RuntimeConfig.MAX_MAX_TOKENS, clean.maxTokens)
        assertEquals(RuntimeConfig.MIN_THREADS, clean.nThreads)
        assertEquals(RuntimeConfig.MAX_THREADS, clean.nThreadsBatch)
        assertEquals(CpuAffinityMode.BIG_PRIME, clean.cpuAffinityMode)
        assertEquals(RuntimeConfig.MIN_UBATCH, clean.nUbatch)
        assertEquals(0f, clean.temperature, 0.0001f)
        assertEquals(200, clean.topK)
        assertEquals(1.0f, clean.topP, 0.0001f)
        assertEquals(0.5f, clean.minP, 0.0001f)
        assertEquals(1.0f, clean.repeatPenalty, 0.0001f)
        assertEquals(RuntimeConfig.DEFAULT_SEED, clean.seed)
        assertEquals(RuntimeConfig.MIN_SLOT_BANK, clean.moeSlotBank)
        assertEquals(RuntimeConfig.MAX_PREFETCH_DEPTH, clean.lookaheadPrefetchDepth)
    }

    @Test
    fun lesEffectiveValues_disableSlotBankAndPredictorForFastestAndDescriptor() {
        val fastest = RuntimeConfig(lesMode = LesMode.FASTEST, moeSlotBank = 256, moeExpertPredictor = true)
        assertEquals(0, fastest.effectiveSlotBankFor(descriptorBacked = false))
        assertFalse(fastest.effectivePredictorFor(descriptorBacked = false))

        val saver = RuntimeConfig(lesMode = LesMode.MEMORY_SAVER, moeSlotBank = 256, moeExpertPredictor = true)
        assertEquals(256, saver.effectiveSlotBankFor(descriptorBacked = false))
        assertTrue(saver.effectivePredictorFor(descriptorBacked = false))

        // SAF FD loads must never request slot bank because LES reopens the path for pread.
        assertEquals(0, saver.effectiveSlotBankFor(descriptorBacked = true))
        assertFalse(saver.effectivePredictorFor(descriptorBacked = true))
    }

    @Test
    fun requiresReload_distinguishesLiveParamsFromStructuralParams() {
        val base = RuntimeConfig()
        val liveOnly = base.copy(
            maxTokens = 512,
            nThreads = 4,
            nThreadsBatch = 6,
            cpuAffinityMode = CpuAffinityMode.BIG_PRIME,
            temperature = 0.35f,
            topK = 40,
            topP = 0.9f,
            minP = 0.08f,
            repeatPenalty = 1.15f,
            seed = 42,
            lookaheadPrefetchDepth = 4,
        )
        assertFalse(base.requiresReloadComparedTo(liveOnly, descriptorBacked = false))
        assertFalse(base.requiresReloadComparedTo(liveOnly, descriptorBacked = true))

        assertTrue(base.requiresReloadComparedTo(base.copy(nCtx = 2048), descriptorBacked = false))
        assertTrue(base.requiresReloadComparedTo(base.copy(nUbatch = 512), descriptorBacked = false))

        val memSaver = base.copy(lesMode = LesMode.MEMORY_SAVER, moeSlotBank = 256)
        assertTrue(base.requiresReloadComparedTo(memSaver, descriptorBacked = false))
        assertFalse(base.requiresReloadComparedTo(memSaver, descriptorBacked = true))
    }

    @Test
    fun effectiveRuntimeConfig_parsesLiveNativeSnapshot() {
        val raw = """
            loaded=1
            descriptor_backed=0
            vision_loaded=0
            model_desc=minicpm5 15B Q3_GUD
            model_size_bytes=6819610624
            n_ctx_train=32768
            n_ctx=4096
            n_batch=2048
            n_ubatch=2048
            n_threads=4
            n_threads_batch=6
            cpu_affinity_mode=big_prime
            cpu_affinity_applied=1
            cpu_affinity_mask=4-7
            cpu_perf_cores=4-7
            moe_slot_bank=256
            moe_predictor=1
            use_extra_bufts=0
            native_buffers=CPU_Mapped model buffer size = 5900.34 MiB
            les_prefetch_depth=4
            lab_omp_blocktime_ms=0
            lab_omp_library_mode=2
            seed=42
            temp=0.7000
            top_k=40
            top_p=0.9500
            min_p=0.0500
            repeat_penalty=1.1000
            kv_position=128
        """.trimIndent()

        val parsed = EffectiveRuntimeConfig.parse(raw)
        assertTrue(parsed.loaded)
        assertFalse(parsed.descriptorBacked)
        assertEquals("minicpm5 15B Q3_GUD", parsed.modelDesc)
        assertEquals(6819610624L, parsed.modelSizeBytes)
        assertEquals(32768, parsed.nCtxTrain)
        assertEquals(4096, parsed.nCtx)
        assertEquals(4, parsed.nThreads)
        assertEquals(6, parsed.nThreadsBatch)
        assertEquals("big_prime", parsed.cpuAffinityMode)
        assertTrue(parsed.cpuAffinityApplied)
        assertEquals("4-7", parsed.cpuAffinityMask)
        assertEquals("4-7", parsed.cpuPerfCores)
        assertEquals(256, parsed.moeSlotBank)
        assertTrue(parsed.moePredictor)
        assertFalse(parsed.useExtraBufts)
        assertEquals("CPU_Mapped model buffer size = 5900.34 MiB", parsed.nativeBufferSummary)
        assertEquals(4, parsed.lesPrefetchDepth)
        assertEquals(0, parsed.labOmpBlocktimeMs)
        assertEquals(2, parsed.labOmpLibraryMode)
        assertEquals(42, parsed.seed)
        assertEquals(0.70f, parsed.temperature, 0.001f)
        assertEquals(40, parsed.topK)
        assertEquals(0.95f, parsed.topP, 0.001f)
        assertEquals(0.05f, parsed.minP, 0.001f)
        assertEquals(1.10f, parsed.repeatPenalty, 0.001f)
        assertEquals(128, parsed.kvPosition)
        assertTrue(parsed.lesSummary().contains("256 slots"))
        assertTrue(parsed.lesSummary().contains("Predictor"))
        assertTrue(parsed.compactSummary().contains("n_ctx 4096"))
        assertTrue(parsed.compactSummary().contains("4T/6B [4-7]"))
    }

    @Test
    fun effectiveRuntimeConfig_handlesUnloadedAndDescriptorBacked() {
        val unloaded = EffectiveRuntimeConfig.parse("loaded=0\nn_threads=4\n")
        assertFalse(unloaded.loaded)
        assertNull(unloaded.nCtx)
        assertNull(unloaded.modelDesc)

        val saf = EffectiveRuntimeConfig.parse("loaded=1\ndescriptor_backed=1\nn_ctx=2048\nn_threads=4\n")
        assertTrue(saf.loaded)
        assertTrue(saf.descriptorBacked)
        assertTrue(saf.lesSummary().contains("SAF FD"))
        assertTrue(saf.compactSummary().contains("SAF FD"))
    }

    @Test
    fun runtimeErrorCodes_haveSafePublicMessagesAndRecoveryActions() {
        for (code in RuntimeErrorCode.entries) {
            assertTrue("Empty message for $code", code.publicMessage.isNotBlank())
            assertFalse("Internal path leaked in $code", code.publicMessage.contains("/data/"))
            assertFalse("Pointer address leaked in $code", code.publicMessage.contains("0x"))
            assertFalse("Exception trace leaked in $code", code.publicMessage.contains("Exception"))
        }
        assertEquals(RecoveryAction.Reload, RuntimeErrorCode.PREFILL_FAILED.recovery)
        assertEquals(RecoveryAction.Reload, RuntimeErrorCode.MODEL_LOAD_FAILED.recovery)
        assertEquals(RecoveryAction.Reload, RuntimeErrorCode.CONTEXT_LENGTH_EXCEEDED.recovery)
        assertEquals(RecoveryAction.None, RuntimeErrorCode.INVALID_REQUEST.recovery)
        assertEquals(RecoveryAction.None, RuntimeErrorCode.RUNTIME_BUSY.recovery)
        assertEquals(RecoveryAction.None, RuntimeErrorCode.BACKEND_UNAVAILABLE.recovery)
    }
}
