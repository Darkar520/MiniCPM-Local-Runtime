package com.example.minicpm_v_demo

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class RuntimeSettingsActivity : AppCompatActivity() {

    private lateinit var engine: LlamaEngine

    private lateinit var tvEffectiveSummary: TextView
    private lateinit var btnPerformanceProfile: MaterialButton
    private var editingProfile = RuntimePerformanceProfile.NORMAL
    private var populatingSettings = false
    private val editedSettings = mutableSetOf<Int>()
    private lateinit var toggleNCtx: MaterialButtonToggleGroup
    private lateinit var tvMaxTokensValue: TextView
    private lateinit var sliderMaxTokens: Slider
    private lateinit var tvThreadsValue: TextView
    private lateinit var sliderThreads: Slider
    private lateinit var tvThreadsBatchValue: TextView
    private lateinit var sliderThreadsBatch: Slider
    private lateinit var switchCpuAffinityBig: MaterialSwitch
    private lateinit var tvTempValue: TextView
    private lateinit var sliderTemp: Slider
    private lateinit var tvTopPValue: TextView
    private lateinit var sliderTopP: Slider
    private lateinit var tvTopKValue: TextView
    private lateinit var sliderTopK: Slider
    private lateinit var tvMinPValue: TextView
    private lateinit var sliderMinP: Slider
    private lateinit var tvRepeatValue: TextView
    private lateinit var sliderRepeat: Slider

    private lateinit var toggleLesMode: MaterialButtonToggleGroup
    private lateinit var tvSlotBankValue: TextView
    private lateinit var sliderSlotBank: Slider
    private lateinit var switchPredictor: MaterialSwitch
    private lateinit var tvPrefetchValue: TextView
    private lateinit var sliderPrefetch: Slider

    private lateinit var btnApplyLive: MaterialButton
    private lateinit var btnSaveReload: MaterialButton
    private lateinit var btnUnloadRam: MaterialButton

    private lateinit var cardRuntimeLab: View
    private lateinit var tvLabDiagnostics: TextView
    private lateinit var btnLabOpenGguf: MaterialButton
    private lateinit var btnLabFailPrefill: MaterialButton
    private lateinit var btnLabFailPrepare: MaterialButton
    private lateinit var btnLabUnloadReload: MaterialButton

    private val pickLocalGguf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val displayName = resolveDisplayName(uri)
        reloadWithDescriptor(uri, displayName, unloadTwice = false, rememberLocalSelection = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_runtime_settings)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }

        engine = LlamaEngine.getInstance(applicationContext)
        bindViews()
        editingProfile = RuntimePerformanceProfile.entries.firstOrNull {
            it.name == savedInstanceState?.getString("editing_performance_profile")
        } ?: RuntimeConfig.selectedProfile(this)
        savedInstanceState?.getIntArray("edited_runtime_settings")?.let { editedSettings.addAll(it.toList()) }
        populateFromSavedConfig()
        setupListeners()
        observeRuntime()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("editing_performance_profile", editingProfile.name)
        outState.putIntArray("edited_runtime_settings", editedSettings.toIntArray())
        super.onSaveInstanceState(outState)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        populatingSettings = true
        try {
            super.onRestoreInstanceState(savedInstanceState)
        } finally {
            populatingSettings = false
        }
    }

    private fun bindViews() {
        btnPerformanceProfile = findViewById(R.id.btn_performance_profile)
        btnPerformanceProfile.visibility = if (BuildConfig.RUNTIME_LAB) View.VISIBLE else View.GONE
        tvEffectiveSummary = findViewById(R.id.tv_effective_summary)
        toggleNCtx = findViewById(R.id.toggle_n_ctx)
        tvMaxTokensValue = findViewById(R.id.tv_max_tokens_value)
        sliderMaxTokens = findViewById(R.id.slider_max_tokens)
        tvThreadsValue = findViewById(R.id.tv_threads_value)
        sliderThreads = findViewById(R.id.slider_threads)
        tvThreadsBatchValue = findViewById(R.id.tv_threads_batch_value)
        sliderThreadsBatch = findViewById(R.id.slider_threads_batch)
        switchCpuAffinityBig = findViewById(R.id.switch_cpu_affinity_big)
        tvTempValue = findViewById(R.id.tv_temp_value)
        sliderTemp = findViewById(R.id.slider_temp)
        tvTopPValue = findViewById(R.id.tv_top_p_value)
        sliderTopP = findViewById(R.id.slider_top_p)
        tvTopKValue = findViewById(R.id.tv_top_k_value)
        sliderTopK = findViewById(R.id.slider_top_k)
        tvMinPValue = findViewById(R.id.tv_min_p_value)
        sliderMinP = findViewById(R.id.slider_min_p)
        tvRepeatValue = findViewById(R.id.tv_repeat_value)
        sliderRepeat = findViewById(R.id.slider_repeat)

        toggleLesMode = findViewById(R.id.toggle_les_mode)
        tvSlotBankValue = findViewById(R.id.tv_slot_bank_value)
        sliderSlotBank = findViewById(R.id.slider_slot_bank)
        switchPredictor = findViewById(R.id.switch_expert_predictor)
        tvPrefetchValue = findViewById(R.id.tv_prefetch_value)
        sliderPrefetch = findViewById(R.id.slider_prefetch)

        btnApplyLive = findViewById(R.id.btn_apply_live)
        btnSaveReload = findViewById(R.id.btn_save_reload)
        btnUnloadRam = findViewById(R.id.btn_unload_ram)

        cardRuntimeLab = findViewById(R.id.card_runtime_lab)
        tvLabDiagnostics = findViewById(R.id.tv_lab_diagnostics)
        btnLabOpenGguf = findViewById(R.id.btn_lab_open_gguf)
        btnLabFailPrefill = findViewById(R.id.btn_lab_fail_prefill)
        btnLabFailPrepare = findViewById(R.id.btn_lab_fail_prepare)
        btnLabUnloadReload = findViewById(R.id.btn_lab_unload_reload)

        cardRuntimeLab.visibility = if (BuildConfig.RUNTIME_LAB) View.VISIBLE else View.GONE
    }

    private fun populateFromSavedConfig() {
        val cfg = RuntimeConfig.loadProfile(this, editingProfile)
        populatingSettings = true
        try {
            val ctxBtnId = when {
                cfg.nCtx <= 2048 -> R.id.btn_ctx_2048
                cfg.nCtx >= 8192 -> R.id.btn_ctx_8192
                else -> R.id.btn_ctx_4096
            }
            toggleNCtx.check(ctxBtnId)

            sliderMaxTokens.value = ((cfg.maxTokens / 64) * 64).coerceIn(64, 2048).toFloat()
            sliderThreads.value = cfg.nThreads.coerceIn(1, 8).toFloat()
            sliderThreadsBatch.value = cfg.nThreadsBatch.coerceIn(1, 8).toFloat()
            switchCpuAffinityBig.isChecked = cfg.cpuAffinityMode == CpuAffinityMode.BIG_PRIME
            sliderTemp.value = ((cfg.temperature * 20f).roundToInt() / 20f).coerceIn(0f, 2f)
            sliderTopP.value = ((cfg.topP * 20f).roundToInt() / 20f).coerceIn(0.10f, 1.0f)
            sliderTopK.value = ((cfg.topK / 5) * 5).coerceIn(0, 100).toFloat()
            sliderMinP.value = ((cfg.minP * 100f).roundToInt() / 100f).coerceIn(0f, 0.50f)
            sliderRepeat.value = ((cfg.repeatPenalty * 20f).roundToInt() / 20f).coerceIn(1.0f, 1.5f)

            toggleLesMode.check(
                if (cfg.lesMode == LesMode.MEMORY_SAVER) R.id.btn_les_memory_saver else R.id.btn_les_fastest
            )
            sliderSlotBank.value = ((cfg.moeSlotBank / 64) * 64).coerceIn(64, 512).toFloat()
            switchPredictor.isChecked = cfg.moeExpertPredictor
            sliderPrefetch.value = cfg.lookaheadPrefetchDepth.coerceIn(0, 16).toFloat()
        } finally {
            populatingSettings = false
        }

        refreshSliderLabels()
        refreshLesControlsEnabled()
        refreshProfileLabel()
    }

    private fun profileName(profile: RuntimePerformanceProfile): String = getString(
        when (profile) {
            RuntimePerformanceProfile.MAXIMUM -> R.string.runtime_profile_maximum
            RuntimePerformanceProfile.NORMAL -> R.string.runtime_profile_normal
            RuntimePerformanceProfile.SAVER -> R.string.runtime_profile_saver
        }
    )

    private fun refreshProfileLabel() {
        val saved = RuntimeConfig.selectedProfile(this)
        btnPerformanceProfile.text = if (editingProfile == saved) {
            getString(R.string.runtime_profile_selected, profileName(saved))
        } else {
            getString(R.string.runtime_profile_editing, profileName(editingProfile), profileName(saved))
        }
    }

    private fun selectPerformanceProfile() {
        val profiles = RuntimePerformanceProfile.entries
        AlertDialog.Builder(this)
            .setTitle(R.string.runtime_profile_title)
            .setSingleChoiceItems(profiles.map(::profileName).toTypedArray(), profiles.indexOf(editingProfile)) { dialog, position ->
                val profile = profiles[position]
                if (editingProfile != profile) {
                    editingProfile = profile
                    editedSettings.clear()
                    populateFromSavedConfig()
                }
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun readConfigFromUi(): RuntimeConfig {
        val nCtx = when (toggleNCtx.checkedButtonId) {
            R.id.btn_ctx_2048 -> 2048
            R.id.btn_ctx_8192 -> 8192
            else -> 4096
        }
        val lesMode = if (toggleLesMode.checkedButtonId == R.id.btn_les_memory_saver) {
            LesMode.MEMORY_SAVER
        } else {
            LesMode.FASTEST
        }
        val saved = RuntimeConfig.loadProfile(this, editingProfile)
        fun <T> edited(view: View, value: T, original: T): T =
            if (view.id in editedSettings) value else original
        return saved.copy(
            nCtx = edited(toggleNCtx, nCtx, saved.nCtx),
            maxTokens = edited(sliderMaxTokens, sliderMaxTokens.value.roundToInt(), saved.maxTokens),
            nThreads = edited(sliderThreads, sliderThreads.value.roundToInt(), saved.nThreads),
            nThreadsBatch = edited(sliderThreadsBatch, sliderThreadsBatch.value.roundToInt(), saved.nThreadsBatch),
            cpuAffinityMode = edited(switchCpuAffinityBig,
                if (switchCpuAffinityBig.isChecked) CpuAffinityMode.BIG_PRIME else CpuAffinityMode.DEFAULT,
                saved.cpuAffinityMode),
            temperature = edited(sliderTemp, sliderTemp.value, saved.temperature),
            topK = edited(sliderTopK, sliderTopK.value.roundToInt(), saved.topK),
            topP = edited(sliderTopP, sliderTopP.value, saved.topP),
            minP = edited(sliderMinP, sliderMinP.value, saved.minP),
            repeatPenalty = edited(sliderRepeat, sliderRepeat.value, saved.repeatPenalty),
            lesMode = edited(toggleLesMode, lesMode, saved.lesMode),
            moeSlotBank = edited(sliderSlotBank, sliderSlotBank.value.roundToInt(), saved.moeSlotBank),
            moeExpertPredictor = edited(switchPredictor, switchPredictor.isChecked, saved.moeExpertPredictor),
            lookaheadPrefetchDepth = edited(sliderPrefetch, sliderPrefetch.value.roundToInt(), saved.lookaheadPrefetchDepth),
        ).sanitized()
    }

    private fun refreshSliderLabels() {
        tvMaxTokensValue.text = "Max output tokens: ${sliderMaxTokens.value.roundToInt()} [Live]"
        tvThreadsValue.text = "Decode threads (n_threads): ${sliderThreads.value.roundToInt()} [Live]"
        tvThreadsBatchValue.text = "Prefill threads (n_threads_batch): ${sliderThreadsBatch.value.roundToInt()} [Live]"
        tvTempValue.text = "Temperature: ${"%.2f".format(sliderTemp.value)} [Live]"
        tvTopPValue.text = "Top-P: ${"%.2f".format(sliderTopP.value)} [Live]"
        val topK = sliderTopK.value.roundToInt()
        tvTopKValue.text = "Top-K: ${if (topK == 0) "0 (off)" else topK.toString()} [Live]"
        tvMinPValue.text = "Min-P: ${"%.2f".format(sliderMinP.value)} [Live]"
        tvRepeatValue.text = "Repeat penalty: ${"%.2f".format(sliderRepeat.value)} [Live]"
        tvSlotBankValue.text = "LES slot bank: ${sliderSlotBank.value.roundToInt()} slots [Reload]"
        val depth = sliderPrefetch.value.roundToInt()
        tvPrefetchValue.text = "Lookahead prefetch depth: ${if (depth == 0) "0 (off)" else depth.toString()} [Live]"
    }

    private fun refreshLesControlsEnabled() {
        val memSaver = toggleLesMode.checkedButtonId == R.id.btn_les_memory_saver
        sliderSlotBank.isEnabled = memSaver
        switchPredictor.isEnabled = memSaver
    }

    private fun setupListeners() {
        val labelUpdater = Slider.OnChangeListener { slider, _, fromUser ->
            if (fromUser) editedSettings.add(slider.id)
            refreshSliderLabels()
        }
        listOf(
            sliderMaxTokens, sliderThreads, sliderThreadsBatch, sliderTemp, sliderTopP,
            sliderTopK, sliderMinP, sliderRepeat, sliderSlotBank, sliderPrefetch,
        ).forEach { it.addOnChangeListener(labelUpdater) }

        toggleNCtx.addOnButtonCheckedListener { group, _, checked ->
            if (checked && !populatingSettings) editedSettings.add(group.id)
        }
        toggleLesMode.addOnButtonCheckedListener { group, _, checked ->
            if (checked && !populatingSettings) editedSettings.add(group.id)
            refreshLesControlsEnabled()
        }
        val editedSwitch = android.widget.CompoundButton.OnCheckedChangeListener { button, _ ->
            if (!populatingSettings) editedSettings.add(button.id)
        }
        switchCpuAffinityBig.setOnCheckedChangeListener(editedSwitch)
        switchPredictor.setOnCheckedChangeListener(editedSwitch)
        btnPerformanceProfile.setOnClickListener { selectPerformanceProfile() }

        btnApplyLive.setOnClickListener {
            val previous = RuntimeConfig.load(this)
            val updated = readConfigFromUi()
            val descriptorBacked = engine.loadedModel.value?.descriptorBacked == true
            val profile = editingProfile.takeIf { BuildConfig.RUNTIME_LAB }
            val needsReload = profile == null && previous.requiresReloadComparedTo(updated, descriptorBacked)
            lifecycleScope.launch {
                val ok = engine.applyRuntimeConfigLive(updated, profile)
                if (ok) refreshProfileLabel()
                val msg = when {
                    !ok && profile != null -> getString(R.string.runtime_profile_apply_failed)
                    !ok -> "Runtime busy or backend unavailable"
                    needsReload -> getString(R.string.runtime_reload_required_toast)
                    else -> getString(R.string.runtime_applied_live)
                }
                Toast.makeText(this@RuntimeSettingsActivity, msg, Toast.LENGTH_SHORT).show()
            }
        }

        btnSaveReload.setOnClickListener {
            val updated = readConfigFromUi()
            if (BuildConfig.RUNTIME_LAB) {
                reloadCurrentModel(
                    unloadTwice = false,
                    profileSelection = RuntimeProfileSelection(editingProfile, updated),
                )
            } else {
                RuntimeConfig.save(this, updated)
                reloadCurrentModel(unloadTwice = false)
            }
        }

        btnUnloadRam.setOnClickListener {
            lifecycleScope.launch {
                engine.unloadModel()
                Toast.makeText(this@RuntimeSettingsActivity, R.string.runtime_unloaded_toast, Toast.LENGTH_SHORT).show()
            }
        }

        if (BuildConfig.RUNTIME_LAB) {
            btnLabOpenGguf.setOnClickListener {
                pickLocalGguf.launch(arrayOf("application/octet-stream", "*/*"))
            }
            btnLabFailPrefill.setOnClickListener { armFault(1, "Prefill fault (GLM-01) armed for next turn") }
            btnLabFailPrepare.setOnClickListener { armFault(2, "Preparation fault (GLM-02) armed for next load") }
            btnLabUnloadReload.setOnClickListener { reloadCurrentModel(unloadTwice = true) }
        }
    }

    private fun armFault(code: Int, toastMsg: String) {
        lifecycleScope.launch {
            try {
                engine.armLabFault(code)
                Toast.makeText(this@RuntimeSettingsActivity, toastMsg, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this@RuntimeSettingsActivity, e.message ?: "Cannot arm fault now", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun reloadCurrentModel(
        unloadTwice: Boolean,
        profileSelection: RuntimeProfileSelection? = null,
    ) {
        val localUriStr = LlamaEngine.getLocalGgufUri(applicationContext)
            ?: if (BuildConfig.RUNTIME_LAB) {
                getSharedPreferences(MainActivity.LAB_PREFS, MODE_PRIVATE).getString(MainActivity.LAB_URI, null)
            } else null

        val loaded = engine.loadedModel.value
        val useStoredLocal = localUriStr != null &&
            (LlamaEngine.prefersLocalGguf(applicationContext) || !LlamaEngine.modelsExist(this))
        if (loaded?.descriptorBacked ?: useStoredLocal) {
            val uri = localUriStr?.let(Uri::parse)
            if (uri == null) {
                Toast.makeText(this, R.string.toast_model_not_found, Toast.LENGTH_SHORT).show()
                return
            }
            val name = LlamaEngine.getLocalGgufName(applicationContext) ?: resolveDisplayName(uri)
            reloadWithDescriptor(uri, name, unloadTwice, profileSelection = profileSelection)
            return
        }

        val model = LlamaEngine.getSelectedModel(applicationContext)
        val modelPath = LlamaEngine.modelPath(applicationContext)
        if (!File(modelPath).exists()) {
            val message = if (profileSelection != null) {
                RuntimeConfig.save(this, profileSelection.config, profileSelection.profile)
                editedSettings.clear()
                refreshProfileLabel()
                R.string.runtime_profile_saved_for_next_load
            } else {
                R.string.toast_model_not_found
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            return
        }
        val mmprojPath = LlamaEngine.mmprojPath(applicationContext)?.takeIf { File(it).exists() }
        val cfg = profileSelection?.config ?: RuntimeConfig.load(this)
        val isLesCatalogModel = model.noExtraBufts
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (unloadTwice) {
                    engine.unloadModel()
                    engine.unloadModel()
                }
                engine.loadModel(
                    pathToModel = modelPath,
                    pathToMmproj = mmprojPath,
                    nCtx = cfg.nCtx,
                    temperature = cfg.temperature,
                    topK = cfg.topK,
                    topP = cfg.topP,
                    minP = cfg.minP,
                    repeatPenalty = cfg.repeatPenalty,
                    seed = cfg.seed,
                    nThreads = cfg.nThreads,
                    nThreadsBatch = cfg.nThreadsBatch,
                    cpuAffinityMode = cfg.cpuAffinityMode,
                    nUbatch = cfg.nUbatch,
                    moeSlotBank = if (isLesCatalogModel) cfg.effectiveSlotBankFor(false) else 0,
                    moeExpertPredictor = if (isLesCatalogModel) cfg.effectivePredictorFor(false) else false,
                    prefetchDepth = cfg.lookaheadPrefetchDepth,
                    noExtraBufts = if (isLesCatalogModel) true else null,
                    profileSelection = profileSelection,
                )
                withContext(Dispatchers.Main) {
                    if (profileSelection != null) refreshProfileLabel()
                    Toast.makeText(this@RuntimeSettingsActivity, R.string.toast_model_loaded, Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IncompatibleGgufException) {
                withContext(Dispatchers.Main) { showIncompatibleGgufDialog(e.inspection) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@RuntimeSettingsActivity, getString(R.string.toast_load_failed, e.message), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showIncompatibleGgufDialog(inspection: GgufInspectionResult) {
        AlertDialog.Builder(this)
            .setTitle(R.string.gguf_incompatible_title)
            .setMessage(inspection.rejectionDialogMessage())
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun reloadWithDescriptor(
        uri: Uri,
        displayName: String,
        unloadTwice: Boolean,
        profileSelection: RuntimeProfileSelection? = null,
        rememberLocalSelection: Boolean = false,
    ) {
        val cfg = profileSelection?.config ?: RuntimeConfig.load(this)
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val pfd = contentResolver.openFileDescriptor(uri, "r")
                        ?: throw RuntimeError(RuntimeErrorCode.MODEL_LOAD_FAILED)
                    pfd.use {
                        val inspection = GgufHeaderInspector.inspect(it, displayName)
                        if (rememberLocalSelection && inspection.isCompatible) {
                            try {
                                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            } catch (_: SecurityException) {
                                // A short-lived provider grant can still support the current load.
                            }
                        }
                        if (unloadTwice && inspection.isCompatible) {
                            engine.unloadModel()
                            engine.unloadModel()
                        }
                        engine.loadModel(
                            pathToModel = "",
                            nCtx = cfg.nCtx,
                            temperature = cfg.temperature,
                            topK = cfg.topK,
                            topP = cfg.topP,
                            minP = cfg.minP,
                            repeatPenalty = cfg.repeatPenalty,
                            seed = cfg.seed,
                            nThreads = cfg.nThreads,
                            nThreadsBatch = cfg.nThreadsBatch,
                            cpuAffinityMode = cfg.cpuAffinityMode,
                            nUbatch = cfg.nUbatch,
                            moeSlotBank = 0,
                            moeExpertPredictor = false,
                            prefetchDepth = cfg.lookaheadPrefetchDepth,
                            noExtraBufts = null, // automatic LES + RAM-budgeted policy in LlamaEngine
                            laboratoryDescriptor = it.fd,
                            displayNameOverride = displayName,
                            ggufInspection = inspection,
                            profileSelection = profileSelection,
                            rememberDescriptorUri = uri.toString().takeIf { rememberLocalSelection },
                        )
                    }
                }
                if (profileSelection != null) refreshProfileLabel()
                Toast.makeText(this@RuntimeSettingsActivity, getString(R.string.toast_load_success, displayName), Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IncompatibleGgufException) {
                showIncompatibleGgufDialog(e.inspection)
            } catch (e: Exception) {
                Toast.makeText(this@RuntimeSettingsActivity, getString(R.string.toast_load_failed, e.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun observeRuntime() {
        lifecycleScope.launch {
            engine.refreshEffectiveConfig()
            combine(
                engine.state,
                engine.loadedModel,
                engine.effectiveConfig,
                engine.lastOutcome,
                engine.sessionVersion,
            ) { state, loaded, eff, outcome, sessionVer ->
                arrayOf(state, loaded, eff, outcome, sessionVer)
            }.collect { arr ->
                val state = arr[0] as LlamaState
                val loaded = arr[1] as LoadedModelSnapshot?
                val eff = arr[2] as EffectiveRuntimeConfig?
                val outcome = arr[3] as RequestOutcome?
                val sessionVer = arr[4] as Long

                val busy = state is LlamaState.LoadingModel ||
                    state is LlamaState.UnloadingModel ||
                    state is LlamaState.ProcessingUserPrompt ||
                    state is LlamaState.Generating
                btnPerformanceProfile.isEnabled = !busy
                btnApplyLive.isEnabled = !busy
                btnSaveReload.isEnabled = !busy
                btnUnloadRam.isEnabled = !busy && (state is LlamaState.ModelReady || state is LlamaState.Error)

                tvEffectiveSummary.text = buildEffectiveText(state, loaded, eff, outcome)
                if (BuildConfig.RUNTIME_LAB) {
                    val flags = runCatching { engine.labResourceFlags() }.getOrDefault(-1)
                    tvLabDiagnostics.text = buildLabText(state, outcome, sessionVer, flags)
                }
            }
        }
    }

    private fun buildEffectiveText(
        state: LlamaState,
        loaded: LoadedModelSnapshot?,
        eff: EffectiveRuntimeConfig?,
        outcome: RequestOutcome?,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("State: ${state.javaClass.simpleName} (PID ${Process.myPid()} · ggml-cpu=${engine.loadedCpuVariant})")
        if (eff == null || !eff.loaded) {
            sb.appendLine("Model: none loaded in native memory")
        } else {
            val sizeGb = eff.modelSizeBytes?.let { "%.2f GB".format(it / 1e9) } ?: "?"
            sb.appendLine("Model: ${loaded?.displayName ?: "loaded"} (${eff.modelDesc ?: "?"}, $sizeGb)")
            loaded?.ggufInspection?.let { hdr ->
                sb.appendLine(hdr.compactUiSummary(eff.useExtraBufts))
            }
            sb.appendLine("Context: n_ctx=${eff.nCtx ?: "?"} (train=${eff.nCtxTrain ?: "?"}) · batch=${eff.nBatch ?: "?"}/${eff.nUbatch ?: "?"}")
            val affLabel = "${eff.cpuAffinityMode} (applied=${eff.cpuAffinityApplied}, mask=${eff.cpuAffinityMask ?: "?"})"
            sb.appendLine("Threads: decode=${eff.nThreads} · batch=${eff.nThreadsBatch ?: eff.nThreads} · affinity=$affLabel")
            val extraNote = loaded?.ggufInspection?.extraBuftsDecisionReason(LlamaEngine.deviceTotalRamBytes(this))
            sb.appendLine("LES: ${eff.lesSummary()} · extra_bufts=${eff.useExtraBufts}${extraNote?.let { " [$it]" } ?: ""}")
            if (!eff.nativeBufferSummary.isNullOrBlank()) {
                sb.appendLine("Buffers: ${eff.nativeBufferSummary}")
            }
            sb.appendLine(
                "Sampler: temp=${"%.2f".format(eff.temperature)} · top_k=${eff.topK} · top_p=${"%.2f".format(eff.topP)} · min_p=${"%.2f".format(eff.minP)} · rep=${"%.2f".format(eff.repeatPenalty)} · seed=${eff.seed}"
            )
            sb.appendLine("KV pos: ${eff.kvPosition ?: 0} tokens")
        }
        if (outcome != null) {
            val prefill = outcome.prefillTokPerSec?.let { "%.2f tok/s".format(it) } ?: "n/a"
            val speed = outcome.decodeTokPerSec?.let { "%.2f tok/s".format(it) } ?: "n/a"
            val ttft = outcome.ttftMs?.let { "${it} ms" } ?: "n/a"
            sb.append("Last turn #${outcome.requestId}: ${outcome.reason} · prompt=${outcome.promptTokens ?: "?"} ($prefill) · out=${outcome.completionTokens ?: 0} ($speed) · TTFT=$ttft")
        }
        return sb.toString().trimEnd()
    }

    private fun buildLabText(
        state: LlamaState,
        outcome: RequestOutcome?,
        sessionVer: Long,
        flags: Int,
    ): String {
        val flagDesc = if (flags < 0) "n/a" else {
            val parts = mutableListOf<String>()
            if ((flags and 1) != 0) parts.add("model")
            if ((flags and 2) != 0) parts.add("vision")
            if ((flags and 4) != 0) parts.add("decoder")
            if ((flags and 8) != 0) parts.add("file_fd")
            if (parts.isEmpty()) "0 (all released)" else "0x${flags.toString(16)} [${parts.joinToString(",")}]"
        }
        val errName = (state as? LlamaState.Error)?.exception?.code?.name ?: "none"
        return buildString {
            appendLine("Package: $packageName (${BuildConfig.VERSION_NAME})")
            appendLine("PID: ${Process.myPid()} · sessionVersion=$sessionVer")
            appendLine("Native handles: $flagDesc")
            appendLine("Error state: $errName")
            append("Last outcome: ${outcome?.reason ?: "none"} / ${outcome?.error ?: "ok"} / session=${outcome?.session ?: "none"}")
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment ?: "local.gguf"
    }
}
