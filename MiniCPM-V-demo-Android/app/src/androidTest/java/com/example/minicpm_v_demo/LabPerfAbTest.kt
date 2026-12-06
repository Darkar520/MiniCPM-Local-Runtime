package com.example.minicpm_v_demo

import android.content.Context
import android.net.Uri
import android.os.PowerManager
import android.os.Process
import android.system.Os
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class LabPerfAbTest {

    private var logFile: File? = null

    @Test
    fun runPerfCondition() {
        assumeTrue(BuildConfig.RUNTIME_LAB)
        val args = InstrumentationRegistry.getArguments()
        val condTag = args.getString("cond", "C2_v82")
        val nCtx = args.getString("n_ctx", "2048").toInt()
        val nThreads = args.getString("n_threads", "4").toInt()
        val nThreadsBatch = args.getString("n_threads_batch", nThreads.toString()).toInt()
        val affinityStr = args.getString("affinity", "auto").lowercase(Locale.US)
        val affinity: CpuAffinityMode? = when (affinityStr) {
            "big_prime" -> CpuAffinityMode.BIG_PRIME
            "default" -> CpuAffinityMode.DEFAULT
            else -> null // use RuntimeConfig default (promoted BIG_PRIME)
        }
        val maxTokens = args.getString("max_tokens", "128").toInt()
        val noExtraBuftsArg = args.getString("no_extra_bufts", "auto")
        val seed = args.getString("seed", "42").toInt()
        val runs = args.getString("runs", "3").toInt()
        val runQ1 = args.getString("run_q1", "true").toBoolean()
        val modelSource = args.getString("model_source", "legacy_saf")
        require(modelSource in setOf("legacy_saf", "canonical_saf", "private"))
        val canonical = modelSource != "legacy_saf"
        val moeSlotBank = args.getString("moe_slot_bank", "0").toInt()
        val predictor = args.getString("moe_predictor", "false").toBooleanStrict()
        val prefetchDepth = args.getString("prefetch_depth", "0").toInt()
        val ubatch = args.getString("n_ubatch", "2048").toInt()
        val ioThreads = args.getString("io_threads")?.toInt()
        val traceRouting = args.getString("les_trace", "false").toBooleanStrict()
        val decodeWindow = args.getString("les_decode_window", "false").toBooleanStrict()
        require(ioThreads == null || ioThreads in setOf(2, 4, 6, 8))
        require(moeSlotBank in setOf(0, 64, 128, 256, 384, 512))
        require(prefetchDepth in setOf(0, 1, 2, 4, 8))
        require(ubatch in setOf(256, 512, 1024, 2048))
        val prewarm = args.getString("prewarm", "false").toBooleanStrict()
        val options = LabLoadOptions(
            directIo = args.getString("direct_io", "false").toBooleanStrict(),
            kvFlashProfile = args.getString("kv_flash_profile", "0").toInt(),
            prewarm = prewarm,
            ompBlocktimeMs = args.getString("blocktime_ms", "-1").toInt(),
        )
        require(!canonical || !options.directIo || moeSlotBank > 0) {
            "Canonical direct I/O would otherwise allocate the entire expert carrier instead of mapping it."
        }
        require(!traceRouting || (moeSlotBank > 0 && !prewarm && !runQ1 && runs == 0))
        require(!prewarm || (moeSlotBank > 0 && decodeWindow))
        val waitPolicy = args.getString("wait_policy")?.uppercase(Locale.ROOT)
        require(waitPolicy == null || waitPolicy == "ACTIVE" || waitPolicy == "PASSIVE")
        ioThreads?.let { Os.setenv("LLAMA_MOE_IO_THREADS", it.toString(), true) }
        if (waitPolicy != null) {
            require(options.ompBlocktimeMs == -1) { "Wait policy is measured without a competing blocktime override." }
            Os.unsetenv("KMP_LIBRARY")
            Os.unsetenv("KMP_BLOCKTIME")
            Os.setenv("OMP_WAIT_POLICY", waitPolicy, true)
        }
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.tianchi.minicpmv.lab", app.packageName)
        if (decodeWindow) Os.setenv("LLAMA_MOE_DECODE_WINDOW", "1", true)
        if (traceRouting) {
            val trace = File(app.cacheDir, "les-calibration-routes.txt")
            Os.setenv("LLAMA_MOE_SWEEP", trace.absolutePath, true)
        }
        if (args.getString("les_counters") == "true") Os.setenv("LLAMA_MOE_LOG_EVERY_STEP", "1", true)
        if (prewarm) {
            val file = File(app.filesDir, "les-prewarm.txt")
            require(file.isFile && file.length() > 0) { "A model-specific routing table is required for prewarm." }
            Os.setenv("LLAMA_MOE_PREWARM", file.absolutePath, true)
        }

        logFile = File(app.cacheDir, "lab_perf_bench.log").apply { writeText("") }
        val pid = Process.myPid()

        val modelLabel = if (canonical) CANONICAL_FILENAME else "MiniCPM5-15B-A2.5B-AD-IQ3_XXS.gguf"
        val file = if (modelSource == "private") {
            File(LlamaEngine.modelDir(app), "minicpm5-15b-a2_5b-les/$CANONICAL_FILENAME")
        } else null
        val uri = if (file == null) {
            (LlamaEngine.getLocalGgufUri(app)
                ?: app.getSharedPreferences(MainActivity.LAB_PREFS, Context.MODE_PRIVATE)
                    .getString(MainActivity.LAB_URI, null))?.let(Uri::parse)
                ?: error("Missing persisted SAF URI in com.tianchi.minicpmv.lab")
        } else null
        val totalRamBytes = LlamaEngine.deviceTotalRamBytes(app)
        val inspection = file?.let { GgufHeaderInspector.inspect(it) }
            ?: LlamaEngine.inspectSafGguf(app, checkNotNull(uri), modelLabel)
        if (canonical) {
            assertEquals(6_819_610_624L, inspection.fileSizeBytes)
            assertTrue("Expected canonical LCO layout", inspection.hasLesLayout)
            assertEquals("minicpm5_moe", inspection.architecture)
        }
        val power = checkNotNull(app.getSystemService(PowerManager::class.java))
        log(
            "INSPECT",
            "cond=$condTag compat=${inspection.compatibility} ms=${inspection.inspectionTimeMs} " +
                "arch=${inspection.architecture} ver=${inspection.version} tensors=${inspection.tensorCount} " +
                "kv=${inspection.kvCount} has_les=${inspection.hasLesLayout} " +
                "rec_no_extra_bufts=${inspection.recommendedNoExtraBufts} " +
                "rec_no_extra_bufts_mem=${inspection.recommendedNoExtraBuftsForMemory(totalRamBytes)} " +
                "extra_bufts_reason=\"${inspection.extraBuftsDecisionReason(totalRamBytes)}\" " +
                "repack_eligible=${inspection.repackEligibleTensorCount} " +
                "kleidiai_eligible=${inspection.kleidiAiEligibleTensorCount} " +
                "types=${inspection.dominantTensorSummary(6)}"
        )
        assertTrue("Expected compatible GGUF, got ${inspection.compatibility}", inspection.isCompatible)

        val explicitNoExtraBufts: Boolean? = when (noExtraBuftsArg.lowercase(Locale.US)) {
            "true" -> true
            "false" -> false
            else -> null // automatic from GgufHeaderInspector
        }

        LlamaEngine.setEnableThinkingPref(app, false)
        val engine = LlamaEngine.getInstance(app)

        runBlocking {
            withTimeout(600_000) {
                val initState = engine.state.first {
                    it is LlamaState.Initialized || it is LlamaState.ModelReady || it is LlamaState.Error
                }
                assertTrue("Unexpected init state: $initState", initState !is LlamaState.Error)

                val mappedCpuLibs = readMappedGgmlCpuLibs()
                log(
                    "ENV",
                    "cond=$condTag pid=$pid cpuset=${readFileTrim("/proc/self/cpuset")} " +
                        "cpus_allowed=${readProcField("Cpus_allowed_list")} " +
                        "loaded_cpu_variant=${engine.loadedCpuVariant} mapped_cpu_libs=$mappedCpuLibs " +
                        "n_ctx=$nCtx n_threads=$nThreads n_threads_batch=$nThreadsBatch " +
                        "affinity=${affinity?.name ?: "AUTO"} max_tokens=$maxTokens no_extra_bufts_arg=$noExtraBuftsArg seed=$seed runs=$runs"
                )
                log("MEM_BEFORE_LOAD", readMemSummary())

                engine.unloadModel()
                val fltBeforeLoad = readFaults()
                val tLoad0 = SystemClock.elapsedRealtimeNanos()
                suspend fun load(descriptor: Int) = engine.loadModel(
                    pathToModel = file?.absolutePath.orEmpty(),
                    nCtx = nCtx,
                    temperature = 0f,
                    topK = 0,
                    topP = 1f,
                    minP = 0f,
                    repeatPenalty = 1f,
                    seed = seed,
                    nThreads = nThreads,
                    nThreadsBatch = nThreadsBatch,
                    cpuAffinityMode = affinity,
                    nUbatch = ubatch,
                    moeSlotBank = moeSlotBank,
                    moeExpertPredictor = predictor,
                    prefetchDepth = prefetchDepth,
                    noExtraBufts = explicitNoExtraBufts,
                    laboratoryDescriptor = descriptor,
                    displayNameOverride = modelLabel,
                    ggufInspection = inspection,
                    labOptions = options,
                )
                if (file != null) {
                    load(-1)
                } else {
                    checkNotNull(app.contentResolver.openFileDescriptor(checkNotNull(uri), "r")).use { load(it.fd) }
                }
                val loadMs = (SystemClock.elapsedRealtimeNanos() - tLoad0) / 1_000_000.0
                val fltAfterLoad = readFaults()
                val eff = engine.effectiveConfig.value
                log(
                    "LOADED",
                    String.format(
                        Locale.US,
                        "cond=%s load_ms=%.1f majflt_delta=%d minflt_delta=%d n_ctx=%s n_threads=%s n_threads_batch=%s " +
                            "affinity_mode=%s affinity_applied=%s affinity_mask=%s perf_cores=%s use_extra_bufts=%s " +
                            "native_buffers=%s desc=%s",
                        condTag, loadMs, fltAfterLoad.first - fltBeforeLoad.first, fltAfterLoad.second - fltBeforeLoad.second,
                        eff?.nCtx, eff?.nThreads, eff?.nThreadsBatch,
                        eff?.cpuAffinityMode, eff?.cpuAffinityApplied, eff?.cpuAffinityMask, eff?.cpuPerfCores,
                        eff?.useExtraBufts, eff?.nativeBufferSummary ?: "none", eff?.modelDesc
                    )
                )
                log("MEM_AFTER_LOAD", readMemSummary())
                log("EFFECTIVE", "source=$modelSource backend=${eff?.cpuBackendLibrary} requested_ubatch=$ubatch ubatch=${eff?.nUbatch} " +
                    "bank=${eff?.moeSlotBank} predictor=${eff?.moePredictor} prefetch=${eff?.lesPrefetchDepth} " +
                    "direct=${eff?.labModelIo} kv=${eff?.labKvReceipt} flash=${eff?.labFlashReceipt} " +
                    "les=${eff?.labLesReceipt} blocktime_ms=${eff?.labOmpBlocktimeMs} " +
                    "omp_library_mode=${eff?.labOmpLibraryMode} requested_wait_policy=${waitPolicy ?: "default"}")
                if (waitPolicy != null) {
                    val active = waitPolicy == "ACTIVE"
                    val expectedMode = if (active) OMP_LIBRARY_TURNAROUND else OMP_LIBRARY_THROUGHPUT
                    val expectedBlocktime = if (active) Int.MAX_VALUE else 0
                    assertEquals("OpenMP library mode for $waitPolicy", expectedMode, eff?.labOmpLibraryMode)
                    assertEquals("OpenMP blocktime for $waitPolicy", expectedBlocktime, eff?.labOmpBlocktimeMs)
                }
                log("THREADS_LOADED", readThreadMasks().toString())
                if (canonical) {
                    assertEquals(moeSlotBank, eff?.moeSlotBank)
                    // The canonical model routes 16 of 160 experts per token.
                    // Below the full expert count the engine caps ubatch to bank/top-k.
                    val expectedUbatch = if (moeSlotBank in 1 until 160) {
                        minOf(ubatch, moeSlotBank / 16)
                    } else ubatch
                    assertEquals(expectedUbatch, eff?.nUbatch)
                    if (options.directIo) assertTrue(eff?.labModelIo?.contains("direct_io = true") == true)
                    if (options.kvFlashProfile == 2) {
                        assertTrue(eff?.labKvReceipt?.contains("K (q8_0)") == true)
                        assertTrue(eff?.labKvReceipt?.contains("V (q8_0)") == true)
                    }
                    if (options.ompBlocktimeMs >= 0) assertEquals(options.ompBlocktimeMs, eff?.labOmpBlocktimeMs)
                    if (ioThreads != null && moeSlotBank > 0) {
                        assertTrue("I/O worker count not verified", eff?.labLesReceipt?.contains("io_threads=$ioThreads ") == true)
                    }
                }

                if (runQ1) {
                    engine.clearKv()
                    val (q1Text, q1Out) = runTurn(engine, PROMPT_Q1, 64)
                    log(
                        "QUALITY_Q1",
                        String.format(
                            Locale.US,
                            "cond=%s reason=%s prompt_tok=%s out_tok=%s prefill_ms=%s prefill_tps=%s ttft_ms=%s decode_tps=%s text=%s",
                            condTag, q1Out.reason, q1Out.promptTokens, q1Out.completionTokens,
                            q1Out.prefillMs?.let { String.format(Locale.US, "%.1f", it) } ?: "null",
                            q1Out.prefillTokPerSec?.let { String.format(Locale.US, "%.3f", it) } ?: "null",
                            q1Out.ttftMs,
                            q1Out.decodeTokPerSec?.let { String.format(Locale.US, "%.3f", it) } ?: "null",
                            q1Text.trim().replace('\n', ' ')
                        )
                    )
                }

                if (canonical && runQ1) {
                    for ((prompt, expected) in QUALITY_CASES) {
                        engine.clearKv()
                        val (text, outcome) = runTurn(engine, prompt, 64)
                        log("QUALITY_CASE", "cond=$condTag reason=${outcome.reason} sha256=${sha256(text.trim())}")
                        assertEquals(FinishReason.Completed, outcome.reason)
                        assertEquals(expected, text.trim())
                    }
                }

                for (iter in 0..runs) {
                    if (canonical && android.os.Build.VERSION.SDK_INT >= 29) {
                        val thermal = power.currentThermalStatus
                        log("THERMAL_STATUS", "before=$thermal")
                        check(thermal < PowerManager.THERMAL_STATUS_SEVERE) { "Thermal stop before run $iter" }
                    }
                    val label = if (iter == 0) "warmup" else "run$iter"
                    engine.clearKv()
                    val flt0 = readFaults()
                    val tempBefore = readCpuMaxTempC()
                    val prompt = if (traceRouting) ROUTING_CALIBRATION_PROMPT else PROMPT_P1
                    val (text, outcome) = runTurn(engine, prompt, maxTokens)
                    val flt1 = readFaults()
                    val tempAfter = readCpuMaxTempC()
                    val hash = sha256(text)
                    log(
                        "RUN",
                        String.format(
                            Locale.US,
                            "cond=%s iter=%s reason=%s prompt_tok=%s out_tok=%s prefill_ms=%s prefill_tps=%s " +
                                "ttft_ms=%s total_ms=%s decode_tps=%s majflt=%d minflt=%d " +
                                "text_sha256=%s text_len=%d cpus_allowed=%s cpu_max_c=%.1f->%.1f",
                            condTag, label, outcome.reason, outcome.promptTokens, outcome.completionTokens,
                            outcome.prefillMs?.let { String.format(Locale.US, "%.1f", it) } ?: "null",
                            outcome.prefillTokPerSec?.let { String.format(Locale.US, "%.3f", it) } ?: "null",
                            outcome.ttftMs, outcome.totalMs,
                            outcome.decodeTokPerSec?.let { String.format(Locale.US, "%.3f", it) } ?: "null",
                            flt1.first - flt0.first, flt1.second - flt0.second,
                            hash, text.length, readProcField("Cpus_allowed_list"), tempBefore, tempAfter
                        )
                    )
                    log("MEM_${label.uppercase(Locale.US)}", readMemSummary())
                    if (canonical) {
                        log("THREADS_$label", readThreadMasks().toString())
                        assertTrue(outcome.reason == FinishReason.Completed || outcome.reason == FinishReason.Length)
                    }
                }

                engine.unloadModel()
                log("MEM_AFTER_UNLOAD", readMemSummary())
            }
        }
    }

    @Test
    fun verifyReversibleCpuAffinityOnHuawei() {
        assumeTrue(BuildConfig.RUNTIME_LAB)
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.tianchi.minicpmv.lab", app.packageName)
        assertEquals("0-7", readProcField("Cpus_allowed_list"))
        logFile = File(app.cacheDir, "lab_perf_bench.log").apply { writeText("") }
        val model = File(LlamaEngine.modelDir(app), "minicpm5-15b-a2_5b-les/$CANONICAL_FILENAME")
        val engine = LlamaEngine.getInstance(app)

        runBlocking {
            withTimeout(120_000) {
                val init = engine.state.first { it is LlamaState.Initialized || it is LlamaState.Error }
                assertTrue(init is LlamaState.Initialized)
                try {
                    engine.loadModel(
                        pathToModel = model.absolutePath,
                        nCtx = 2048,
                        nThreads = 4,
                        nThreadsBatch = 4,
                        cpuAffinityMode = CpuAffinityMode.BIG_PRIME,
                        moeSlotBank = 0,
                        noExtraBufts = true,
                    )
                    assertEquals("4-7", engine.effectiveConfig.value?.cpuAffinityMask)
                    val four = readThreadMasks().filterValues { it.mask in setOf("4", "5", "6", "7") }
                    assertEquals(setOf("4", "5", "6", "7"), four.values.map { it.mask }.toSet())
                    log("AFFINITY_4T", "pid=${Process.myPid()} $four")

                    val threeConfig = RuntimeConfig(nThreads = 3, nThreadsBatch = 3, cpuAffinityMode = CpuAffinityMode.BIG_PRIME)
                    assertTrue(engine.applyRuntimeConfigLive(threeConfig))
                    assertEquals("4-6", engine.effectiveConfig.value?.cpuAffinityMask)
                    val afterResize = readThreadMasks()
                    val three = afterResize.filterValues { it.mask in setOf("4", "5", "6") }
                    assertEquals(setOf("4", "5", "6"), three.values.map { it.mask }.toSet())
                    (four.keys - three.keys).forEach { tid ->
                        afterResize[tid]?.let { assertEquals("0-7", it.mask) }
                    }
                    log("AFFINITY_3T", "pid=${Process.myPid()} $afterResize")

                    assertTrue(engine.applyRuntimeConfigLive(threeConfig.copy(cpuAffinityMode = CpuAffinityMode.DEFAULT)))
                    val restored = readThreadMasks()
                    (four.keys + three.keys).forEach { tid ->
                        restored[tid]?.let { assertEquals("0-7", it.mask) }
                    }
                    assertEquals("0-7", engine.effectiveConfig.value?.cpuAffinityMask)
                    assertFalse(checkNotNull(engine.effectiveConfig.value).cpuAffinityApplied)
                    log("AFFINITY_DEFAULT", "pid=${Process.myPid()} $restored")
                } finally {
                    engine.unloadModel()
                }
            }
        }
    }

    @Test
    fun verifyNegativeControlIncompatibleAndCorruptPreserveLoadedModel() {
        assumeTrue(BuildConfig.RUNTIME_LAB)

        val app = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.tianchi.minicpmv.lab", app.packageName)
        logFile = File(app.cacheDir, "lab_perf_bench.log").apply { writeText("") }

        val validUriStr = LlamaEngine.getLocalGgufUri(app)
            ?: app.getSharedPreferences(MainActivity.LAB_PREFS, Context.MODE_PRIVATE)
                .getString(MainActivity.LAB_URI, null)
            ?: error("Missing persisted SAF URI")
        val validUri = Uri.parse(validUriStr)

        // Reset saved RuntimeConfig so promoted defaults (4T/4B + BIG_PRIME) are exercised cleanly
        RuntimeConfig.save(app, RuntimeConfig())
        LlamaEngine.setEnableThinkingPref(app, false)
        val engine = LlamaEngine.getInstance(app)

        runBlocking {
            withTimeout(300_000) {
                val initState = engine.state.first {
                    it is LlamaState.Initialized || it is LlamaState.ModelReady || it is LlamaState.Error
                }
                assertTrue(initState !is LlamaState.Error)
                assertEquals("Expected promoted v82 CPU variant on Snapdragon 888", "v82", engine.loadedCpuVariant)

                // 1. Load valid MiniCPM5 first with promoted defaults (auto RAM-guarded noExtraBufts + BIG_PRIME)
                val totalRam = LlamaEngine.deviceTotalRamBytes(app)
                val validInsp = LlamaEngine.inspectSafGguf(app, validUri, "MiniCPM5-15B-A2.5B-AD-IQ3_XXS.gguf")
                assertEquals(GgufCompatibility.COMPATIBLE_STANDARD, validInsp.compatibility)
                assertTrue(
                    "Expected RAM-guarded noExtraBufts=true on 6.19 GB model / 8 GB RAM",
                    validInsp.recommendedNoExtraBuftsForMemory(totalRam)
                )
                checkNotNull(app.contentResolver.openFileDescriptor(validUri, "r")).use { pfd ->
                    engine.loadModel(
                        pathToModel = "",
                        nCtx = 2048,
                        temperature = 0.0f,
                        topK = 0,
                        topP = 1.0f,
                        minP = 0.0f,
                        repeatPenalty = 1.0f,
                        seed = 42,
                        noExtraBufts = null, // automatic RAM-budgeted policy
                        laboratoryDescriptor = pfd.fd,
                        displayNameOverride = "MiniCPM5-15B-A2.5B-AD-IQ3_XXS.gguf",
                        ggufInspection = validInsp,
                    )
                }
                val eff = checkNotNull(engine.effectiveConfig.value)
                log(
                    "PROMOTED_DEFAULTS",
                    "cpu=${engine.loadedCpuVariant} n_threads=${eff.nThreads}/${eff.nThreadsBatch} " +
                        "affinity_mode=${eff.cpuAffinityMode} affinity_applied=${eff.cpuAffinityApplied} " +
                        "mask=${eff.cpuAffinityMask} use_extra_bufts=${eff.useExtraBufts} " +
                        "buffers=${eff.nativeBufferSummary}"
                )
                assertEquals(4, eff.nThreads)
                assertEquals(4, eff.nThreadsBatch)
                assertEquals("big_prime", eff.cpuAffinityMode)
                assertTrue("Expected BIG_PRIME affinity applied on P50 Pro", eff.cpuAffinityApplied)
                assertEquals("4-7", eff.cpuAffinityMask)
                assertFalse("Expected RAM-guarded use_extra_bufts=false on 6.19 GB / 8 GB RAM", eff.useExtraBufts)

                val flagsBefore = engine.labResourceFlags()
                val sessionBefore = engine.sessionVersion.value
                assertTrue("Model should be ready before negative control", engine.state.value is LlamaState.ModelReady)
                assertTrue("Native handles should be live", flagsBefore != 0)

                // 2. Tiny synthetic incompatible Prism/PTQ1_0 GGUF header (never touches or executes real Bonsai weights)
                val synthIncompatible = File(app.cacheDir, "synthetic_prism_ptq10_neg.gguf").apply {
                    writeBytes(buildTinyIncompatiblePrismGguf())
                }
                val corruptFile = File(app.cacheDir, "corrupt_trunc_neg.gguf").apply {
                    writeBytes("GGUF\u0003\u0000\u0000\u0000\u0001\u0000".toByteArray(Charsets.ISO_8859_1))
                }
                try {
                    val synthInsp = GgufHeaderInspector.inspect(synthIncompatible)
                    log(
                        "NEG_SYNTH_PRISM",
                        "compat=${synthInsp.compatibility} ms=${synthInsp.inspectionTimeMs} " +
                            "arch=${synthInsp.architecture} has_prism=${synthInsp.hasPrismHadamard} " +
                            "unsupported=${synthInsp.unsupportedTensorTypes} backend=${synthInsp.requiredBackend}"
                    )
                    assertEquals(GgufCompatibility.INCOMPATIBLE_FORMAT, synthInsp.compatibility)
                    assertEquals("qwen35", synthInsp.architecture)
                    assertTrue(synthInsp.hasPrismHadamard)
                    assertEquals(1, synthInsp.unsupportedTensorTypes[143])
                    assertTrue(synthInsp.rejectionDialogMessage().contains("Prism"))
                    assertTrue(synthInsp.rejectionDialogMessage().contains("PTQ1_0"))

                    val prismErr = runCatching {
                        engine.loadModel(pathToModel = synthIncompatible.absolutePath)
                    }.exceptionOrNull()
                    assertTrue("Expected IncompatibleGgufException, got $prismErr", prismErr is IncompatibleGgufException)

                    // 3. Truncated corrupt header negative control
                    val corruptErr = runCatching {
                        engine.loadModel(pathToModel = corruptFile.absolutePath)
                    }.exceptionOrNull()
                    assertTrue("Expected IncompatibleGgufException for truncated file, got $corruptErr", corruptErr is IncompatibleGgufException)
                } finally {
                    synthIncompatible.delete()
                    corruptFile.delete()
                }

                // 4. Verify previously loaded MiniCPM5 model stayed 100% intact (no crash, no unload, same handles & session)
                assertTrue("Loaded model must stay ModelReady", engine.state.value is LlamaState.ModelReady)
                assertEquals("Native handles must remain untouched", flagsBefore, engine.labResourceFlags())
                assertEquals("Session version must remain untouched", sessionBefore, engine.sessionVersion.value)

                engine.clearKv()
                val (q1Text, q1Out) = runTurn(engine, PROMPT_Q1, 64)
                log(
                    "NEG_PRESERVED_Q1",
                    String.format(
                        Locale.US,
                        "reason=%s prefill_tps=%.3f decode_tps=%.3f text=%s",
                        q1Out.reason, q1Out.prefillTokPerSec ?: -1.0, q1Out.decodeTokPerSec ?: -1.0, q1Text.trim()
                    )
                )
                assertEquals(FinishReason.Completed, q1Out.reason)
                assertEquals("703 alpha beta gamma delta epsilon zeta eta theta", q1Text.trim())

                engine.unloadModel()
                assertEquals(0, engine.labResourceFlags())
                log("NEG_CTRL_PASS", "Promoted defaults verified + synthetic PTQ1_0 & truncated headers rejected pre-JNI while preserving loaded MiniCPM5")
            }
        }
    }

    private fun buildTinyIncompatiblePrismGguf(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun u32(v: Int) = out.write(java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun u64(v: Long) = out.write(java.nio.ByteBuffer.allocate(8).order(java.nio.ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        fun str(s: String) { val b = s.toByteArray(Charsets.UTF_8); u64(b.size.toLong()); out.write(b) }
        out.write("GGUF".toByteArray(Charsets.US_ASCII))
        u32(3) // version
        u64(1L) // 1 tensor
        u64(2L) // 2 kvs
        str("general.architecture"); u32(8); str("qwen35")
        str("prism.hadamard.block_size"); u32(4); u32(128)
        str("blk.0.attn_q.weight"); u32(2); u64(128L); u64(128L); u32(143); u64(0L)
        return out.toByteArray()
    }

    private suspend fun runTurn(
        engine: LlamaEngine,
        prompt: String,
        maxTokens: Int,
    ): Pair<String, RequestOutcome> {
        val sb = StringBuilder()
        var terminal: RequestOutcome? = null
        engine.generate(prompt, predictLength = maxTokens).collect { ev ->
            when (ev) {
                is GenerationEvent.Text -> sb.append(ev.fragment)
                is GenerationEvent.Terminal -> terminal = ev.outcome
            }
        }
        return sb.toString() to checkNotNull(terminal)
    }

    private fun readMappedGgmlCpuLibs(): String = runCatching {
        File("/proc/self/maps").readLines()
            .filter { it.contains("libggml-cpu") }
            .map { it.substringAfterLast('/').trim() }
            .distinct()
            .sorted()
            .joinToString(",")
            .ifBlank { "none" }
    }.getOrDefault("unreadable")

    private fun readCpuMaxTempC(): Double = runCatching {
        var maxT = -1.0
        for (z in 22..33) {
            val raw = File("/sys/class/thermal/thermal_zone$z/temp").readText().trim().toDoubleOrNull() ?: continue
            val c = raw / 1000.0
            if (c > maxT) maxT = c
        }
        maxT
    }.getOrDefault(-1.0)

    private fun readFileTrim(path: String): String =
        runCatching { File(path).readText().trim() }.getOrDefault("NA")

    private fun readProcField(key: String): String = runCatching {
        File("/proc/self/status").readLines()
            .firstOrNull { it.startsWith("$key:") }
            ?.substringAfter(":")
            ?.trim()
            ?: "NA"
    }.getOrDefault("NA")

    private fun readMemSummary(): String =
        "VmHWM=${readProcField("VmHWM")} VmRSS=${readProcField("VmRSS")} RssAnon=${readProcField("RssAnon")} RssFile=${readProcField("RssFile")} VmSwap=${readProcField("VmSwap")}"

    private fun readFaults(): Pair<Long, Long> = runCatching {
        val raw = File("/proc/self/stat").readText()
        val afterComm = raw.substringAfterLast(") ").trim().split(" ")
        val minflt = afterComm[7].toLong()
        val majflt = afterComm[9].toLong()
        majflt to minflt
    }.getOrDefault(-1L to -1L)

    private fun sha256(s: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun log(tag: String, msg: String) {
        val line = "[$tag] $msg"
        Log.i("LabPerfBench", line)
        runCatching { logFile?.appendText("$line\n") }
    }

    private data class ThreadMask(val name: String, val mask: String)

    private fun readThreadMasks(): Map<Int, ThreadMask> =
        File("/proc/self/task").listFiles().orEmpty().mapNotNull { task ->
            runCatching {
                val lines = File(task, "status").readLines()
                val name = lines.first { it.startsWith("Name:") }.substringAfter(':').trim()
                val mask = lines.first { it.startsWith("Cpus_allowed_list:") }.substringAfter(':').trim()
                if (name == "llama-engine" || mask != "0-7") task.name.toInt() to ThreadMask(name, mask) else null
            }.getOrNull()
        }.toMap().toSortedMap()

    companion object {
        private const val CANONICAL_FILENAME = "MiniCPM5-15B-A2_5B-Q3_gud-LCO.gguf"
        private const val OMP_LIBRARY_TURNAROUND = 2
        private const val OMP_LIBRARY_THROUGHPUT = 3
        private const val ROUTING_CALIBRATION_PROMPT =
            "Explain how to reproduce an engineering experiment. Give separate steps " +
                "for controlling initial conditions, recording the procedure, repeating the measurement, " +
                "and reporting uncertainty."
        private val QUALITY_CASES = listOf(
            PROMPT_Q1 to "703 alpha beta gamma delta epsilon zeta eta theta",
            "Sort the integers 9, 2, 7 in ascending order. Output only the numbers separated by one space."
                to "2 7 9",
            "What is the English uppercase form of the letters in lab? Output only the three uppercase letters."
                to "LAB",
        )
        const val PROMPT_Q1 =
            "Compute 37 times 19. Reply on one line: the integer, one space, then the words alpha beta gamma delta epsilon zeta eta theta in that order. No punctuation."
        const val PROMPT_P1 =
            "Explain step by step how a modern mobile system-on-chip manages big.LITTLE CPU clusters, LPDDR5 memory bandwidth, UFS flash storage page cache, and thermal throttling when executing a large sparse Mixture-of-Experts language model locally on an 8 GB RAM smartphone. Structure your answer into four numbered sections: 1. CPU Scheduling, 2. Memory Hierarchy, 3. Storage I/O and Page Faults, and 4. Thermal Control. Provide two concrete technical sentences per section."
    }
}
