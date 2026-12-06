package com.example.minicpm_v_demo

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.roundToInt

enum class RuntimePerformanceProfile(val preferencePrefix: String) {
    MAXIMUM("profile_maximum_"),
    NORMAL(""),
    SAVER("profile_saver_"),
}

data class RuntimeProfileSelection(
    val profile: RuntimePerformanceProfile,
    val config: RuntimeConfig,
)

data class RuntimeModelStructure(
    val nCtx: Int,
    val nUbatch: Int,
    val moeSlotBank: Int,
    val moePredictor: Boolean,
)

enum class LesMode {
    FASTEST,
    MEMORY_SAVER,
}

enum class CpuAffinityMode(val nativeCode: Int, val label: String) {
    DEFAULT(0, "System default (all cores)"),
    BIG_PRIME(1, "Big + Prime cores"),
    ;

    companion object {
        fun fromNativeCode(code: Int): CpuAffinityMode =
            entries.firstOrNull { it.nativeCode == code } ?: DEFAULT
    }
}

data class LabLoadOptions(
    val directIo: Boolean = false,
    val kvFlashProfile: Int = 0,
    val prewarm: Boolean = false,
    val ompBlocktimeMs: Int = -1,
) {
    init {
        require(kvFlashProfile in 0..3 && ompBlocktimeMs in -1..1)
    }
}

/**
 * User-configurable runtime and inference parameters.
 * Every single field propagates directly to `llama_jni.cpp` / `LlamaEngine` with real effect
 * (AGENTS.md Rule 5). Fields are explicitly partitioned into live-updatable vs reload-required.
 */
