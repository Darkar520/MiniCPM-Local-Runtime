package com.example.minicpm_v_demo

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

sealed class LlamaState {
    object Uninitialized : LlamaState()
    object Initializing : LlamaState()
    object Initialized : LlamaState()
    object LoadingModel : LlamaState()
    object ModelReady : LlamaState()
    object ProcessingSystemPrompt : LlamaState()
    object PrefillingImage : LlamaState()
    object ProcessingUserPrompt : LlamaState()
    object Generating : LlamaState()
    object UnloadingModel : LlamaState()
    data class Error(val exception: RuntimeError) : LlamaState()
}

class LlamaEngine private constructor(
    private val context: Context,
    private val nativeLibDir: String
) {

    companion object {
        private val TAG = LlamaEngine::class.java.simpleName

        @Volatile
        private var instance: LlamaEngine? = null

        // Per-turn token budget. iOS demo (MTMDParams.swift) uses 100 because
        // ANE makes generation fast enough that the cap is rarely hit; on
        // Android with CPU-only inference users complained about replies
        // getting truncated mid-sentence, so we raise it to a safer ceiling.
        // 512 tokens is roughly 250-350 Chinese characters per turn, which
        // covers the vast majority of single-turn answers; the n_ctx=4096
        // buffer plus shift_context() in llama_jni.cpp still keeps multi-turn
        // chats stable.
        const val DEFAULT_PREDICT_LENGTH = 1024

        const val MODEL_SUBDIR = "models"

        private const val PREFS_NAME = "model_prefs"
        private const val KEY_SELECTED_MODEL = "selected_model_id"
        private const val KEY_IMAGE_MAX_SLICE = "image_max_slice_nums"
        private const val KEY_MODEL_SWITCHED = "model_switched"
        private const val KEY_ENABLE_THINKING = "enable_thinking"
        private const val KEY_LOCAL_GGUF_URI = "local_gguf_uri"
        private const val KEY_LOCAL_GGUF_NAME = "local_gguf_name"
        private const val KEY_PREFER_LOCAL_GGUF = "prefer_local_gguf"

        // MiniCPM-V's hard upper bound on slice count.  Values higher than 9
        // get clamped by clip.cpp::get_best_grid anyway; we cap on the UI
        // side to keep the slider semantics honest.
        const val MIN_IMAGE_SLICE = 1
        const val MAX_IMAGE_SLICE = 9
        // Out-of-the-box we run with MiniCPM-V's full slice budget (9 =
        // the model's built-in default) so first-launch image quality
        // matches what the model card promises.  Users who care about
        // prefill latency drop the chat-page slider down to 1 (no
        // slicing, ~9x fewer image tokens).
        const val DEFAULT_IMAGE_SLICE = MAX_IMAGE_SLICE

        fun getInstance(context: Context): LlamaEngine =
            instance ?: synchronized(this) {
                instance ?: context.applicationContext.let { app ->
                    val nativeLibDir = app.applicationInfo.nativeLibraryDir
                    require(nativeLibDir.isNotBlank()) { "Expected a valid native library path!" }
                    LlamaEngine(app, nativeLibDir).also { instance = it }
                }
            }

        private fun prefs(context: Context): SharedPreferences =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        fun getSelectedModel(context: Context): ModelInfo {
            val modelId = prefs(context).getString(KEY_SELECTED_MODEL, ModelInfo.DEFAULT_MODEL.id) ?: ModelInfo.DEFAULT_MODEL.id
            return ModelInfo.AVAILABLE_MODELS.find { it.id == modelId } ?: ModelInfo.DEFAULT_MODEL
        }

        fun setSelectedModel(context: Context, modelId: String) {
            prefs(context).edit().putString(KEY_SELECTED_MODEL, modelId).apply()
        }

        fun markModelSwitched(context: Context) {
            prefs(context).edit().putBoolean(KEY_MODEL_SWITCHED, true).apply()
        }

        fun consumeModelSwitched(context: Context): Boolean {
            val switched = prefs(context).getBoolean(KEY_MODEL_SWITCHED, false)
            if (switched) {
                prefs(context).edit().putBoolean(KEY_MODEL_SWITCHED, false).apply()
            }
            return switched
        }

        // Slice cap is persisted globally (not per-model) - users keep
        // their preferred speed / quality trade-off across model swaps,
        // and v4 / v4.6 / 2.6 all use the same slicing semantics.
        fun getImageMaxSliceNums(context: Context): Int =
            prefs(context).getInt(KEY_IMAGE_MAX_SLICE, DEFAULT_IMAGE_SLICE)
                .coerceIn(MIN_IMAGE_SLICE, MAX_IMAGE_SLICE)

        fun setImageMaxSliceNumsPref(context: Context, n: Int) {
            val clamped = n.coerceIn(MIN_IMAGE_SLICE, MAX_IMAGE_SLICE)
            prefs(context).edit().putInt(KEY_IMAGE_MAX_SLICE, clamped).apply()
        }

        fun getEnableThinking(context: Context): Boolean =
            prefs(context).getBoolean(KEY_ENABLE_THINKING, false)

        fun setEnableThinkingPref(context: Context, enable: Boolean) {
            prefs(context).edit().putBoolean(KEY_ENABLE_THINKING, enable).apply()
        }

        fun getLocalGgufUri(context: Context): String? =
            prefs(context).getString(KEY_LOCAL_GGUF_URI, null)?.takeIf { it.isNotBlank() }

        fun getLocalGgufName(context: Context): String? =
            prefs(context).getString(KEY_LOCAL_GGUF_NAME, null)?.takeIf { it.isNotBlank() }

        fun prefersLocalGguf(context: Context): Boolean =
            prefs(context).getBoolean(KEY_PREFER_LOCAL_GGUF, false)

        fun setLocalGguf(context: Context, uri: String?, displayName: String?) {
            val ed = prefs(context).edit()
            if (uri.isNullOrBlank()) {
                ed.remove(KEY_LOCAL_GGUF_URI).remove(KEY_LOCAL_GGUF_NAME)
                    .remove(KEY_PREFER_LOCAL_GGUF)
                if (BuildConfig.RUNTIME_LAB) {
                    context.getSharedPreferences(MainActivity.LAB_PREFS, Context.MODE_PRIVATE)
                        .edit().remove(MainActivity.LAB_URI).apply()
                }
            } else {
                ed.putString(KEY_LOCAL_GGUF_URI, uri)
                    .putString(KEY_LOCAL_GGUF_NAME, displayName ?: "local.gguf")
                    .putBoolean(KEY_PREFER_LOCAL_GGUF, true)
            }
            ed.apply()
        }

        fun deviceTotalRamBytes(context: Context): Long? = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val mi = android.app.ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mi)
            mi.totalMem.takeIf { it > 0L }
        }.getOrNull()

        /**
         * Fast (<50 ms) read-only GGUF header inspection over a SAF URI without copying bytes or
         * unloading any currently loaded model.
         */
        fun inspectSafGguf(context: Context, uri: android.net.Uri, displayName: String? = null): GgufInspectionResult {
            return try {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: return GgufInspectionResult(
                        compatibility = GgufCompatibility.INCOMPATIBLE_FORMAT,
                        displayName = displayName,
                        failureReason = "Unable to open selected document descriptor in read-only mode",
                    )
                pfd.use { GgufHeaderInspector.inspect(it, displayName) }
            } catch (e: Exception) {
                GgufInspectionResult(
                    compatibility = GgufCompatibility.INCOMPATIBLE_FORMAT,
                    displayName = displayName,
                    failureReason = e.message ?: "Failed to inspect selected GGUF (${e.javaClass.simpleName})",
                )
            }
        }

        fun modelDir(context: Context): String =
            File(context.filesDir, MODEL_SUBDIR).absolutePath

        fun modelDirFor(context: Context, model: ModelInfo): String =
            File(modelDir(context), model.id).absolutePath

        fun modelPath(context: Context): String {
            val model = getSelectedModel(context)
            return File(modelDirFor(context, model), model.ggufFileName).absolutePath
        }

        fun mmprojPath(context: Context): String? {
            val model = getSelectedModel(context)
            val mmproj = model.mmprojFileName ?: return null
            return File(modelDirFor(context, model), mmproj).absolutePath
        }

        fun acousticPath(context: Context): String? {
            val model = getSelectedModel(context)
            val acoustic = model.acousticFileName ?: return null
            return File(modelDirFor(context, model), acoustic).absolutePath
        }

        fun layoutPath(context: Context): String? {
            val model = getSelectedModel(context)
            val layout = model.layoutFileName ?: return null
            return File(modelDirFor(context, model), layout).absolutePath
        }

        /**
         * QNN context binary for the OCR vision tower, or null when the model
         * declares none. Never part of [modelsExist]: the file is optional and
         * its absence only downgrades OCR to the ggml vision tower.
         */
        /**
         * Directory the QNN context binaries live in, or null when the selected
         * model declares none. The file inside is per Hexagon generation and is
         * resolved by [QnnVit]; this only answers "where".
         */
        fun qnnDirPath(context: Context): String? {
            val model = getSelectedModel(context)
            if (model.qnnArchMd5.isEmpty()) return null
            return modelDirFor(context, model)
        }

        /**
         * Legacy single-file location, kept so `QnnVit.findBinary` can still see
         * a binary from before multi-arch support. Returns null when the model
         * declares no QNN artifact at all.
         */
        fun qnnVitPath(context: Context): String? {
            val model = getSelectedModel(context)
            if (model.qnnArchMd5.isEmpty()) return null
            return File(modelDirFor(context, model), QnnVit.DEFAULT_BINARY_NAME).absolutePath
        }

        fun modelsExist(context: Context): Boolean {
            val model = getSelectedModel(context)
            if (!File(modelPath(context)).exists()) return false
            if (model.isOcr) {
                val mp = mmprojPath(context) ?: return false
                val lp = layoutPath(context) ?: return false
                return File(mp).exists() && File(lp).exists()
            }
            if (model.isTextOnly) return true
            if (model.isTts) {
                val ap = acousticPath(context) ?: return true
                return File(ap).exists()
            }
            val mp = mmprojPath(context) ?: return true
            return File(mp).exists()
        }

        // Rename map for files that were previously sideloaded with a
        // different name and now need to match the iOS demo's filenames so a
        // re-push isn't required. Keyed by ModelInfo.id; values are
        // (oldName -> newName) pairs scoped to that model's sub-directory.
        // Maps any historical filename (left) to the current canonical name
        // (right) for files that may already exist in a user's per-model
        // sub-directory. Each entry is consulted on app start; if a left-hand
        // file is found it is renamed to the right-hand one. MD5 checks then
        // either accept it or trigger a re-download. Keep the rename targets
        // in sync with [ModelInfo.AVAILABLE_MODELS].
        private val LEGACY_FILE_RENAMES: Map<String, List<Pair<String, String>>> = mapOf(
            "minicpm-v-4_6-instruct" to listOf(
                // Earliest sideloaded LLM name, then our previous demo name,
                // both rolled forward to the released HF filename. The GGUF
                // content is byte-stable across these names (LFS-hashed on
                // HF, MD5-pinned on OBS) so renaming is safe.
                "MiniCPM-V4.6-instruct-Q4_K_M.gguf" to "MiniCPM-V-4_6-Q4_K_M.gguf",
                "minicpmv46-llm-Q4_K_M.gguf" to "MiniCPM-V-4_6-Q4_K_M.gguf"
                // NOTE: deliberately *not* renaming the legacy mmproj
                // filenames here; their bytes are not necessarily compatible
                // with the demo's current clip.cpp. They are purged outright
                // by [STALE_MMPROJ_NAMES] below.
            ),
            "minicpm5-0.9b" to listOf(
                // Pre-release name (`0.9B`) → post-release HF/MS name (`1B`).
                // The pre-release gguf came from a pre-public OBS bucket and
                // may be byte-identical to or slightly different from the
                // OpenBMB-published HF/MS variant; the downstream MD5/LFS
                // check inside downloadFile will accept the matching bytes
                // or quietly trigger a re-download, so renaming is always
                // safe.
                "MiniCPM5-0.9B-Q4_K_M.gguf" to "MiniCPM5-1B-Q4_K_M.gguf"
            ),
            "voxcpm2" to listOf(
                // BaseLM was quantized from F16 to Q4_K_M (~3.1 GB → ~1.0 GB).
                "VoxCPM2-BaseLM-F16.gguf" to "VoxCPM2-BaseLM-Q4_K_M.gguf"
            )
        )

        // Previous OCR checkpoint. Bytes do not match the current files, so
        // renaming would fail the MD5 check anyway. Delete them.
        private val STALE_OCR_NAMES = listOf(
            "MiniCPM-V-4_6-OCR-Q4_K_M.gguf",
            "MiniCPM-V-4_6-OCR-mmproj-F16.gguf",
        )

        // Pre-v2.0 the v4.6 mmproj came from a temporary OBS bucket and went
        // through several incompatible revisions (pre-release / sealed
        // minicpmv4_6 / demo-merger). To keep the rollout clean we purge any
        // file that matches a known stale name; modelsExist() then reports
        // "missing" and the new HF/MS racing download fetches the canonical
        // OpenBMB-published `mmproj-model-f16.gguf` (whose MD5 is pinned in
        // ModelInfo and verified after download).
        private val STALE_MMPROJ_NAMES: Map<String, List<String>> = mapOf(
            "minicpm-v-4_6-instruct" to listOf(
                "mmproj-v46-model-f16.gguf",
                // v1.7-v1.9 demo: bytes converted on the Support-iOS-Demo
                // branch (clip.projector_type=merger). Upstream master mtmd
                // accepts the original minicpmv4_6 projector natively so we
                // no longer need this re-conversion; the file would also
                // fail the new MD5 anyway.
                "mmproj-model-merger-f16.gguf"
                // Intentionally NOT listing "mmproj-model-f16.gguf" here:
                // that IS the canonical name from v2.0 onwards. If a user
                // has a stale copy from an even earlier OBS revision sitting
                // under that name, the MD5 check inside downloadFile will
                // delete it and re-download cleanly.
            )
        )

        // One-shot migration: previously all model files lived flat under models/.
        // With multiple models (v4, v4.6, ...) some filenames collide (e.g. mmproj-model-f16.gguf),
        // so each model now gets its own subdirectory keyed by ModelInfo.id.
        // Also handles renaming files that have been sideloaded under a
        // legacy name (see [LEGACY_FILE_RENAMES]).
        fun migrateLegacyLayoutIfNeeded(context: Context) {
            val rootDir = File(modelDir(context))
            if (!rootDir.exists()) return

            for (model in ModelInfo.AVAILABLE_MODELS) {
                val targetDir = File(rootDir, model.id)
                val flatGguf = File(rootDir, model.ggufFileName)
                val flatMmproj = model.mmprojFileName?.let { File(rootDir, it) }
                if (flatGguf.exists() || (flatMmproj != null && flatMmproj.exists())) {
                    if (!targetDir.exists()) targetDir.mkdirs()
                    if (flatGguf.exists()) {
                        val dst = File(targetDir, model.ggufFileName)
                        if (!dst.exists() && flatGguf.renameTo(dst)) {
                            Log.i(TAG, "Migrated legacy ${model.ggufFileName} into ${model.id}/")
                        }
                    }
                    if (flatMmproj != null && flatMmproj.exists() && model.mmprojFileName != null) {
                        val dst = File(targetDir, model.mmprojFileName)
                        if (!dst.exists() && flatMmproj.renameTo(dst)) {
                            Log.i(TAG, "Migrated legacy ${model.mmprojFileName} into ${model.id}/")
                        }
                    }
                    val flatLayout = model.layoutFileName?.let { File(rootDir, it) }
                    if (flatLayout != null && flatLayout.exists() && model.layoutFileName != null) {
                        if (!targetDir.exists()) targetDir.mkdirs()
                        val dst = File(targetDir, model.layoutFileName)
                        if (!dst.exists() && flatLayout.renameTo(dst)) {
                            Log.i(TAG, "Migrated legacy ${model.layoutFileName} into ${model.id}/")
                        }
                    }
                }
                if (model.isOcr) {
                    val perModelDir = File(rootDir, model.id)
                    if (perModelDir.exists()) {
                        for (name in STALE_OCR_NAMES) {
                            val f = File(perModelDir, name)
                            if (f.exists() && f.delete()) {
                                Log.i(TAG, "Purged stale OCR file ${model.id}/$name")
                            }
                        }
                    }
                }

                LEGACY_FILE_RENAMES[model.id]?.let { renames ->
                    val perModelDir = File(rootDir, model.id)
                    if (!perModelDir.exists()) return@let
                    for ((oldName, newName) in renames) {
                        val src = File(perModelDir, oldName)
                        val dst = File(perModelDir, newName)
                        if (src.exists() && !dst.exists() && src.renameTo(dst)) {
                            Log.i(TAG, "Renamed legacy ${model.id}/$oldName -> $newName")
                        }
                    }
                }

                // Purge any stale mmproj cached under a previous filename:
                // the OBS object behind that name has been re-converted at
                // least once and the cached bytes may be incompatible with
                // the demo's current clip.cpp (would crash inside
                // mtmd_init_from_file). Companion .tmp from a partial old
                // download is dropped too. This is intentionally one-way -
                // we never try to "rescue" the bytes by renaming.
                STALE_MMPROJ_NAMES[model.id]?.let { stale ->
                    val perModelDir = File(rootDir, model.id)
                    if (!perModelDir.exists()) return@let
                    for (name in stale) {
                        val f = File(perModelDir, name)
                        if (f.exists() && f.delete()) {
                            Log.i(TAG, "Purged stale mmproj ${model.id}/$name (incompatible OBS revision)")
                        }
                        val tmp = File(perModelDir, "$name.tmp")
                        if (tmp.exists() && tmp.delete()) {
                            Log.i(TAG, "Purged stale mmproj tmp ${model.id}/$name.tmp")
                        }
                    }
                }
            }
        }

        // Maps a selected [ModelInfo] to the matching MiniCPM-V family version
        // tag that the (legacy) fork mtmd-ios.h would have returned via
        // mtmd_get_minicpmv_version.  Used in [loadModel] to push the value
        // down to native after loadMmproj.
        //   - 46  : MiniCPM-V-4.6 instruct (the demo's only V-4.6 build)
        //   - 5   : MiniCPM-V-4 (corresponds to upstream `clip.minicpmv_version=5`)
        //   - 0   : no match / unknown -> native treats as "no vision-version
        //           gating; use default n_ctx + plain assistant prefix"
        // Kept in the companion object so [downloadModels] / [loadModel] /
        // any future callers can reuse the same mapping without re-grepping
        // model ids in three places.
        fun inferMinicpmvVersion(model: ModelInfo): Int = when (model.id) {
            "minicpm-v-4_6-instruct" -> 46
            "minicpm-v-4"            -> 5
            // OCR 1.0 text tower is Qwen3.5. 471 folds the image into the
            // user turn and uses an empty <think> assistant header.
            "minicpm-ocr-1.0"        -> 471
            else                     -> 0
        }

        private fun modelScopeFileUrl(model: ModelInfo, remotePath: String): URL {
            // iOS OCR uses the ModelScope repo API. Nested FilePath is not
            // encoded. Other models keep the resolve URL this demo already races.
            return if (model.isOcr) {
                URL(
                    "https://modelscope.cn/api/v1/models/${model.msRepo}/repo" +
                        "?Revision=${model.msBranch}&FilePath=$remotePath"
                )
            } else {
                URL("https://www.modelscope.cn/models/${model.msRepo}/resolve/${model.msBranch}/$remotePath")
            }
        }

        // Per-file source descriptor used by [downloadFileMultiSource] / racing.
        private data class FileSource(val label: String, val url: URL)

        // Racing winner state passed from header-probe goroutines to the
        // body-streaming logic. [conn] is the still-open HttpURLConnection
        // whose response headers we accepted; the loser connections are
        // disconnected before [body] is reached.
        private data class RaceWinner(
            val index: Int,
            val source: String,
            val conn: HttpURLConnection,
            val responseCode: Int,
            val contentLength: Long,
        )

        suspend fun downloadModels(
            context: Context,
            onProgress: (String) -> Unit
        ) = withContext(Dispatchers.IO) {
            val model = getSelectedModel(context)
            val dir = File(modelDirFor(context, model))
            if (!dir.exists()) dir.mkdirs()

            // Per file, build the *full* candidate-source list. HF + MS run
            // in parallel; directGgufUrl/directMmprojUrl, if present, are
            // registered as a third candidate. The first source to deliver
            // valid response headers wins, the others get disconnected.
            // Mirrors iOS opt-r1's MBModelDownloadHelperV2.downloadV2.
            data class FileSpec(
                val name: String,
                val sources: List<FileSource>,
                val md5: String?,
            )

            val ggufSources = mutableListOf<FileSource>()
            val mmprojSources = mutableListOf<FileSource>()
            val acousticSources = mutableListOf<FileSource>()
            val layoutSources = mutableListOf<FileSource>()

            if (model.hasHfMsSources) {
                val hfBase = "https://huggingface.co/${model.hfRepo}/resolve/${model.hfBranch}"
                ggufSources.add(FileSource("HuggingFace", URL("$hfBase/${model.ggufRemotePath}")))
                ggufSources.add(FileSource("ModelScope", modelScopeFileUrl(model, model.ggufRemotePath)))
                if (model.isTts) {
                    model.acousticRemotePath?.let { rp ->
                        acousticSources.add(FileSource("HuggingFace", URL("$hfBase/$rp")))
                        acousticSources.add(FileSource("ModelScope", modelScopeFileUrl(model, rp)))
                    }
                } else if (!model.isTextOnly) {
                    model.mmprojRemotePath?.let { rp ->
                        mmprojSources.add(FileSource("HuggingFace", URL("$hfBase/$rp")))
                        mmprojSources.add(FileSource("ModelScope", modelScopeFileUrl(model, rp)))
                    }
                }
                if (model.isOcr) {
                    model.layoutRemotePath?.let { rp ->
                        layoutSources.add(FileSource("HuggingFace", URL("$hfBase/$rp")))
                        layoutSources.add(FileSource("ModelScope", modelScopeFileUrl(model, rp)))
                    }
                }
            }
            if (!model.directGgufUrl.isNullOrBlank()) {
                ggufSources.add(FileSource(context.getString(R.string.source_direct), URL(model.directGgufUrl)))
            }
            if (model.isTts && !model.directAcousticUrl.isNullOrBlank()) {
                acousticSources.add(FileSource(context.getString(R.string.source_direct), URL(model.directAcousticUrl)))
            }
            if (!model.isTextOnly && !model.isTts && !model.directMmprojUrl.isNullOrBlank()) {
                mmprojSources.add(FileSource(context.getString(R.string.source_direct), URL(model.directMmprojUrl)))
            }

            if (ggufSources.isEmpty()) {
                throw RuntimeException("Model ${model.id} has no GGUF download source configured")
            }
            if (model.isTts && acousticSources.isEmpty()) {
                throw RuntimeException("Model ${model.id} has no acoustic GGUF download source configured")
            }
            if (!model.isTextOnly && !model.isTts && mmprojSources.isEmpty()) {
                throw RuntimeException("Model ${model.id} has no mmproj download source configured")
            }
            if (model.isOcr && layoutSources.isEmpty()) {
                throw RuntimeException("Model ${model.id} has no layout ONNX download source configured")
            }

            val files = mutableListOf(
                FileSpec(model.ggufFileName, ggufSources, model.ggufMd5),
            )
            if (model.isTts && model.acousticFileName != null) {
                files.add(FileSpec(model.acousticFileName, acousticSources, model.acousticMd5))
            }
            if (!model.isTextOnly && !model.isTts && model.mmprojFileName != null) {
                files.add(FileSpec(model.mmprojFileName, mmprojSources, model.mmprojMd5))
            }
            if (model.isOcr && model.layoutFileName != null) {
                files.add(FileSpec(model.layoutFileName, layoutSources, model.layoutMd5))
            }

            val racedLabel = files.first().sources.joinToString("+") { it.label }
            onProgress(context.getString(R.string.download_race_start, racedLabel))

            for (file in files) {
                downloadFileMultiSource(context, dir, file.name, file.sources, file.md5, onProgress)
            }

            // The QNN context binary is optional and per-Hexagon-generation, so
            // it is fetched last, only when this device could actually use one,
            // and a failure never blocks the model: OCR simply stays on the CPU
            // tower. 868 MiB is a large tail, so it is announced separately
            // rather than hidden inside the model progress.
            if (model.isOcr && model.hasHfMsSources) {
                val arch = QnnVit.deviceArch(context)
                if (arch != null && model.qnnArchMd5.containsKey(arch)) {
                    val name = QnnVit.binaryNameFor(arch)
                    val remote = (model.qnnRemoteDir ?: "") + name
                    val hfBase = "https://huggingface.co/${model.hfRepo}/resolve/${model.hfBranch}"
                    val qnnSources = listOf(
                        FileSource("HuggingFace", URL("$hfBase/$remote")),
                        FileSource("ModelScope", modelScopeFileUrl(model, remote)),
                    )
                    onProgress(context.getString(R.string.download_qnn_start, name))
                    try {
                        downloadFileMultiSource(context, dir, name, qnnSources,
                                                model.qnnArchMd5[arch], onProgress)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Log.w(TAG, "QNN binary for Hexagon v$arch not fetched; " +
                                "OCR will use the ggml vision tower", e)
                    }
                }
            }

            onProgress(context.getString(R.string.download_all_complete))
        }

        /**
         * Multi-source racing download.
         *
         * Launches one HttpURLConnection GET per [sources] entry in parallel.
         * The first connection whose response headers indicate success
         * (HTTP 200/206 with positive Content-Length, or 416 with a valid
         * Content-Range matching the local `.tmp`) wins; the others are
         * disconnected immediately. The winner's body is streamed to disk
         * exactly the same way [downloadFile] does it for the single-source
         * path, including resume semantics, MD5 verification, and progress
         * reporting tagged with the winning source label.
         *
         * If every source fails before any of them produces headers, the
         * race surfaces a single combined RuntimeException to the caller.
         *
         * Mirrors iOS opt-r1's MBModelDownloadHelperV2.downloadV2 (race the
         * URLSessionDownloadTask `didReceiveResponse` callbacks). Implementing
         * this on Android uses `HttpURLConnection.responseCode` as the
         * synchronous header gate — it blocks the worker dispatcher thread
         * until the server sends the first byte of the status line, which is
         * the exact moment we want to compare for a winner.
         */
        private suspend fun downloadFileMultiSource(
            context: Context,
            dir: File,
            fileName: String,
            sources: List<FileSource>,
            expectedMd5: String?,
            onProgress: (String) -> Unit,
        ) {
            require(sources.isNotEmpty()) { "downloadFileMultiSource: empty sources" }

            // Single source -> bypass race plumbing entirely.
            if (sources.size == 1) {
                val (label, url) = sources.first()
                downloadFile(context, dir, fileName, url, label, expectedMd5, onProgress)
                return
            }

            val targetFile = File(dir, fileName)
            val tmpFile = File(dir, "$fileName.tmp")

            // Fast path: same as downloadFile - if target already exists and
            // MD5 matches the manifest, treat as done.
            if (targetFile.exists() && expectedMd5 != null) {
                onProgress(context.getString(R.string.download_verifying_existing, fileName))
                val actual = computeMd5(targetFile)
                if (actual.equals(expectedMd5, ignoreCase = true)) {
                    onProgress(context.getString(R.string.download_file_ready, fileName))
                    Log.i(TAG, "$fileName already present and MD5 matches, skipping download")
                    if (tmpFile.exists()) tmpFile.delete()
                    return
                }
                Log.w(TAG, "$fileName already present but MD5 mismatch (got $actual, want $expectedMd5); re-downloading")
                targetFile.delete()
                if (tmpFile.exists()) tmpFile.delete()
            }

            val resumeFrom = if (tmpFile.exists()) tmpFile.length() else 0L
            if (resumeFrom > 0) {
                onProgress(context.getString(R.string.download_resuming, fileName, (resumeFrom / (1024 * 1024)).toInt()))
                Log.i(TAG, "Resuming $fileName from $resumeFrom bytes via ${sources.size}-way race")
            } else {
                onProgress(context.getString(R.string.download_race_fetching, sources.joinToString("+") { it.label }, fileName))
                Log.i(TAG, "Race-downloading $fileName from ${sources.size} sources")
            }

            coroutineScope {
                val winnerSlot = CompletableDeferred<RaceWinner>()
                val failedCount = AtomicInteger(0)
                val totalSources = sources.size
                val openConns = ConcurrentHashMap<Int, HttpURLConnection>()

                val jobs = sources.mapIndexed { idx, src ->
                    launch(Dispatchers.IO) {
                        var conn: HttpURLConnection? = null
                        try {
                            conn = (src.url.openConnection() as HttpURLConnection).apply {
                                connectTimeout = 10_000
                                readTimeout = 120_000
                                requestMethod = "GET"
                                instanceFollowRedirects = true
                                setRequestProperty("User-Agent", "MiniCPMV-demo/1.0")
                                if (resumeFrom > 0) {
                                    setRequestProperty("Range", "bytes=$resumeFrom-")
                                }
                            }
                            openConns[idx] = conn
                            Log.i(TAG, "race[$idx] ${src.label} -> ${src.url} start")

                            val code = conn.responseCode

                            // 416 == server thinks we already have everything.
                            // Treat as a valid winner with len=-1 so the body
                            // loop short-circuits and just finalises .tmp.
                            if (code == 416) {
                                val totalLen = parseContentRangeTotal(conn.getHeaderField("Content-Range"))
                                if (totalLen != null && tmpFile.length() == totalLen) {
                                    if (winnerSlot.complete(RaceWinner(idx, src.label, conn!!, 416, -1L))) return@launch
                                    conn.disconnect()
                                    return@launch
                                }
                                throw RuntimeException("$src.label: HTTP 416 but local .tmp size ${tmpFile.length()} != server $totalLen")
                            }

                            if (code !in 200..206) {
                                throw RuntimeException("${src.label}: HTTP $code")
                            }
                            val contentLen = conn.contentLength.toLong()
                            if (contentLen <= 0L) {
                                // Some mirrors return chunked-encoded responses
                                // without Content-Length. Still acceptable, the
                                // streaming loop just won't show a percentage.
                                Log.w(TAG, "race[$idx] ${src.label}: headers OK but no Content-Length")
                            }
                            Log.i(TAG, "race[$idx] ${src.label} headers OK: code=$code len=$contentLen")

                            if (!winnerSlot.complete(RaceWinner(idx, src.label, conn!!, code, contentLen))) {
                                // Lost the race - drop the connection so the
                                // server-side socket is closed promptly.
                                conn.disconnect()
                            }
                        } catch (e: CancellationException) {
                            conn?.disconnect()
                            throw e
                        } catch (e: Throwable) {
                            try { conn?.disconnect() } catch (_: Throwable) {}
                            val fc = failedCount.incrementAndGet()
                            Log.w(TAG, "race[$idx] ${src.label} failed (${fc}/${totalSources}): ${e.message}")
                            if (fc >= totalSources && !winnerSlot.isCompleted) {
                                winnerSlot.completeExceptionally(
                                    RuntimeException("$fileName: all $totalSources sources failed")
                                )
                            }
                        }
                    }
                }

                val winner = winnerSlot.await()
                onProgress(context.getString(R.string.download_race_winner, winner.source, fileName))
                Log.i(TAG, "race winner for $fileName: idx=${winner.index} source=${winner.source} code=${winner.responseCode}")

                // Cancel everyone else first so their sockets stop pulling
                // bytes before we start streaming the winner.
                jobs.forEachIndexed { idx, job ->
                    if (idx != winner.index) {
                        openConns[idx]?.disconnect()
                        job.cancel()
                    }
                }

                streamWinnerToDisk(context, winner, tmpFile, targetFile, fileName, expectedMd5, resumeFrom, onProgress)
            }
        }

        /**
         * Streams a successful [winner] connection body into [tmpFile], then
         * promotes to [targetFile] and verifies MD5. Carries the resume
         * semantics from [downloadFile] (206 -> append, 200 -> truncate, 416
         * -> finalise as-is) so race winners are observationally equivalent
         * to single-source downloads.
         */
        private fun streamWinnerToDisk(
            context: Context,
            winner: RaceWinner,
            tmpFile: File,
            targetFile: File,
            fileName: String,
            expectedMd5: String?,
            resumeFrom: Long,
            onProgress: (String) -> Unit,
        ) {
            val source = winner.source
            val conn = winner.conn
            try {
                if (winner.responseCode == 416) {
                    Log.i(TAG, "$fileName: server reports complete (HTTP 416 via race)")
                } else {
                    val acceptedResume = winner.responseCode == HttpURLConnection.HTTP_PARTIAL // 206
                    val effectiveStart = if (acceptedResume) resumeFrom else 0L
                    val totalSize = if (winner.contentLength > 0) winner.contentLength + effectiveStart else -1L

                    if (winner.responseCode == HttpURLConnection.HTTP_OK && resumeFrom > 0) {
                        Log.w(TAG, "$fileName: server returned 200 instead of 206; restarting from 0")
                        if (tmpFile.exists()) tmpFile.delete()
                    }

                    conn.inputStream.use { input ->
                        FileOutputStream(tmpFile, acceptedResume && resumeFrom > 0).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var totalRead = effectiveStart
                            var lastProgressTime = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                totalRead += read
                                val now = System.currentTimeMillis()
                                if (now - lastProgressTime > 500) {
                                    lastProgressTime = now
                                    val msg = if (totalSize > 0) {
                                        val pct = totalRead * 100 / totalSize
                                        val mb = totalRead / (1024 * 1024)
                                        val totalMb = totalSize / (1024 * 1024)
                                        "$fileName: $pct% ($mb/$totalMb MB) [$source]"
                                    } else {
                                        val mb = totalRead / (1024 * 1024)
                                        "$fileName: $mb MB [$source]"
                                    }
                                    onProgress(msg)
                                }
                            }
                            output.flush()
                            try {
                                output.fd.sync()
                            } catch (e: Throwable) {
                                Log.w(TAG, "fsync failed for $fileName (continuing): ${e.message}")
                            }
                        }
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }

                if (expectedMd5 != null) {
                    onProgress(context.getString(R.string.download_verifying_md5, source, fileName))
                    val actual = computeMd5(targetFile)
                    if (!actual.equals(expectedMd5, ignoreCase = true)) {
                        Log.e(TAG, "$fileName MD5 mismatch: expected $expectedMd5, got $actual")
                        targetFile.delete()
                        if (tmpFile.exists()) tmpFile.delete()
                        throw RuntimeException(
                            context.getString(R.string.download_md5_failed, fileName, expectedMd5, actual)
                        )
                    }
                    Log.i(TAG, "$fileName MD5 OK ($actual)")
                }

                onProgress(context.getString(R.string.download_file_complete, fileName, (targetFile.length() / (1024 * 1024)).toInt()))
                Log.i(TAG, "$fileName saved to ${targetFile.absolutePath} (winner=$source)")
            } finally {
                try { conn.disconnect() } catch (_: Throwable) {}
            }
        }

        // Downloads a single file with HTTP Range-based resume. The on-disk
        // staging file is `<fileName>.tmp`; if it already exists from a prior
        // (interrupted) attempt we re-issue the request with `Range: bytes=N-`
        // so the server only sends the missing tail. The .tmp file is
        // deliberately preserved across cancellations / process death so the
        // user can resume seamlessly the next time `downloadModels` runs.
        //
        // Server response handling:
        //   - 200 OK  : server ignored Range (or .tmp was empty) -> overwrite from 0
        //   - 206 Partial Content : append missing tail to existing .tmp
        //   - 416 Range Not Satisfiable : .tmp is already the full file -> finalize
        private fun downloadFile(
            context: Context,
            dir: File,
            fileName: String,
            url: URL,
            source: String,
            expectedMd5: String?,
            onProgress: (String) -> Unit
        ) {
            val targetFile = File(dir, fileName)
            val tmpFile = File(dir, "$fileName.tmp")

            // Fast path: if the file is already on disk and its hash matches,
            // skip re-downloading. Saves 500MB-1GB on app reinstall / dev
            // iteration when the previous download is still valid.
            if (targetFile.exists() && expectedMd5 != null) {
                onProgress(context.getString(R.string.download_verifying_existing_src, source, fileName))
                val actual = computeMd5(targetFile)
                if (actual.equals(expectedMd5, ignoreCase = true)) {
                    onProgress(context.getString(R.string.download_file_ready, fileName))
                    Log.i(TAG, "$fileName already present and MD5 matches, skipping download")
                    // Stale .tmp from an even older interrupted attempt - drop it.
                    if (tmpFile.exists()) tmpFile.delete()
                    return
                }
                Log.w(TAG, "$fileName already present but MD5 mismatch (got $actual, want $expectedMd5); re-downloading")
                targetFile.delete()
                // The cached .tmp (if any) belonged to a previous, mismatching
                // version; better to start clean.
                if (tmpFile.exists()) tmpFile.delete()
            }

            val resumeFrom = if (tmpFile.exists()) tmpFile.length() else 0L
            if (resumeFrom > 0) {
                val mb = resumeFrom / (1024 * 1024)
                onProgress(context.getString(R.string.download_resuming_src, source, fileName, mb.toInt()))
                Log.i(TAG, "Resuming $fileName from $resumeFrom bytes ($source: $url)")
            } else {
                onProgress(context.getString(R.string.download_fetching_file, source, fileName))
                Log.i(TAG, "Downloading $fileName from $source: $url")
            }

            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 120000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MiniCPMV-demo/1.0")
                if (resumeFrom > 0) {
                    setRequestProperty("Range", "bytes=$resumeFrom-")
                }
            }

            try {
                val responseCode = conn.responseCode

                // 416: server thinks we already have everything. Verify size
                // matches Content-Range total before treating .tmp as complete.
                if (responseCode == 416 /* RANGE_NOT_SATISFIABLE */) {
                    val totalLen = parseContentRangeTotal(conn.getHeaderField("Content-Range"))
                    if (totalLen != null && tmpFile.length() == totalLen) {
                        Log.i(TAG, "$fileName: server reports complete (HTTP 416, size=$totalLen)")
                    } else {
                        // .tmp is somehow larger than server's file (different
                        // mirror? truncated download earlier?). Reset.
                        Log.w(TAG, "$fileName: HTTP 416 but local size ${tmpFile.length()} != server $totalLen; restarting")
                        tmpFile.delete()
                        throw RuntimeException(context.getString(R.string.download_416_mismatch, source))
                    }
                } else {
                    val acceptedResume = responseCode == HttpURLConnection.HTTP_PARTIAL // 206
                    val isOk = responseCode == HttpURLConnection.HTTP_OK // 200
                    if (!acceptedResume && !isOk) {
                        throw RuntimeException("$source returned $responseCode for $fileName")
                    }

                    // 200 means the server didn't honor Range - either we asked
                    // for bytes=0- (then 200/206 are equivalent), or the server
                    // doesn't support ranges. Either way, restart from 0.
                    if (isOk && resumeFrom > 0) {
                        Log.w(TAG, "$fileName: server returned 200 instead of 206; restarting from 0")
                        if (tmpFile.exists()) tmpFile.delete()
                    }

                    val effectiveStart = if (acceptedResume) resumeFrom else 0L
                    val remaining = conn.contentLength.toLong() // -1 if unknown
                    val totalSize = if (remaining > 0) remaining + effectiveStart else -1L

                    conn.inputStream.use { input ->
                        // append=true only when we actually got 206 and are
                        // continuing the existing .tmp; otherwise truncate.
                        FileOutputStream(tmpFile, acceptedResume && resumeFrom > 0).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var totalRead = effectiveStart
                            var lastProgressTime = 0L

                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                totalRead += read

                                val now = System.currentTimeMillis()
                                if (now - lastProgressTime > 500) {
                                    lastProgressTime = now
                                    val progress = if (totalSize > 0) {
                                        val pct = totalRead * 100 / totalSize
                                        val mb = totalRead / (1024 * 1024)
                                        val totalMb = totalSize / (1024 * 1024)
                                        "$fileName: $pct% ($mb/$totalMb MB)"
                                    } else {
                                        val mb = totalRead / (1024 * 1024)
                                        "$fileName: $mb MB downloaded"
                                    }
                                    onProgress(progress)
                                }
                            }
                            output.flush()
                            // fd.sync() ensures bytes hit the storage device
                            // before we trust the .tmp size for the next
                            // resume attempt. It's cheap relative to a 1GB
                            // download but, on some Android devices/FS
                            // combinations, can throw SyncFailedException -
                            // wrap it so a fsync hiccup doesn't fail an
                            // otherwise-fine download.
                            try {
                                output.fd.sync()
                            } catch (e: Throwable) {
                                Log.w(TAG, "fsync failed for $fileName (continuing): ${e.message}")
                            }
                        }
                    }
                }

                // Promote .tmp -> final.
                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }

                if (expectedMd5 != null) {
                    onProgress(context.getString(R.string.download_verifying_md5, source, fileName))
                    val actual = computeMd5(targetFile)
                    if (!actual.equals(expectedMd5, ignoreCase = true)) {
                        Log.e(TAG, "$fileName MD5 mismatch: expected $expectedMd5, got $actual")
                        // Bad payload -> drop both the final and any (stale)
                        // .tmp so the next retry restarts cleanly.
                        targetFile.delete()
                        if (tmpFile.exists()) tmpFile.delete()
                        throw RuntimeException(
                            context.getString(R.string.download_md5_failed, fileName, expectedMd5, actual)
                        )
                    }
                    Log.i(TAG, "$fileName MD5 OK ($actual)")
                }

                onProgress(context.getString(R.string.download_file_complete, fileName, (targetFile.length() / (1024 * 1024)).toInt()))
                Log.i(TAG, "$fileName saved to ${targetFile.absolutePath}")
            } finally {
                conn.disconnect()
                // Note: we deliberately do NOT delete tmpFile in catch-all -
                // a transient network error / process kill should leave the
                // partial bytes on disk so the next call can resume.
            }
        }

        // Parse the "*/<total>" suffix out of a Content-Range header.
        // Returns null if header is missing or malformed.
        private fun parseContentRangeTotal(header: String?): Long? {
            if (header.isNullOrEmpty()) return null
            val slash = header.lastIndexOf('/')
            if (slash < 0 || slash == header.length - 1) return null
            return header.substring(slash + 1).trim().toLongOrNull()
        }

        // Streaming MD5 over a file. Buffer size kept small enough to avoid
        // memory pressure on cheaper devices while still being decently fast
        // (~150MB/s on the test phone for the 1GB mmproj).
        private fun computeMd5(file: File): String {
            val md = MessageDigest.getInstance("MD5")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    md.update(buffer, 0, read)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }

    @Volatile
    private var _mmprojLoaded = false

    private val llamaScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    // Only accessed while operation is locked. JNI owns process-global state.
    private var llamaDispatcher: ExecutorCoroutineDispatcher? = null

    private val _state = MutableStateFlow<LlamaState>(LlamaState.Uninitialized)
    val state: StateFlow<LlamaState> = _state.asStateFlow()

    private val operation = Mutex()
    private val requestIds = AtomicLong()
    private val requestMonitor = Any()
    private val _activeRequest = MutableStateFlow<ActiveRequest?>(null)
    val activeRequest = _activeRequest.asStateFlow()
    private val _lastOutcome = MutableStateFlow<RequestOutcome?>(null)
    val lastOutcome = _lastOutcome.asStateFlow()
    private val _sessionVersion = MutableStateFlow(0L)
    val sessionVersion = _sessionVersion.asStateFlow()
    private val _loadedModel = MutableStateFlow<LoadedModelSnapshot?>(null)
    val loadedModel = _loadedModel.asStateFlow()
    private val _effectiveConfig = MutableStateFlow<EffectiveRuntimeConfig?>(null)
    val effectiveConfig = _effectiveConfig.asStateFlow()
    private val _lastInspection = MutableStateFlow<GgufInspectionResult?>(null)
    val lastInspection = _lastInspection.asStateFlow()
    @Volatile
    var loadedCpuVariant: String = "baseline"
        private set
    private var backendReady = false

    private fun engineDispatcherLocked(): ExecutorCoroutineDispatcher {
        return llamaDispatcher ?: Executors.newSingleThreadExecutor { task ->
            Thread(task, "llama-engine")
        }.asCoroutineDispatcher().also { llamaDispatcher = it }
    }

    private suspend fun <T> withEngine(block: suspend () -> T): T =
        operation.withLock { withContext(engineDispatcherLocked()) { block() } }

    private fun invalidateSession() {
        _sessionVersion.value += 1
    }

    private fun updateEffectiveConfigLocked() {
        if (!backendReady) return
        val parsed = EffectiveRuntimeConfig.parse(getEffectiveConfigNative())
        _effectiveConfig.value = parsed
        _loadedModel.value?.let { snap ->
            _loadedModel.value = snap.copy(effectiveConfig = parsed)
        }
    }

    @Volatile
    private var _readyForSystemPrompt = false

    private external fun init(nativeLibDir: String): Int
    private external fun configureLabLoadNative(
        directIo: Boolean,
        kvFlashProfile: Int,
        prewarm: Boolean,
        ompBlocktimeMs: Int,
    )
    private external fun load(
        modelPath: String,
        moeSlotBank: Int,
        moeExpertPredictor: Boolean,
        noExtraBufts: Boolean,
        descriptor: Int,
    ): Int
    // image_max_slice_nums: 1..9 (or -1 for model default).  See JNI for
    // the semantics; the upper layer should pass MIN_IMAGE_SLICE..MAX_IMAGE_SLICE.
    private external fun loadMmproj(mmprojPath: String, imageMaxSliceNums: Int): Int
    // Native counterpart of [setImageMaxSliceNums].  Renamed in JNI as
    // setImageMaxSliceNumsNative to avoid the name collision with the
    // public suspend wrapper above.
    private external fun setImageMaxSliceNumsNative(n: Int)
    // Pushes the MiniCPM-V family version (5 / 46 / 100045 / ...) down to
    // native so prepare()'s n_ctx selection and the assistant-turn prefix
    // logic see the right value.  Required since upstream master mtmd
    // dropped mtmd_get_minicpmv_version().  See LlamaEngine.loadModel.
    private external fun setMinicpmvVersionNative(version: Int)
    // MiniCPM5 / V-4.6 thinking toggle. Default off.
    private external fun setEnableThinkingNative(enable: Boolean)
    // 0 if no mmproj is loaded.  46 / 460 / 461 = MiniCPM-V-4.6 family.
    // Used by [isVideoUnderstandingSupported] to gate the video path.
    private external fun setInferenceProfileNative(
        nCtx: Int,
        temperature: Float,
        topK: Int,
        topP: Float,
        minP: Float,
        repeatPenalty: Float,
        seed: Int,
        nThreads: Int,
        nThreadsBatch: Int,
        cpuAffinityMode: Int,
        nUbatch: Int,
        prefetchDepth: Int,
    )
    private external fun applyLiveInferenceParamsNative(
        temperature: Float,
        topK: Int,
        topP: Float,
        minP: Float,
        repeatPenalty: Float,
        seed: Int,
        nThreads: Int,
        nThreadsBatch: Int,
        cpuAffinityMode: Int,
        prefetchDepth: Int,
    ): Int
    private external fun getEffectiveConfigNative(): String
    private external fun prepare(): Int
    private external fun clearKvNative()
    private external fun systemInfo(): String
    private external fun processSystemPrompt(systemPrompt: String): Int
    private external fun processUserPrompt(userPrompt: String): Int
    private external fun generateNextToken(tokenLimit: Int): String?
    private external fun prefillImage(imageData: ByteArray, imageSize: Int): Int
    private external fun fullReset(): Int
    private external fun nativeSetAbort(requested: Boolean)
    private external fun nativeTurnStats(): IntArray
    private external fun nativePerfMetrics(): DoubleArray
    private external fun nativeDrain()
    private external fun unload()
    private external fun armLabFaultNative(code: Int)
    private external fun labResourceFlagsNative(): Int

    internal suspend fun labResourceFlags(): Int = withEngine {
        check(BuildConfig.RUNTIME_LAB && backendReady)
        labResourceFlagsNative()
    }

    internal suspend fun armLabFault(code: Int) = withEngine {
        check(BuildConfig.RUNTIME_LAB) { "Fault injection is available only in the lab APK." }
        check(code == 1 || code == 2) { "Unknown lab fault." }
        check(state.value is LlamaState.ModelReady || state.value is LlamaState.Initialized ||
              state.value is LlamaState.Error) { "Wait for an idle runtime." }
        armLabFaultNative(code)
    }

    init {
        llamaScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withEngine { initializeBackend() }
        }
    }

    private fun initializeBackend() {
        try {
            check(_state.value is LlamaState.Uninitialized) {
                "Cannot load native library in ${_state.value.javaClass.simpleName}!"
            }
            _state.value = LlamaState.Initializing
            Log.i(TAG, "Loading native library...")
            Log.i(TAG, CpuFeatures.summary())

            val forceBaseline = BuildConfig.RUNTIME_LAB &&
                context.getSharedPreferences(MainActivity.LAB_PREFS, Context.MODE_PRIVATE)
                    .getBoolean(MainActivity.LAB_FORCE_BASELINE_CPU, false)
            val variants = if (forceBaseline) emptyList() else CpuFeatures.ggmlCpuVariants()
            for (variant in variants) {
                try {
                    Log.i(TAG, "Pre-loading optimised ggml-cpu ($variant)")
                    System.loadLibrary("ggml-cpu-$variant")
                    loadedCpuVariant = variant
                    Log.i(TAG, "Optimised ggml-cpu ($variant) loaded successfully")
                    break
                } catch (e: UnsatisfiedLinkError) {
                    Log.w(TAG, "Optimised ggml-cpu-$variant not available", e)
                }
            }
            if (forceBaseline) Log.i(TAG, "Lab A/B override active: forcing baseline ggml-cpu")

            System.loadLibrary("minicpm_v_demo")
            check(init(nativeLibDir) == 0) { "Unable to register the native backend" }
            backendReady = true
            updateEffectiveConfigLocked()
            _state.value = LlamaState.Initialized
            Log.i(TAG, "Native library loaded! System info: \n${systemInfo()}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize the runtime: ${e.javaClass.simpleName}")
            _state.value = LlamaState.Error(RuntimeError(RuntimeErrorCode.BACKEND_UNAVAILABLE))
        } catch (e: LinkageError) {
            Log.e(TAG, "Failed to link the native runtime: ${e.javaClass.simpleName}")
            _state.value = LlamaState.Error(RuntimeError(RuntimeErrorCode.BACKEND_UNAVAILABLE))
        }
    }

    suspend fun applyRuntimeConfigLive(
        config: RuntimeConfig,
        profile: RuntimePerformanceProfile? = null,
    ): Boolean = withEngine {
        require(profile == null || BuildConfig.RUNTIME_LAB)
        val clean = config.sanitized()
        if (profile == null) RuntimeConfig.save(context, clean)
        if (!backendReady) return@withEngine false
        val loaded = _loadedModel.value
        if (profile != null && loaded != null) {
            val effective = EffectiveRuntimeConfig.parse(getEffectiveConfigNative())
            // A successful load can reduce microbatch or align context; compare the committed request.
            if (!effective.loaded || clean.structureFor(loaded.slotBankSupported) != loaded.requestedStructure) {
                return@withEngine false
            }
        }
        val rc = applyLiveInferenceParamsNative(
            temperature = clean.temperature,
            topK = clean.topK,
            topP = clean.topP,
            minP = clean.minP,
            repeatPenalty = clean.repeatPenalty,
            seed = clean.seed,
            nThreads = clean.nThreads,
            nThreadsBatch = clean.nThreadsBatch,
            cpuAffinityMode = clean.cpuAffinityMode.nativeCode,
            prefetchDepth = clean.lookaheadPrefetchDepth,
        )
        if (rc == 0 && profile != null) RuntimeConfig.save(context, clean, profile)
        updateEffectiveConfigLocked()
        rc == 0
    }

    suspend fun refreshEffectiveConfig(): EffectiveRuntimeConfig? = withEngine {
        if (!backendReady) return@withEngine null
        updateEffectiveConfigLocked()
        _effectiveConfig.value
    }

    fun recordInspection(result: GgufInspectionResult) {
        _lastInspection.value = result
    }

    suspend fun loadModel(
        pathToModel: String,
        pathToMmproj: String? = null,
        imageMaxSliceNums: Int? = null,
        nCtx: Int = 0,
        temperature: Float = -1f,
        topK: Int = -1,
        topP: Float = -1f,
        minP: Float = -1f,
        repeatPenalty: Float = -1f,
        seed: Int = Int.MIN_VALUE,
        nThreads: Int = 0,
        nThreadsBatch: Int = 0,
        cpuAffinityMode: CpuAffinityMode? = null,
        nUbatch: Int = 0,
        moeSlotBank: Int = -1,
        moeExpertPredictor: Boolean? = null,
        prefetchDepth: Int = -1,
        noExtraBufts: Boolean? = null,
        laboratoryDescriptor: Int = -1,
        displayNameOverride: String? = null,
        ggufInspection: GgufInspectionResult? = null,
        labOptions: LabLoadOptions? = null,
        profileSelection: RuntimeProfileSelection? = null,
        rememberDescriptorUri: String? = null,
    ) =
        withEngine {
            if (!backendReady) throw RuntimeError(RuntimeErrorCode.BACKEND_UNAVAILABLE)
            val cfg = profileSelection?.config?.sanitized() ?: RuntimeConfig.load(context)
            val isDescriptor = laboratoryDescriptor >= 0
            require((labOptions == null && profileSelection == null && rememberDescriptorUri == null) || BuildConfig.RUNTIME_LAB)
            require(rememberDescriptorUri == null || isDescriptor)
            require(!isDescriptor || (moeSlotBank <= 0 && moeExpertPredictor != true && labOptions?.directIo != true)) {
                "Slot streaming and direct I/O require an app-private model path."
            }

            // Pre-JNI GGUF header verification: reject incompatible files BEFORE touching
            // or unloading any currently loaded model.
            val resolvedInspection = ggufInspection ?: if (!isDescriptor && pathToModel.isNotBlank()) {
                GgufHeaderInspector.inspect(File(pathToModel))
            } else {
                null
            }
            if (resolvedInspection != null) {
                _lastInspection.value = resolvedInspection
                if (!resolvedInspection.isCompatible) {
                    Log.w("GgufInspector", "Rejected incompatible GGUF before JNI: ${resolvedInspection.rejectionDialogMessage()}")
                    throw IncompatibleGgufException(resolvedInspection)
                }
            }

            val totalRamBytes = deviceTotalRamBytes(context)
            val effectiveNoExtraBufts = resolvedInspection?.hasLesLayout == true ||
                (noExtraBufts ?: resolvedInspection?.recommendedNoExtraBuftsForMemory(totalRamBytes) ?: false)
            val extraBuftsReason = if (resolvedInspection?.hasLesLayout == true) {
                "mandatory for the LCO tensor layout"
            } else if (noExtraBufts != null) {
                "explicit override (noExtraBufts=$noExtraBufts)"
            } else {
                resolvedInspection?.extraBuftsDecisionReason(totalRamBytes) ?: "default (no header inspection)"
            }
            val effectiveNCtx = if (nCtx > 0) nCtx else cfg.nCtx
            val effectiveTemp = if (temperature >= 0f) temperature else cfg.temperature
            val effectiveTopK = if (topK >= 0) topK else cfg.topK
            val effectiveTopP = if (topP > 0f) topP else cfg.topP
            val effectiveMinP = if (minP >= 0f) minP else cfg.minP
            val effectiveRepeat = if (repeatPenalty >= 1f) repeatPenalty else cfg.repeatPenalty
            val effectiveSeed = if (seed != Int.MIN_VALUE) seed else cfg.seed
            val effectiveThreads = if (nThreads > 0) nThreads else cfg.nThreads
            val effectiveThreadsBatch = if (nThreadsBatch > 0) nThreadsBatch else cfg.nThreadsBatch
            val effectiveAffinity = cpuAffinityMode ?: cfg.cpuAffinityMode
            val effectiveUbatch = if (nUbatch > 0) nUbatch else cfg.nUbatch
            val isLesFile = resolvedInspection?.hasLesLayout ?: effectiveNoExtraBufts
            val effectiveSlotBank = when {
                isDescriptor || !isLesFile -> 0
                moeSlotBank >= 0 -> moeSlotBank
                else -> cfg.effectiveSlotBankFor(false)
            }
            val effectivePredictor = when {
                effectiveSlotBank <= 0 -> false
                moeExpertPredictor != null -> moeExpertPredictor
                else -> cfg.effectivePredictorFor(false)
            }
            val effectivePrefetch = if (prefetchDepth >= 0) prefetchDepth else cfg.lookaheadPrefetchDepth

            _state.value = LlamaState.LoadingModel
            _loadedModel.value = null
            _effectiveConfig.value = null
            _readyForSystemPrompt = false
            _mmprojLoaded = false
            invalidateSession()
            try {
                // Release the previous model before loading another multi-GB artifact.
                unload()
                if (!isDescriptor) {
                    require(File(pathToModel).let { it.isFile && it.canRead() })
                }
                if (BuildConfig.RUNTIME_LAB) {
                    val options = labOptions ?: LabLoadOptions()
                    configureLabLoadNative(
                        options.directIo, options.kvFlashProfile, options.prewarm, options.ompBlocktimeMs
                    )
                }
                Log.i(
                    TAG,
                    "Loading selected model (descriptor=$isDescriptor, slotBank=$effectiveSlotBank, " +
                        "predictor=$effectivePredictor, noExtraBufts=$effectiveNoExtraBufts [$extraBuftsReason], " +
                        "threads=$effectiveThreads/$effectiveThreadsBatch, affinity=${effectiveAffinity.name}, cpu=$loadedCpuVariant)"
                )
                load(pathToModel, effectiveSlotBank, effectivePredictor, effectiveNoExtraBufts, laboratoryDescriptor).let {
                    if (it != 0) throw RuntimeException("Failed to load model (code: $it)")
                }

                val visionVersion = if (pathToMmproj != null) {
                    require(File(pathToMmproj).let { it.isFile && it.canRead() })
                    val sliceCap = imageMaxSliceNums ?: getImageMaxSliceNums(context)
                    check(loadMmproj(pathToMmproj, sliceCap) == 0) { "Projector load failed" }
                    inferMinicpmvVersion(getSelectedModel(context))
                } else {
                    0
                }
                setMinicpmvVersionNative(visionVersion)
                setInferenceProfileNative(
                    nCtx = effectiveNCtx,
                    temperature = effectiveTemp,
                    topK = effectiveTopK,
                    topP = effectiveTopP,
                    minP = effectiveMinP,
                    repeatPenalty = effectiveRepeat,
                    seed = effectiveSeed,
                    nThreads = effectiveThreads,
                    nThreadsBatch = effectiveThreadsBatch,
                    cpuAffinityMode = effectiveAffinity.nativeCode,
                    nUbatch = effectiveUbatch,
                    prefetchDepth = effectivePrefetch,
                )
                prepare().let {
                    if (it != 0) throw RuntimeException("Failed to prepare resources (code: $it)")
                }
                setEnableThinkingNative(getEnableThinking(context))
                _readyForSystemPrompt = true
                _mmprojLoaded = pathToMmproj != null
                _visionVersion = visionVersion
                val effective = EffectiveRuntimeConfig.parse(getEffectiveConfigNative())
                _effectiveConfig.value = effective
                val label = displayNameOverride?.takeIf { it.isNotBlank() }
                    ?: if (isDescriptor) (getLocalGgufName(context) ?: "Local GGUF")
                    else getSelectedModel(context).displayName
                if (profileSelection != null) RuntimeConfig.save(context, cfg, profileSelection.profile)
                if (rememberDescriptorUri != null) setLocalGguf(context, rememberDescriptorUri, label)
                _loadedModel.value = LoadedModelSnapshot(
                    requestedStructure = RuntimeModelStructure(
                        effectiveNCtx, effectiveUbatch, effectiveSlotBank, effectivePredictor,
                    ),
                    slotBankSupported = !isDescriptor && isLesFile,
                    descriptorBacked = isDescriptor,
                    visionAvailable = _mmprojLoaded,
                    displayName = label,
                    effectiveConfig = effective,
                    ggufInspection = resolvedInspection,
                )
                _state.value = LlamaState.ModelReady
            } catch (e: Exception) {
                unload()
                _readyForSystemPrompt = false
                _mmprojLoaded = false
                _visionVersion = 0
                updateEffectiveConfigLocked()
                Log.e(TAG, "Model transaction failed: ${e.javaClass.simpleName}")
                val error = RuntimeError(RuntimeErrorCode.MODEL_LOAD_FAILED)
                _state.value = LlamaState.Error(error)
                if (e is CancellationException) throw e
                throw error
            }
        }

    @Volatile
    private var _visionVersion = 0
    val isVisionSupported: Boolean get() = _mmprojLoaded

    // Live update of the per-image slice cap.  Persists the new value to
    // SharedPreferences so the next mmproj reload picks it up too, and
    // (if mmproj is currently loaded) immediately patches the in-memory
    // clip context so the *next* image picked uses the new cap without
    // needing a model reload.  Cheap (no allocation, no warmup) - safe to
    // wire to a continuous slider.
    suspend fun setImageMaxSliceNums(n: Int) = withEngine {
        val clamped = n.coerceIn(MIN_IMAGE_SLICE, MAX_IMAGE_SLICE)
        setImageMaxSliceNumsPref(context, clamped)
        if (_mmprojLoaded) {
            Log.i(TAG, "Live-updating image_max_slice_nums = $clamped")
            setImageMaxSliceNumsNative(clamped)
        } else {
            Log.i(TAG, "image_max_slice_nums = $clamped persisted; will apply on next mmproj load")
        }
    }

    fun setEnableThinking(enable: Boolean) {
        setEnableThinkingPref(context, enable)
        llamaScope.launch {
            withEngine {
                if (backendReady) setEnableThinkingNative(getEnableThinking(context))
            }
        }
    }

    suspend fun setSystemPrompt(prompt: String) =
        withEngine {
            require(prompt.isNotBlank()) { "Cannot process empty system prompt!" }
            check(_readyForSystemPrompt) { "System prompt must be set RIGHT AFTER model loaded!" }
            check(_state.value is LlamaState.ModelReady) {
                "Cannot process system prompt in ${_state.value.javaClass.simpleName}!"
            }

            Log.i(TAG, "Sending system prompt...")
            _readyForSystemPrompt = false
            _state.value = LlamaState.ProcessingSystemPrompt
            processSystemPrompt(prompt).let { result ->
                if (result != 0) {
                    val error = RuntimeError(RuntimeErrorCode.PREFILL_FAILED)
                    invalidateSession()
                    _state.value = LlamaState.Error(error)
                    throw error
                }
            }
            Log.i(TAG, "System prompt processed! Awaiting user prompt...")
            _state.value = LlamaState.ModelReady
        }

    suspend fun prefillImage(imageData: ByteArray) =
        withEngine {
            check(_mmprojLoaded) { "Vision model not loaded!" }
            check(_state.value is LlamaState.ModelReady) {
                "Cannot prefill image in ${_state.value.javaClass.simpleName}!"
            }

            Log.i(TAG, "Prefilling image...")
            _state.value = LlamaState.PrefillingImage
            val result = prefillImage(imageData, imageData.size)
            if (result != 0) {
                val error = RuntimeError(RuntimeErrorCode.PREFILL_FAILED)
                invalidateSession()
                _state.value = LlamaState.Error(error)
                throw error
            }
            Log.i(TAG, "Image prefilled!")
            _state.value = LlamaState.ModelReady
        }

    /**
     * True iff the currently loaded mmproj advertises a MiniCPM-V-4.6
     * family clip (46 / 460 / 461).  Earlier models share the same image
     * code path but the iOS demo also restricts video understanding to
     * V-4.6 because the perceiver token count + extended `n_ctx=8192`
     * combine to make multi-frame prefill cheap enough to be usable.
     * The Android backend mirrors that gate by reading
     * mtmd_get_minicpmv_version() back through getMinicpmvVersionNative.
     */
    val isVideoUnderstandingSupported: Boolean
        get() = _mmprojLoaded && (_visionVersion == 46 || _visionVersion == 460 || _visionVersion == 461)

    /**
     * Prefills a sequence of video frames into the model.  Iterates over
     * [frames] and feeds each one through the same native path as
     * [prefillImage] (which is exactly what iOS does via repeated
     * `mtmd_ios_prefill_frame`: the C++ implementation of `prefill_frame`
     * and `prefill_image` in `mtmd-ios.cpp` are byte-for-byte identical
     * apart from the error-log prefix).
     *
     * Side effects to match iOS [MBHomeViewController+CaptureVideo]:
     *  - Slice cap is temporarily forced to 1 for the duration of the
     *    video so the per-frame ViT cost stays manageable; the user's
     *    chat-page slider value is restored on exit (also on failure).
     *    The persisted SharedPreference is NOT touched - the slider
     *    keeps showing the user's chosen value.
     *  - State is parked in [LlamaState.PrefillingImage] across all
     *    frames so the UI shows a single "prefilling" badge rather
     *    than flickering between frames.
     *
     * @param onProgress invoked on this engine's serial dispatcher
     * after each successfully-prefilled frame.  Caller should
     * `withContext(Dispatchers.Main)` before touching UI.
     */
    suspend fun prefillVideoFrames(
        frames: List<ByteArray>,
        onProgress: suspend (current: Int, total: Int) -> Unit = { _, _ -> }
    ) = withEngine {
        check(_mmprojLoaded) { "Vision model not loaded!" }
        check(isVideoUnderstandingSupported) {
            "Video understanding only supported on MiniCPM-V-4.6 (current version=" +
                "$_visionVersion)"
        }
        check(_state.value is LlamaState.ModelReady) {
            "Cannot prefill video in ${_state.value.javaClass.simpleName}!"
        }
        require(frames.isNotEmpty()) { "No frames to prefill" }

        val savedSliceCap = getImageMaxSliceNums(context)
        val needSliceOverride = savedSliceCap > 1

        Log.i(TAG, "Prefilling ${frames.size} video frames (savedSlice=$savedSliceCap, override=$needSliceOverride)")
        _state.value = LlamaState.PrefillingImage
        try {
            if (needSliceOverride) {
                Log.i(TAG, "Temporarily forcing image_max_slice_nums=1 for video frames")
                setImageMaxSliceNumsNative(1)
            }
            for ((idx, frame) in frames.withIndex()) {
                val rc = prefillImage(frame, frame.size)
                if (rc != 0) {
                    throw RuntimeException(
                        "Failed to prefill video frame ${idx + 1}/${frames.size} (code: $rc)"
                    )
                }
                onProgress(idx + 1, frames.size)
            }
            Log.i(TAG, "Video frames prefilled successfully")
            _state.value = LlamaState.ModelReady
        } catch (e: Exception) {
            val error = RuntimeError(RuntimeErrorCode.PREFILL_FAILED)
            invalidateSession()
            _state.value = LlamaState.Error(error)
            if (e is CancellationException) throw e
            throw error
        } finally {
            if (needSliceOverride) {
                Log.i(TAG, "Restoring image_max_slice_nums=$savedSliceCap after video")
                setImageMaxSliceNumsNative(savedSliceCap)
            }
        }
    }

    /** Drop KV and chat history without allocating a second context. */
    suspend fun clearKv() = withEngine {
        if (_state.value !is LlamaState.ModelReady) throw RuntimeError(RuntimeErrorCode.MODEL_NOT_READY)
        clearKvNative()
        _readyForSystemPrompt = true
        invalidateSession()
        updateEffectiveConfigLocked()
    }

    suspend fun clearContext() = withEngine {
        if (_state.value !is LlamaState.ModelReady) throw RuntimeError(RuntimeErrorCode.MODEL_NOT_READY)
        val result = fullReset()
        invalidateSession()
        if (result != 0) {
            val error = RuntimeError(RuntimeErrorCode.CONTEXT_RESET_FAILED)
            _state.value = LlamaState.Error(error)
            updateEffectiveConfigLocked()
            throw error
        }
        _readyForSystemPrompt = true
        updateEffectiveConfigLocked()
    }

    fun generate(message: String, predictLength: Int = DEFAULT_PREDICT_LENGTH): Flow<GenerationEvent> = channelFlow {
        val requestId = requestIds.incrementAndGet()
        val observedState = _state.value
        val rejection = when {
            message.isBlank() || predictLength <= 0 -> RuntimeErrorCode.INVALID_REQUEST
            observedState is LlamaState.Error -> RuntimeErrorCode.MODEL_NOT_READY
            !operation.tryLock() -> RuntimeErrorCode.RUNTIME_BUSY
            else -> null
        }
        if (rejection != null) {
            send(GenerationEvent.Terminal(RequestOutcome(requestId, FinishReason.Rejected, rejection)))
            return@channelFlow
        }

        val outcome = try {
            withContext(engineDispatcherLocked()) {
                if (_state.value !is LlamaState.ModelReady) {
                    RequestOutcome(requestId, FinishReason.Rejected, RuntimeErrorCode.MODEL_NOT_READY)
                } else {
                    beginRequest(requestId)
                    val result = try {
                        executeTurn(requestId, message, predictLength) { send(GenerationEvent.Text(it)) }
                    } catch (e: CancellationException) {
                        settleRequest(RequestOutcome(requestId, FinishReason.Cancelled))
                        throw e
                    } catch (e: Exception) {
                        val code = if (_activeRequest.value?.phase == RequestPhase.Prefill) {
                            RuntimeErrorCode.PREFILL_FAILED
                        } else {
                            RuntimeErrorCode.DECODE_FAILED
                        }
                        RequestOutcome(requestId, FinishReason.Failed, code)
                    }
                    settleRequest(result)
                }
            }
        } finally {
            operation.unlock()
        }
        send(GenerationEvent.Terminal(outcome))
    }

    private fun beginRequest(id: Long) {
        synchronized(requestMonitor) {
            nativeSetAbort(false)
            _activeRequest.value = ActiveRequest(id, RequestPhase.Prefill)
        }
        _readyForSystemPrompt = false
        _state.value = LlamaState.ProcessingUserPrompt
    }

    private suspend fun executeTurn(
        id: Long,
        message: String,
        predictLength: Int,
        onText: suspend (String) -> Unit,
    ): RequestOutcome {
        val tStartNs = System.nanoTime()
        val prefill = processUserPrompt(message)
        val tPrefillEndNs = System.nanoTime()
        currentCoroutineContext().ensureActive()
        if (prefill != 0) {
            val code = if (prefill == 3) RuntimeErrorCode.CONTEXT_LENGTH_EXCEEDED
            else RuntimeErrorCode.PREFILL_FAILED
            val totalMs = (tPrefillEndNs - tStartNs) / 1_000_000L
            return RequestOutcome(id, FinishReason.Failed, code, totalMs = totalMs)
        }

        synchronized(requestMonitor) {
            _activeRequest.value = checkNotNull(_activeRequest.value).copy(phase = RequestPhase.Decode)
        }
        _state.value = LlamaState.Generating
        var tFirstTokenNs: Long? = null
        while (_activeRequest.value?.cancelling != true) {
            currentCoroutineContext().ensureActive()
            val text = generateNextToken(predictLength) ?: break
            if (text.isNotEmpty()) {
                if (tFirstTokenNs == null) tFirstTokenNs = System.nanoTime()
                onText(text)
            }
        }
        val tEndNs = System.nanoTime()
        val stats = nativeTurnStats()
        val perf = nativePerfMetrics()
        val status = stats[0]
        val promptTokens = stats[1]
        val completionTokens = stats[2]
        val totalMs = (tEndNs - tStartNs) / 1_000_000L
        val ttftMs = tFirstTokenNs?.let { (it - tStartNs) / 1_000_000L }
        val wallPrefillMs = (tPrefillEndNs - tStartNs) / 1_000_000.0
        val prefillMs = if (perf.size >= 2 && perf[0] > 0.0 && perf[1] > 0.0) perf[0] else wallPrefillMs
        val effectivePromptTok = if (perf.size >= 2 && perf[1] > 0.0) perf[1] else promptTokens.toDouble()
        val prefillTokPerSec = if (effectivePromptTok > 0.0 && prefillMs > 0.0) {
            effectivePromptTok / (prefillMs / 1000.0)
        } else null
        val decodeTokPerSec = if (tFirstTokenNs != null && completionTokens >= 2) {
            val decodeSec = (tEndNs - tFirstTokenNs) / 1_000_000_000.0
            if (decodeSec > 0.0) (completionTokens - 1) / decodeSec else null
        } else null

        return when (status) {
            1 -> RequestOutcome(
                id, FinishReason.Completed,
                ttftMs = ttftMs, totalMs = totalMs,
                prefillMs = prefillMs, prefillTokPerSec = prefillTokPerSec,
                decodeTokPerSec = decodeTokPerSec,
            )
            2 -> RequestOutcome(
                id, FinishReason.Length,
                ttftMs = ttftMs, totalMs = totalMs,
                prefillMs = prefillMs, prefillTokPerSec = prefillTokPerSec,
                decodeTokPerSec = decodeTokPerSec,
            )
            else -> RequestOutcome(
                id, FinishReason.Failed, RuntimeErrorCode.DECODE_FAILED,
                ttftMs = ttftMs, totalMs = totalMs,
                prefillMs = prefillMs, prefillTokPerSec = prefillTokPerSec,
                decodeTokPerSec = decodeTokPerSec,
            )
        }
    }

    private fun settleRequest(provisional: RequestOutcome): RequestOutcome {
        nativeDrain()
        val stats = nativeTurnStats()
        val cancelled = synchronized(requestMonitor) {
            val requested = _activeRequest.value?.cancelling == true
            nativeSetAbort(false)
            _activeRequest.value = null
            requested
        }

        val reason = if (cancelled && provisional.reason != FinishReason.Completed) FinishReason.Cancelled
        else provisional.reason
        val outcome = provisional.copy(
            reason = reason,
            error = if (reason == FinishReason.Cancelled) null else provisional.error,
            promptTokens = stats[1].takeIf { it >= 0 },
            completionTokens = stats[2],
            finalPosition = when (reason) {
                FinishReason.Completed -> stats[3]
                FinishReason.Length, FinishReason.Cancelled -> 0
                else -> null
            },
            session = if (reason == FinishReason.Completed) SessionDisposition.Committed
            else SessionDisposition.Invalidated,
        )

        if (outcome.session == SessionDisposition.Invalidated) invalidateSession()
        if (reason == FinishReason.Length || reason == FinishReason.Cancelled) {
            clearKvNative()
            _readyForSystemPrompt = true
        }
        _lastOutcome.value = outcome
        updateEffectiveConfigLocked()
        _state.value = outcome.error?.let { LlamaState.Error(RuntimeError(it)) } ?: LlamaState.ModelReady
        return outcome
    }

    // OCR uses the token-only adapter and handles typed failures in its caller.
    fun sendUserPrompt(message: String, predictLength: Int = DEFAULT_PREDICT_LENGTH): Flow<String> = flow {
        generate(message, predictLength).collect { event ->
            when (event) {
                is GenerationEvent.Text -> emit(event.fragment)
                is GenerationEvent.Terminal -> event.outcome.error?.let { throw RuntimeError(it) }
            }
        }
    }

    fun cancelGeneration(requestId: Long? = null) {
        synchronized(requestMonitor) {
            val active = _activeRequest.value ?: return
            if ((requestId != null && active.id != requestId) || active.cancelling) return
            nativeSetAbort(true)
            _activeRequest.value = active.copy(cancelling = true)
        }
    }

    suspend fun unloadModel() = withEngine { unloadModelLocked() }

    private fun unloadModelLocked() {
        if (!backendReady) return
        if (_state.value is LlamaState.Initialized) {
            unload()
            return
        }
        _state.value = LlamaState.UnloadingModel
        _loadedModel.value = null
        unload()
        _readyForSystemPrompt = false
        _mmprojLoaded = false
        _visionVersion = 0
        invalidateSession()
        updateEffectiveConfigLocked()
        _state.value = LlamaState.Initialized
    }

    fun destroy() {
        cancelGeneration()
        llamaScope.launch(start = CoroutineStart.UNDISPATCHED) {
            operation.withLock {
                val dispatcher = llamaDispatcher ?: return@withLock
                try {
                    withContext(dispatcher) { unloadModelLocked() }
                } finally {
                    llamaDispatcher = null
                    dispatcher.close()
                }
            }
        }
    }
}