data class RuntimeConfig(
    val nCtx: Int = DEFAULT_N_CTX,
    val maxTokens: Int = DEFAULT_MAX_TOKENS,
    val nThreads: Int = DEFAULT_N_THREADS,
    val nThreadsBatch: Int = DEFAULT_N_THREADS_BATCH,
    val cpuAffinityMode: CpuAffinityMode = DEFAULT_CPU_AFFINITY_MODE,
    val nUbatch: Int = DEFAULT_N_UBATCH,
    val temperature: Float = DEFAULT_TEMPERATURE,
    val topK: Int = DEFAULT_TOP_K,
    val topP: Float = DEFAULT_TOP_P,
    val minP: Float = DEFAULT_MIN_P,
    val repeatPenalty: Float = DEFAULT_REPEAT_PENALTY,
    val seed: Int = DEFAULT_SEED,
    val lesMode: LesMode = LesMode.FASTEST,
    val moeSlotBank: Int = DEFAULT_MOE_SLOT_BANK,
    val moeExpertPredictor: Boolean = true,
    val lookaheadPrefetchDepth: Int = DEFAULT_PREFETCH_DEPTH,
) {
    fun sanitized(): RuntimeConfig {
        val cleanCtx = nCtx.coerceIn(MIN_N_CTX, MAX_N_CTX)
        val cleanMaxTokens = maxTokens.coerceIn(MIN_MAX_TOKENS, MAX_MAX_TOKENS)
        val cleanThreads = nThreads.coerceIn(MIN_THREADS, MAX_THREADS)
        val cleanThreadsBatch = nThreadsBatch.coerceIn(MIN_THREADS, MAX_THREADS)
        val cleanUbatch = nUbatch.coerceIn(MIN_UBATCH, MAX_UBATCH)
        val cleanTemp = ((temperature.coerceIn(0f, 2f) * 100f).roundToInt()) / 100f
        val cleanTopK = topK.coerceIn(0, 200)
        val cleanTopP = ((topP.coerceIn(0.05f, 1f) * 100f).roundToInt()) / 100f
        val cleanMinP = ((minP.coerceIn(0f, 0.5f) * 100f).roundToInt()) / 100f
        val cleanRepeat = ((repeatPenalty.coerceIn(1f, 1.5f) * 100f).roundToInt()) / 100f
        val cleanSeed = if (seed < 0) DEFAULT_SEED else seed
        val cleanSlotBank = moeSlotBank.coerceIn(MIN_SLOT_BANK, MAX_SLOT_BANK)
        val cleanDepth = lookaheadPrefetchDepth.coerceIn(0, MAX_PREFETCH_DEPTH)
        return copy(
            nCtx = cleanCtx,
            maxTokens = cleanMaxTokens,
            nThreads = cleanThreads,
            nThreadsBatch = cleanThreadsBatch,
            nUbatch = cleanUbatch,
            temperature = cleanTemp,
            topK = cleanTopK,
            topP = cleanTopP,
            minP = cleanMinP,
            repeatPenalty = cleanRepeat,
            seed = cleanSeed,
            moeSlotBank = cleanSlotBank,
            lookaheadPrefetchDepth = cleanDepth,
        )
    }

    /**
     * Effective slot bank passed to `llama_model_params.moe_slot_bank`.
     * Descriptor-backed (SAF) loads cannot use slot bank because LES reopens the path for `pread`.
     */
    fun effectiveSlotBankFor(descriptorBacked: Boolean): Int {
        if (descriptorBacked || lesMode == LesMode.FASTEST) return 0
        return moeSlotBank.coerceIn(MIN_SLOT_BANK, MAX_SLOT_BANK)
    }

    fun effectivePredictorFor(descriptorBacked: Boolean): Boolean =
        effectiveSlotBankFor(descriptorBacked) > 0 && moeExpertPredictor

    /** True if applying [other] on top of this loaded config requires unloading & reloading the model/context. */
    fun requiresReloadComparedTo(other: RuntimeConfig, descriptorBacked: Boolean): Boolean {
        val a = sanitized()
        val b = other.sanitized()
        return a.nCtx != b.nCtx ||
            a.nUbatch != b.nUbatch ||
            a.effectiveSlotBankFor(descriptorBacked) != b.effectiveSlotBankFor(descriptorBacked) ||
            a.effectivePredictorFor(descriptorBacked) != b.effectivePredictorFor(descriptorBacked)
    }

    internal fun structureFor(slotBankSupported: Boolean): RuntimeModelStructure =
        RuntimeModelStructure(
            nCtx, nUbatch, effectiveSlotBankFor(!slotBankSupported), effectivePredictorFor(!slotBankSupported),
        )

    companion object {
        const val MIN_N_CTX = 1024
        const val MAX_N_CTX = 8192
        const val DEFAULT_N_CTX = 4096

        const val MIN_MAX_TOKENS = 64
        const val MAX_MAX_TOKENS = 2048
        const val DEFAULT_MAX_TOKENS = 1024

        const val MIN_THREADS = 1
        const val MAX_THREADS = 8
        const val DEFAULT_N_THREADS = 4
        const val DEFAULT_N_THREADS_BATCH = 4
        // Promoted after P50 Pro C3 A/B sweep: 4T/4B pinned to Big+Prime (3x A78 + 1x X1) delivered
        // +18.1% decode / +19.4% prefill vs baseline with 0 extra RAM; homogeneous SoCs fall back safely.
        val DEFAULT_CPU_AFFINITY_MODE = CpuAffinityMode.BIG_PRIME

        const val MIN_UBATCH = 256
        const val MAX_UBATCH = 2048
        const val DEFAULT_N_UBATCH = 2048

        const val DEFAULT_TEMPERATURE = 0.7f
        const val DEFAULT_TOP_K = 0
        const val DEFAULT_TOP_P = 1.0f
        const val DEFAULT_MIN_P = 0.05f
        const val DEFAULT_REPEAT_PENALTY = 1.0f
        const val DEFAULT_SEED = -1 // -1 delegates to LLAMA_DEFAULT_SEED

        // Pin range verified in PLAN_002_GLM_REVIEW.md (A05): 16..864 slots for MiniCPM5-15B-A2.5B.
        const val MIN_SLOT_BANK = 16
        const val MAX_SLOT_BANK = 864
        const val DEFAULT_MOE_SLOT_BANK = 256

        // Pin range verified in llama.h:1020: 0..16.
        const val MAX_PREFETCH_DEPTH = 16
        const val DEFAULT_PREFETCH_DEPTH = 0

        private const val PREFS_NAME = "runtime_config_prefs"
        private const val K_N_CTX = "n_ctx"
        private const val K_MAX_TOKENS = "max_tokens"
        private const val K_N_THREADS = "n_threads"
        private const val K_N_THREADS_BATCH = "n_threads_batch"
        private const val K_CPU_AFFINITY = "cpu_affinity_mode"
        private const val K_N_UBATCH = "n_ubatch"
        private const val K_TEMP = "temperature"
        private const val K_TOP_K = "top_k"
        private const val K_TOP_P = "top_p"
        private const val K_MIN_P = "min_p"
        private const val K_REP = "repeat_penalty"
        private const val K_SEED = "seed"
        private const val K_LES_MODE = "les_mode"
        private const val K_SLOT_BANK = "moe_slot_bank"
        private const val K_PREDICTOR = "moe_expert_predictor"
        private const val K_PREFETCH = "les_prefetch_depth"

        private const val K_SELECTED_PERFORMANCE_PROFILE = "selected_performance_profile"

        private fun preferences(context: Context): SharedPreferences =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        fun selectedProfile(context: Context): RuntimePerformanceProfile =
            if (BuildConfig.RUNTIME_LAB) selectedProfile(preferences(context)) else RuntimePerformanceProfile.NORMAL

        internal fun selectedProfile(p: SharedPreferences): RuntimePerformanceProfile {
            val saved = p.getString(K_SELECTED_PERFORMANCE_PROFILE, null)
            return RuntimePerformanceProfile.entries.firstOrNull { it.name == saved } ?: RuntimePerformanceProfile.NORMAL
        }

        fun load(context: Context): RuntimeConfig = loadProfile(context, selectedProfile(context))

        fun loadProfile(context: Context, profile: RuntimePerformanceProfile): RuntimeConfig =
            load(preferences(context), if (BuildConfig.RUNTIME_LAB) profile else RuntimePerformanceProfile.NORMAL)

        internal fun load(
            p: SharedPreferences,
            profile: RuntimePerformanceProfile = selectedProfile(p),
        ): RuntimeConfig {
            val prefix = profile.preferencePrefix
            if (prefix.isNotEmpty() && !p.contains(prefix + K_N_CTX)) {
                // New profiles start with an editable copy of the configured Normal settings.
                return load(p, RuntimePerformanceProfile.NORMAL)
            }
            fun key(name: String) = prefix + name
            val modeName = p.getString(key(K_LES_MODE), LesMode.FASTEST.name)
            val mode = runCatching { LesMode.valueOf(modeName ?: LesMode.FASTEST.name) }
                .getOrDefault(LesMode.FASTEST)
            val affinityName = p.getString(key(K_CPU_AFFINITY), DEFAULT_CPU_AFFINITY_MODE.name)
            val affinity = runCatching { CpuAffinityMode.valueOf(affinityName ?: DEFAULT_CPU_AFFINITY_MODE.name) }
                .getOrDefault(DEFAULT_CPU_AFFINITY_MODE)
            val savedThreads = p.getInt(key(K_N_THREADS), DEFAULT_N_THREADS)
            val savedThreadsBatch = p.getInt(key(K_N_THREADS_BATCH), savedThreads)
            return RuntimeConfig(
                nCtx = p.getInt(key(K_N_CTX), DEFAULT_N_CTX),
                maxTokens = p.getInt(key(K_MAX_TOKENS), DEFAULT_MAX_TOKENS),
                nThreads = savedThreads,
                nThreadsBatch = savedThreadsBatch,
                cpuAffinityMode = affinity,
                nUbatch = p.getInt(key(K_N_UBATCH), DEFAULT_N_UBATCH),
                temperature = p.getFloat(key(K_TEMP), DEFAULT_TEMPERATURE),
                topK = p.getInt(key(K_TOP_K), DEFAULT_TOP_K),
                topP = p.getFloat(key(K_TOP_P), DEFAULT_TOP_P),
                minP = p.getFloat(key(K_MIN_P), DEFAULT_MIN_P),
                repeatPenalty = p.getFloat(key(K_REP), DEFAULT_REPEAT_PENALTY),
                seed = p.getInt(key(K_SEED), DEFAULT_SEED),
                lesMode = mode,
                moeSlotBank = p.getInt(key(K_SLOT_BANK), DEFAULT_MOE_SLOT_BANK),
                moeExpertPredictor = p.getBoolean(key(K_PREDICTOR), true),
                lookaheadPrefetchDepth = p.getInt(key(K_PREFETCH), DEFAULT_PREFETCH_DEPTH),
            ).sanitized()
        }

        fun save(
            context: Context,
            config: RuntimeConfig,
            profile: RuntimePerformanceProfile? = null,
        ) = save(preferences(context), config, profile, BuildConfig.RUNTIME_LAB)

        internal fun save(
            p: SharedPreferences,
            config: RuntimeConfig,
            profile: RuntimePerformanceProfile? = null,
            allowProfiles: Boolean = true,
        ) {
            val c = config.sanitized()
            val target = if (allowProfiles) profile ?: selectedProfile(p) else RuntimePerformanceProfile.NORMAL
            fun key(name: String) = target.preferencePrefix + name
            val editor = p.edit()
                .putInt(key(K_N_CTX), c.nCtx)
                .putInt(key(K_MAX_TOKENS), c.maxTokens)
                .putInt(key(K_N_THREADS), c.nThreads)
                .putInt(key(K_N_THREADS_BATCH), c.nThreadsBatch)
                .putString(key(K_CPU_AFFINITY), c.cpuAffinityMode.name)
                .putInt(key(K_N_UBATCH), c.nUbatch)
                .putFloat(key(K_TEMP), c.temperature)
                .putInt(key(K_TOP_K), c.topK)
                .putFloat(key(K_TOP_P), c.topP)
                .putFloat(key(K_MIN_P), c.minP)
                .putFloat(key(K_REP), c.repeatPenalty)
                .putInt(key(K_SEED), c.seed)
                .putString(key(K_LES_MODE), c.lesMode.name)
                .putInt(key(K_SLOT_BANK), c.moeSlotBank)
                .putBoolean(key(K_PREDICTOR), c.moeExpertPredictor)
                .putInt(key(K_PREFETCH), c.lookaheadPrefetchDepth)
            if (allowProfiles) editor.putString(K_SELECTED_PERFORMANCE_PROFILE, target.name)
            editor.apply()
        }
    }
}

/**
 * Effective native configuration queried directly from `llama_jni.cpp` (`getEffectiveConfigNative`).
 * Values are reported verbatim from the live `llama_model` / `llama_context` / sampler handles.
 */
data class EffectiveRuntimeConfig(
    val loaded: Boolean = false,
    val descriptorBacked: Boolean = false,
    val visionLoaded: Boolean = false,
    val modelDesc: String? = null,
    val modelSizeBytes: Long? = null,
    val nCtxTrain: Int? = null,
    val nCtx: Int? = null,
    val nBatch: Int? = null,
    val nUbatch: Int? = null,
    val nThreads: Int = RuntimeConfig.DEFAULT_N_THREADS,
    val nThreadsBatch: Int? = null,
    val cpuAffinityMode: String = "default",
    val cpuAffinityApplied: Boolean = false,
    val cpuBackendLibrary: String? = null,
    val labModelIo: String? = null,
    val labKvReceipt: String? = null,
    val labFlashReceipt: String? = null,
    val labLesReceipt: String? = null,
    val labOmpBlocktimeMs: Int? = null,
    val labOmpLibraryMode: Int? = null,
    val cpuAffinityMask: String? = null,
    val cpuPerfCores: String? = null,
    val moeSlotBank: Int = 0,
    val moePredictor: Boolean = false,
    val useExtraBufts: Boolean = true,
    val nativeBufferSummary: String? = null,
    val lesPrefetchDepth: Int = 0,
    val temperature: Float = RuntimeConfig.DEFAULT_TEMPERATURE,
    val topK: Int = RuntimeConfig.DEFAULT_TOP_K,
    val topP: Float = RuntimeConfig.DEFAULT_TOP_P,
    val minP: Float = RuntimeConfig.DEFAULT_MIN_P,
    val repeatPenalty: Float = RuntimeConfig.DEFAULT_REPEAT_PENALTY,
    val seed: Int = RuntimeConfig.DEFAULT_SEED,
    val kvPosition: Int? = null,
) {
    fun lesSummary(): String = when {
        descriptorBacked -> "SAF FD (mmap)"
        moeSlotBank > 0 -> {
            val pred = if (moePredictor) " + Predictor" else ""
            "LES Memory Saver ($moeSlotBank slots$pred, prefetch=$lesPrefetchDepth)"
        }
        else -> "LES Fastest (mmap, prefetch=$lesPrefetchDepth)"
    }

    fun threadsSummary(): String {
        val batchT = nThreadsBatch ?: nThreads
        val base = if (batchT == nThreads) "${nThreads}T" else "${nThreads}T/${batchT}B"
        val aff = if (cpuAffinityApplied && !cpuAffinityMask.isNullOrBlank()) " [$cpuAffinityMask]" else ""
        return "$base$aff"
    }

    fun compactSummary(): String {
        val ctx = nCtx?.toString() ?: "?"
        val les = if (moeSlotBank > 0) "Slots $moeSlotBank" else if (descriptorBacked) "SAF FD" else "Fastest"
        return "n_ctx $ctx · ${threadsSummary()} · $les · temp ${"%.2f".format(temperature)}"
    }

    companion object {
        fun parse(raw: String): EffectiveRuntimeConfig {
            val map = mutableMapOf<String, String>()
            for (line in raw.lineSequence()) {
                val idx = line.indexOf('=')
                if (idx > 0) {
                    map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
                }
            }
            return EffectiveRuntimeConfig(
                loaded = map["loaded"] == "1",
                descriptorBacked = map["descriptor_backed"] == "1",
                visionLoaded = map["vision_loaded"] == "1",
                modelDesc = map["model_desc"]?.takeIf { it.isNotBlank() },
                modelSizeBytes = map["model_size_bytes"]?.toLongOrNull(),
                nCtxTrain = map["n_ctx_train"]?.toIntOrNull(),
                nCtx = map["n_ctx"]?.toIntOrNull(),
                nBatch = map["n_batch"]?.toIntOrNull(),
                nUbatch = map["n_ubatch"]?.toIntOrNull(),
                nThreads = map["n_threads"]?.toIntOrNull() ?: RuntimeConfig.DEFAULT_N_THREADS,
                nThreadsBatch = map["n_threads_batch"]?.toIntOrNull(),
                cpuAffinityMode = map["cpu_affinity_mode"]?.takeIf { it.isNotBlank() } ?: "default",
                cpuAffinityApplied = map["cpu_affinity_applied"] == "1",
                cpuBackendLibrary = map["cpu_backend_library"],
                labModelIo = map["lab_model_io"],
                labKvReceipt = map["lab_kv_receipt"],
                labFlashReceipt = map["lab_flash_receipt"],
                labLesReceipt = map["lab_les_receipt"],
                labOmpBlocktimeMs = map["lab_omp_blocktime_ms"]?.toIntOrNull(),
                labOmpLibraryMode = map["lab_omp_library_mode"]?.toIntOrNull(),
                cpuAffinityMask = map["cpu_affinity_mask"]?.takeIf { it.isNotBlank() },
                cpuPerfCores = map["cpu_perf_cores"]?.takeIf { it.isNotBlank() },
                moeSlotBank = map["moe_slot_bank"]?.toIntOrNull() ?: 0,
                moePredictor = map["moe_predictor"] == "1",
                useExtraBufts = map["use_extra_bufts"] != "0",
                nativeBufferSummary = map["native_buffers"]?.takeIf { it.isNotBlank() },
                lesPrefetchDepth = map["les_prefetch_depth"]?.toIntOrNull() ?: 0,
                temperature = map["temp"]?.toFloatOrNull() ?: RuntimeConfig.DEFAULT_TEMPERATURE,
                topK = map["top_k"]?.toIntOrNull() ?: RuntimeConfig.DEFAULT_TOP_K,
                topP = map["top_p"]?.toFloatOrNull() ?: RuntimeConfig.DEFAULT_TOP_P,
                minP = map["min_p"]?.toFloatOrNull() ?: RuntimeConfig.DEFAULT_MIN_P,
                repeatPenalty = map["repeat_penalty"]?.toFloatOrNull() ?: RuntimeConfig.DEFAULT_REPEAT_PENALTY,
                seed = map["seed"]?.toIntOrNull() ?: RuntimeConfig.DEFAULT_SEED,
                kvPosition = map["kv_position"]?.toIntOrNull(),
            )
        }
    }
}
