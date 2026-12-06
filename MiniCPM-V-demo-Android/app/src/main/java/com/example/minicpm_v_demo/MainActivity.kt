package com.example.minicpm_v_demo

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import io.noties.markwon.Markwon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var recyclerChat: RecyclerView
    private lateinit var chatAdapter: ChatAdapter
    private lateinit var etInput: TextInputEditText
    private lateinit var btnSend: ImageButton
    private lateinit var btnStopBar: MaterialButton
    private lateinit var btnImage: ImageButton
    private lateinit var btnThink: MaterialButton
    private lateinit var btnClearChat: ImageButton
    private lateinit var btnRuntimeSettings: ImageButton
    private lateinit var btnModelManager: ImageButton
    private lateinit var btnImageSlice: ImageButton
    private lateinit var cardRuntimeStatus: MaterialCardView
    private lateinit var tvRuntimeStatusPrimary: TextView
    private lateinit var tvRuntimeStatusDetail: TextView
    private lateinit var btnRuntimeAction: MaterialButton
    private lateinit var progressRuntimeBusy: LinearProgressIndicator
    private lateinit var cardInputBar: View
    private lateinit var appBarLayout: AppBarLayout
    private lateinit var tvTitle: TextView

    private lateinit var engine: LlamaEngine
    private var generationJob: Job? = null
    private val isModelReady: Boolean
        get() = ::engine.isInitialized && engine.state.value is LlamaState.ModelReady &&
                engine.activeRequest.value == null
    private var lastShownError: RuntimeError? = null
    private val pickLocalGguf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val displayName = getFileName(uri)
            inspectAndImportLocalGguf(uri, displayName)
        }
    }
    private var isImagePrefilled = false
    private var isProcessingVideo = false
    private var hasAutoLoaded = false
    private var loadedModelId: String? = null
    private var messageIdCounter = 1L
    private val messages = mutableListOf<ChatMessage>()
    private var createdWithLocale: String? = null
    private var isLocaleRestart = false
    private var leavingForOcr = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createdWithLocale = LocaleManager.currentLanguage(this).tag

        // If the selected model is a TTS model, redirect to TtsActivity immediately.
        // The chat interface is only meaningful for LLM/VLM models.
        if (shouldRedirectToTts()) {
            startActivity(Intent(this, TtsActivity::class.java))
            finish()
            return
        }
        if (shouldRedirectToOcr()) {
            leavingForOcr = true
            val next = Intent(this, OcrActivity::class.java)
            intent.getStringExtra(OcrActivity.EXTRA_OCR_PATH)?.let { path ->
                next.putExtra(OcrActivity.EXTRA_OCR_PATH, path)
            }
            startActivity(next)
            finish()
            return
        }

        setContentView(R.layout.activity_main)

        // Edge-to-edge: pad the root content for status/nav bars and the IME
        // so the bottom input bar follows the soft keyboard up. Without this,
        // targetSdk=35+ draws content behind the IME and the input bar gets
        // covered.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val rootContent = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(rootContent) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.updatePadding(
                left = sysBars.left,
                top = sysBars.top,
                right = sysBars.right,
                bottom = maxOf(sysBars.bottom, ime.bottom)
            )
            insets
        }

        LlamaEngine.migrateLegacyLayoutIfNeeded(applicationContext)

        initViews()
        setupRecyclerView()
        setupClickListeners()
        initEngine()
    }

    private fun initViews() {
        recyclerChat = findViewById(R.id.recycler_chat)
        etInput = findViewById(R.id.et_input)
        btnSend = findViewById(R.id.btn_send)
        btnStopBar = findViewById(R.id.btn_stop_bar)
        btnImage = findViewById(R.id.btn_image)
        btnThink = findViewById(R.id.btn_think)
        btnClearChat = findViewById(R.id.btn_clear_chat)
        btnRuntimeSettings = findViewById(R.id.btn_runtime_settings)
        btnModelManager = findViewById(R.id.btn_model_manager)
        btnImageSlice = findViewById(R.id.btn_image_slice)
        cardRuntimeStatus = findViewById(R.id.card_runtime_status)
        tvRuntimeStatusPrimary = findViewById(R.id.tv_runtime_status_primary)
        tvRuntimeStatusDetail = findViewById(R.id.tv_runtime_status_detail)
        btnRuntimeAction = findViewById(R.id.btn_runtime_action)
        progressRuntimeBusy = findViewById(R.id.progress_runtime_busy)
        cardInputBar = findViewById(R.id.card_input_bar)
        appBarLayout = findViewById(R.id.appBarLayout)
        tvTitle = findViewById(R.id.tv_title)
        tvTitle.setText(if (BuildConfig.RUNTIME_LAB) R.string.runtime_title_lab else R.string.runtime_title)
    }

    private fun setupRecyclerView() {
        chatAdapter = ChatAdapter(Markwon.create(this))
        chatAdapter.setOnStopClick {
            engine.cancelGeneration()
        }
        chatAdapter.setOnSuggestionClick { suggestion ->
            if (isModelReady && !isProcessingVideo) {
                etInput.setText(suggestion)
                handleUserInput()
            } else if (!isModelReady) {
                Toast.makeText(this, R.string.toast_load_model_first, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, R.string.toast_wait_video, Toast.LENGTH_SHORT).show()
            }
        }

        recyclerChat.layoutManager = LinearLayoutManager(this)
        recyclerChat.adapter = chatAdapter

        cardInputBar.viewTreeObserver.addOnGlobalLayoutListener {
            recyclerChat.setPadding(
                recyclerChat.paddingLeft,
                recyclerChat.paddingTop,
                recyclerChat.paddingRight,
                cardInputBar.height
            )
        }

        val selectedModel = LlamaEngine.getSelectedModel(applicationContext)
        messages.add(ChatMessage.WelcomeCard(isTextOnly = selectedModel.isTextOnly))
        chatAdapter.submitList(messages.toList())
    }

    private fun setupClickListeners() {
        // Pick image OR video.  iOS demo's HXPhotoPicker exposes both
        // photo and video in a single picker; on Android we ask SAF
        // for either MIME, so the user gets the same "pick anything
        // viewable" affordance with no extra "video" button.  Video is
        // only fed to the model if the loaded model is V-4.6 (gated in
        // [handleSelectedMedia] / [LlamaEngine.isVideoUnderstandingSupported]).
        btnImage.setOnClickListener { getMedia.launch(arrayOf("image/*", "video/*")) }
        btnThink.setOnClickListener {
            val next = !LlamaEngine.getEnableThinking(this)
            engine.setEnableThinking(next)
            refreshThinkButton()
        }
        if (BuildConfig.RUNTIME_LAB) tvTitle.setOnLongClickListener {
            showLabActions()
            true
        }
        btnRuntimeSettings.setOnClickListener {
            startActivity(Intent(this, RuntimeSettingsActivity::class.java))
        }
        btnSend.setOnClickListener { handleUserInput() }
        btnStopBar.setOnClickListener {
            if (::engine.isInitialized) engine.cancelGeneration()
        }
        btnClearChat.setOnClickListener {
            if (::engine.isInitialized && (engine.activeRequest.value != null || generationJob?.isActive == true)) {
                Toast.makeText(this, R.string.runtime_status_stopping, Toast.LENGTH_SHORT).show()
            } else {
                showClearChatDialog()
            }
        }
        btnModelManager.setOnClickListener {
            startActivity(Intent(this, ModelManagerActivity::class.java))
        }
        btnImageSlice.setOnClickListener { showImageSliceDialog() }

        etInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                collapseAppBar()
                scrollToBottom()
            }
        }
    }

    private fun collapseAppBar() {
        appBarLayout.setExpanded(false, true)
    }

    private fun scrollToBottom() {
        recyclerChat.post {
            val adapterCount = chatAdapter.itemCount
            if (adapterCount == 0) return@post
            val layoutManager = recyclerChat.layoutManager as? LinearLayoutManager ?: return@post
            val lastView = layoutManager.findViewByPosition(adapterCount - 1)
            if (lastView != null) {
                val offset = recyclerChat.height - recyclerChat.paddingBottom - lastView.height
                layoutManager.scrollToPositionWithOffset(adapterCount - 1, offset.coerceAtMost(0))
            } else {
                recyclerChat.scrollToPosition(adapterCount - 1)
            }
        }
    }

    private fun showClearChatDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.clear_chat)
            .setMessage(R.string.clear_chat_confirm)
            .setPositiveButton(R.string.confirm) { _, _ ->
                clearChat()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /**
     * Pops up the slice-cap picker.  The slider drives a live preview of
     * the selected value; only on dialog "confirm" do we persist + push
     * the value to native.  Cancel = no-op.
     *
     * Live update path is cheap (no mmproj reload), but we still gate it
     * behind a confirm step so users don't accidentally regenerate cached
     * embeddings while dragging the knob.
     */
    private fun showImageSliceDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_image_slice, null, false)
        val slider = view.findViewById<com.google.android.material.slider.Slider>(R.id.slider_image_slice)
        val tvValue = view.findViewById<android.widget.TextView>(R.id.tv_image_slice_value)

        val initial = LlamaEngine.getImageMaxSliceNums(this)
        slider.value = initial.toFloat()
        tvValue.text = initial.toString()
        slider.addOnChangeListener { _, value, _ -> tvValue.text = value.toInt().toString() }

        AlertDialog.Builder(this)
            .setTitle(R.string.image_slice_dialog_title)
            .setView(view)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val chosen = slider.value.toInt()
                lifecycleScope.launch {
                    engine.setImageMaxSliceNums(chosen)
                    val msgRes = if (engine.isVisionSupported) {
                        R.string.image_slice_apply_toast
                    } else {
                        R.string.image_slice_pending_toast
                    }
                    Toast.makeText(this@MainActivity, getString(msgRes, chosen), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun clearChatUI() {
        messages.clear()
        val selectedModel = LlamaEngine.getSelectedModel(applicationContext)
        messages.add(ChatMessage.WelcomeCard(isTextOnly = selectedModel.isTextOnly))
        messageIdCounter = 1L
        isImagePrefilled = false
        chatAdapter.submitList(messages.toList())
    }

    private fun clearChat() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                engine.clearContext()
                withContext(Dispatchers.Main) {
                    clearChatUI()
                    Toast.makeText(this@MainActivity, R.string.clear_chat_toast, Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error clearing context", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, getString(R.string.toast_clear_chat_failed, e.message), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun initEngine() {
        lifecycleScope.launch(Dispatchers.Default) {
            engine = LlamaEngine.getInstance(applicationContext)
            withContext(Dispatchers.Main) {
                observeEngineState()
            }
        }
    }

    private fun observeEngineState() {
        lifecycleScope.launch {
            combine(
                engine.state,
                engine.activeRequest,
                engine.loadedModel,
                engine.effectiveConfig,
                engine.lastOutcome,
            ) { state, active, loaded, eff, outcome ->
                arrayOf(state, active, loaded, eff, outcome)
            }.collect { arr ->
                val state = arr[0] as LlamaState
                val active = arr[1] as ActiveRequest?
                val loaded = arr[2] as LoadedModelSnapshot?
                val eff = arr[3] as EffectiveRuntimeConfig?
                val outcome = arr[4] as RequestOutcome?

                renderRuntimeStatus(state, active, loaded, eff, outcome)

                when (state) {
                    is LlamaState.Uninitialized,
                    is LlamaState.Initializing -> {
                        enableInput(false)
                        showStopBar(false)
                    }
                    is LlamaState.Initialized -> {
                        enableInput(false)
                        showStopBar(false)
                        if (!hasAutoLoaded) {
                            hasAutoLoaded = true
                            loadDefaultModel()
                        }
                    }
                    is LlamaState.LoadingModel,
                    is LlamaState.UnloadingModel -> {
                        enableInput(false)
                        showStopBar(false)
                    }
                    is LlamaState.ModelReady -> {
                        lastShownError = null
                        loadedModelId = if (loaded?.descriptorBacked == true) null
                        else LlamaEngine.getSelectedModel(applicationContext).id
                        val busy = active != null
                        enableInput(!busy && !isProcessingVideo)
                        showStopBar(busy, stopping = active?.cancelling == true)
                        updateUIForModelType()
                    }
                    is LlamaState.ProcessingSystemPrompt,
                    is LlamaState.ProcessingUserPrompt,
                    is LlamaState.Generating -> {
                        enableInput(false)
                        showStopBar(true, stopping = active?.cancelling == true)
                    }
                    is LlamaState.PrefillingImage -> {
                        etInput.isEnabled = true
                        btnSend.isEnabled = !isProcessingVideo
                        btnImage.isEnabled = false
                        showStopBar(false)
                    }
                    is LlamaState.Error -> {
                        enableInput(false)
                        showStopBar(false)
                        if (lastShownError !== state.exception) {
                            lastShownError = state.exception
                            showRecovery(state.exception.code)
                        }
                    }
                }
            }
        }
    }

    private fun showStopBar(show: Boolean, stopping: Boolean = false) {
        if (show) {
            btnSend.visibility = View.GONE
            btnStopBar.visibility = View.VISIBLE
            btnStopBar.isEnabled = !stopping
            btnStopBar.setText(if (stopping) R.string.runtime_status_stopping else R.string.stop_generating)
        } else {
            btnStopBar.visibility = View.GONE
            btnSend.visibility = View.VISIBLE
        }
    }

    private fun renderRuntimeStatus(
        state: LlamaState,
        active: ActiveRequest?,
        loaded: LoadedModelSnapshot?,
        eff: EffectiveRuntimeConfig?,
        outcome: RequestOutcome?,
    ) {
        val defaultStroke = MaterialColors.getColor(cardRuntimeStatus, com.google.android.material.R.attr.colorOutline)
        val errorStroke = MaterialColors.getColor(cardRuntimeStatus, com.google.android.material.R.attr.colorError)
        val primaryStroke = MaterialColors.getColor(cardRuntimeStatus, com.google.android.material.R.attr.colorPrimary)

        when (state) {
            is LlamaState.Uninitialized,
            is LlamaState.Initializing -> {
                cardRuntimeStatus.strokeColor = defaultStroke
                tvRuntimeStatusPrimary.setText(R.string.status_initializing)
                tvRuntimeStatusDetail.text = "llama.cpp-omni · ARM64"
                progressRuntimeBusy.visibility = View.VISIBLE
                btnRuntimeAction.visibility = View.GONE
            }
            is LlamaState.Initialized -> {
                cardRuntimeStatus.strokeColor = defaultStroke
                tvRuntimeStatusPrimary.setText(R.string.runtime_status_no_model)
                tvRuntimeStatusDetail.setText(R.string.runtime_status_no_model_hint)
                progressRuntimeBusy.visibility = View.GONE
                btnRuntimeAction.visibility = View.VISIBLE
                btnRuntimeAction.setText(R.string.runtime_import_gguf)
                btnRuntimeAction.setOnClickListener {
                    pickLocalGguf.launch(arrayOf("application/octet-stream", "*/*"))
                }
            }
            is LlamaState.LoadingModel -> {
                cardRuntimeStatus.strokeColor = primaryStroke
                tvRuntimeStatusPrimary.setText(R.string.status_loading)
                tvRuntimeStatusDetail.text = "Preparing GGUF weights, KV cache and LES state…"
                progressRuntimeBusy.visibility = View.VISIBLE
                btnRuntimeAction.visibility = View.GONE
            }
            is LlamaState.UnloadingModel -> {
                cardRuntimeStatus.strokeColor = defaultStroke
                tvRuntimeStatusPrimary.setText(R.string.status_unloading)
                tvRuntimeStatusDetail.text = "Releasing native model and context handles…"
                progressRuntimeBusy.visibility = View.VISIBLE
                btnRuntimeAction.visibility = View.GONE
            }
            is LlamaState.ProcessingSystemPrompt,
            is LlamaState.ProcessingUserPrompt,
            is LlamaState.Generating -> {
                cardRuntimeStatus.strokeColor = primaryStroke
                tvRuntimeStatusPrimary.setText(
                    when {
                        active?.cancelling == true -> R.string.runtime_status_stopping
                        active?.phase == RequestPhase.Prefill || state !is LlamaState.Generating -> R.string.runtime_status_prefill
                        else -> R.string.status_generating
                    }
                )
                tvRuntimeStatusDetail.text = eff?.compactSummary()
                    ?: loaded?.displayName?.ifBlank { null }
                    ?: getString(R.string.status_generating)
                progressRuntimeBusy.visibility = View.VISIBLE
                btnRuntimeAction.visibility = View.GONE
            }
            is LlamaState.PrefillingImage -> {
                cardRuntimeStatus.strokeColor = primaryStroke
                tvRuntimeStatusPrimary.setText(R.string.status_prefilling_image)
                tvRuntimeStatusDetail.text = eff?.compactSummary() ?: ""
                progressRuntimeBusy.visibility = View.VISIBLE
                btnRuntimeAction.visibility = View.GONE
            }
            is LlamaState.ModelReady -> {
                cardRuntimeStatus.strokeColor = defaultStroke
                val name = loaded?.displayName?.ifBlank { null } ?: getString(R.string.status_ready)
                tvRuntimeStatusPrimary.text = "${getString(R.string.status_ready)} · $name"
                val baseDetail = eff?.compactSummary() ?: ""
                tvRuntimeStatusDetail.text = when (outcome?.reason) {
                    FinishReason.Cancelled -> listOf("Cancelled · KV reset", baseDetail).filter { it.isNotBlank() }.joinToString(" · ")
                    FinishReason.Length -> listOf("Max tokens · KV reset", baseDetail).filter { it.isNotBlank() }.joinToString(" · ")
                    FinishReason.Completed -> {
                        val speed = outcome.decodeTokPerSec?.let { "${"%.1f".format(it)} tok/s" }
                        listOfNotNull(baseDetail.takeIf { it.isNotBlank() }, speed).joinToString(" · ")
                    }
                    else -> baseDetail.ifBlank { getString(R.string.runtime_settings_title) }
                }
                progressRuntimeBusy.visibility = View.GONE
                btnRuntimeAction.visibility = View.VISIBLE
                btnRuntimeAction.setText(R.string.runtime_action_settings)
                btnRuntimeAction.setOnClickListener {
                    startActivity(Intent(this, RuntimeSettingsActivity::class.java))
                }
            }
            is LlamaState.Error -> {
                cardRuntimeStatus.strokeColor = errorStroke
                tvRuntimeStatusPrimary.text = "Error · ${state.exception.code.name}"
                tvRuntimeStatusDetail.text = state.exception.code.publicMessage
                progressRuntimeBusy.visibility = View.GONE
                btnRuntimeAction.visibility = View.VISIBLE
                if (state.exception.code.recovery == RecoveryAction.Reload) {
                    btnRuntimeAction.setText(R.string.runtime_recover)
                    btnRuntimeAction.setOnClickListener { triggerRecoveryReload() }
                } else {
                    btnRuntimeAction.setText(R.string.runtime_action_settings)
                    btnRuntimeAction.setOnClickListener {
                        startActivity(Intent(this, RuntimeSettingsActivity::class.java))
                    }
                }
            }
        }
    }

    private fun triggerRecoveryReload(unloadTwice: Boolean = false) {
        val uri = savedLocalGgufUri()
        if (uri != null && (engine.loadedModel.value?.descriptorBacked == true || !LlamaEngine.modelsExist(this))) {
            val name = LlamaEngine.getLocalGgufName(applicationContext) ?: getFileName(uri)
            loadLocalGguf(uri, name, unloadTwice = unloadTwice)
        } else {
            reloadAfterModelSwitch(unloadTwice = unloadTwice)
        }
    }

    private fun savedLocalGgufUri(): Uri? {
        LlamaEngine.getLocalGgufUri(applicationContext)?.let { return Uri.parse(it) }
        if (BuildConfig.RUNTIME_LAB) {
            getSharedPreferences(LAB_PREFS, MODE_PRIVATE).getString(LAB_URI, null)?.let { return Uri.parse(it) }
        }
        return null
    }

    private fun enableInput(enable: Boolean) {
        etInput.isEnabled = enable
        btnSend.isEnabled = enable
        if (!enable) {
            btnImage.isEnabled = false
        } else {
            btnImage.isEnabled = engine.isVisionSupported
        }
    }

    private fun shouldRedirectToTts(): Boolean {
        val model = LlamaEngine.getSelectedModel(applicationContext)
        return model.isTts
    }

    private fun shouldRedirectToOcr(): Boolean {
        return LlamaEngine.getSelectedModel(applicationContext).isOcr
    }

    private fun updateUIForModelType() {
        val model = LlamaEngine.getSelectedModel(applicationContext)
        val isVision = engine.isVisionSupported
        val isDescriptor = engine.loadedModel.value?.descriptorBacked == true

        tvTitle.setText(if (BuildConfig.RUNTIME_LAB) R.string.runtime_title_lab else R.string.runtime_title)
        btnImage.visibility = if (isVision) View.VISIBLE else View.GONE
        btnImageSlice.visibility = if (isVision) View.VISIBLE else View.GONE
        btnImage.isEnabled = isVision
        val supportsThink = isDescriptor || model.supportsThinking
        btnThink.visibility = if (supportsThink) View.VISIBLE else View.GONE
        if (supportsThink) {
            refreshThinkButton()
        }

        refreshWelcomeCard(isDescriptor || model.isTextOnly)
    }

    private fun refreshThinkButton() {
        val on = LlamaEngine.getEnableThinking(this)
        btnThink.isChecked = on
        btnThink.alpha = if (on) 1f else 0.7f
    }

    private fun refreshWelcomeCard(isTextOnly: Boolean) {
        val welcomeIndex = messages.indexOfFirst { it is ChatMessage.WelcomeCard }
        if (welcomeIndex >= 0) {
            messages[welcomeIndex] = ChatMessage.WelcomeCard(isTextOnly = isTextOnly)
            chatAdapter.submitList(messages.toList())
        }
    }

    private fun loadDefaultModel() {
        val ctx = applicationContext
        val savedLocal = savedLocalGgufUri()
        if (savedLocal != null && LlamaEngine.prefersLocalGguf(ctx)) {
            loadLocalGguf(savedLocal, LlamaEngine.getLocalGgufName(ctx) ?: getFileName(savedLocal))
            return
        }
        val model = LlamaEngine.getSelectedModel(ctx)
        val ggufFile = File(LlamaEngine.modelPath(ctx))
        val mmprojPathStr = LlamaEngine.mmprojPath(ctx)
        val mmprojFile = mmprojPathStr?.let { File(it) }

        val ggufMissing = !ggufFile.exists()
        val mmprojMissing = !model.isTextOnly && (mmprojFile == null || !mmprojFile.exists())

        if (ggufMissing || mmprojMissing) {
            if (savedLocal != null) {
                loadLocalGguf(savedLocal, LlamaEngine.getLocalGgufName(ctx) ?: getFileName(savedLocal))
                return
            }
            if (BuildConfig.RUNTIME_LAB) return
            promptDownloadModels(
                ggufMissing = ggufMissing,
                mmprojMissing = mmprojMissing
            )
            return
        }

        val cfg = RuntimeConfig.load(ctx)
        val isLesCatalogModel = model.noExtraBufts
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val mmprojArg = if (mmprojFile != null && mmprojFile.exists()) mmprojFile.absolutePath else null
                engine.loadModel(
                    pathToModel = ggufFile.absolutePath,
                    pathToMmproj = mmprojArg,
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
                )
                LlamaEngine.setLocalGguf(ctx, null, null)
                loadedModelId = model.id
            } catch (e: Exception) {
                Log.e(TAG, "Error loading model", e)
                hasAutoLoaded = false
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, getString(R.string.toast_model_load_failed, e.message), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun promptDownloadModels(ggufMissing: Boolean, mmprojMissing: Boolean) {
        val message = when {
            ggufMissing && mmprojMissing ->
                getString(R.string.download_prompt_all_missing)
            mmprojMissing ->
                getString(R.string.download_prompt_mmproj_missing)
            else ->
                getString(R.string.download_prompt_incomplete)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.download_prompt_title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton(R.string.go_download) { _, _ ->
                startActivity(Intent(this, ModelManagerActivity::class.java))
            }
            .setNegativeButton(R.string.later) { _, _ ->
                Toast.makeText(
                    this,
                    R.string.download_prompt_hint,
                    Toast.LENGTH_LONG
                ).show()
            }
            .show()
    }

    private val getMedia = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { handleSelectedMedia(it) }
    }

    private fun handleSelectedMedia(uri: Uri) {
        if (!isModelReady) {
            Toast.makeText(this, R.string.toast_load_model_first, Toast.LENGTH_SHORT).show()
            return
        }
        val mime = contentResolver.getType(uri).orEmpty()
        when {
            mime.startsWith("video/") -> handleSelectedVideo(uri)
            mime.startsWith("image/") || mime.isEmpty() -> handleSelectedImage(uri)
            else -> {
                Toast.makeText(this, getString(R.string.toast_unsupported_file, mime), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handleSelectedImage(uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val imageData = contentResolver.openInputStream(uri)?.use { input ->
                    val bitmap = BitmapFactory.decodeStream(input)
                        ?: throw RuntimeException(getString(R.string.error_decode_image))
                    val stream = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                    Pair(stream.toByteArray(), bitmap)
                } ?: throw RuntimeException(getString(R.string.error_read_image))

                val (imageBytes, bitmap) = imageData

                val imageName = getFileName(uri)
                val width = bitmap.width
                val height = bitmap.height
                val sizeKb = imageBytes.size / 1024
                val imageInfo = "$width x $height ($sizeKb KB)"
                val msgId = messageIdCounter++

                withContext(Dispatchers.Main) {
                    val imageMessage = ChatMessage.UserMessage(
                        id = msgId,
                        text = "",
                        imageBitmap = bitmap,
                        imageInfo = imageInfo,
                        isPrefilling = true
                    )
                    messages.add(imageMessage)
                    chatAdapter.submitList(messages.toList()) {
                        scrollToBottom()
                    }
                }

                engine.prefillImage(imageBytes)

                isImagePrefilled = true

                withContext(Dispatchers.Main) {
                    val index = messages.indexOfFirst { it.id == msgId }
                    if (index >= 0) {
                        messages[index] = (messages[index] as ChatMessage.UserMessage).copy(
                            isPrefilling = false
                        )
                        chatAdapter.submitList(messages.toList())
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing image", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, getString(R.string.toast_image_failed, e.message), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /**
     * Video-understanding pipeline (iOS-equivalent
     * MBHomeViewController+CaptureVideo.processVideoFrame):
     * extract up to 64 uniformly-sampled frames off the IO dispatcher,
     * append a single chat cell with the first frame as thumbnail,
     * then hand the frames to [LlamaEngine.prefillVideoFrames] which
     * loops `prefillImage(...)` under a temporary slice=1 cap.
     *
     * Gated to MiniCPM-V-4.6 because that's where iOS enables the
     * feature and where the native nCtx bump to 8192 takes effect
     * (see prepare() in llama_jni.cpp).
     */
    private fun handleSelectedVideo(uri: Uri) {
        if (!engine.isVideoUnderstandingSupported) {
            Toast.makeText(this,
                R.string.video_only_v46,
                Toast.LENGTH_LONG).show()
            return
        }

        isProcessingVideo = true
        lifecycleScope.launch(Dispatchers.IO) {
            val msgId = messageIdCounter++
            val startNs = System.nanoTime()
            try {
                val extracted = VideoFrameExtractor.extract(applicationContext, uri)
                val info = VideoFrameExtractor.formatVideoInfo(applicationContext, extracted)
                Log.i(TAG, "Video info: $info")

                withContext(Dispatchers.Main) {
                    val videoMessage = ChatMessage.UserMessage(
                        id = msgId,
                        text = "",
                        imageBitmap = extracted.thumbnail,
                        imageInfo = info,
                        isPrefilling = true,
                        isVideo = true
                    )
                    messages.add(videoMessage)
                    chatAdapter.submitList(messages.toList()) {
                        scrollToBottom()
                    }
                }

                engine.prefillVideoFrames(extracted.frames) { current, total ->
                    withContext(Dispatchers.Main) {
                        val index = messages.indexOfFirst { it.id == msgId }
                        if (index >= 0) {
                            val cur = messages[index] as ChatMessage.UserMessage
                            messages[index] = cur.copy(
                                imageInfo = getString(R.string.video_processing_progress, info, current, total)
                            )
                            chatAdapter.submitList(messages.toList())
                        }
                    }
                }

                isImagePrefilled = true

                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
                withContext(Dispatchers.Main) {
                    isProcessingVideo = false
                    val index = messages.indexOfFirst { it.id == msgId }
                    if (index >= 0) {
                        val cur = messages[index] as ChatMessage.UserMessage
                        messages[index] = cur.copy(
                            imageInfo = getString(R.string.video_preprocessing_done, info, elapsedMs / 1000.0),
                            isPrefilling = false
                        )
                        chatAdapter.submitList(messages.toList())
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing video", e)
                withContext(Dispatchers.Main) {
                    isProcessingVideo = false
                    val index = messages.indexOfFirst { it.id == msgId }
                    if (index >= 0) {
                        messages.removeAt(index)
                        chatAdapter.submitList(messages.toList())
                    }
                    Toast.makeText(this@MainActivity, getString(R.string.toast_video_failed, e.message), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun getFileName(uri: Uri): String {
        val cursor = contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) {
                    return it.getString(nameIndex)
                }
            }
        }
        return "file-${System.currentTimeMillis()}"
    }

    private fun handleUserInput() {
        if (!isModelReady || isProcessingVideo || generationJob?.isActive == true) return
        val userMsg = etInput.text.toString().trim()
        if (userMsg.isEmpty()) {
            Toast.makeText(this, R.string.toast_empty_input, Toast.LENGTH_SHORT).show()
            return
        }

        etInput.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(etInput.windowToken, 0)

        etInput.text = null
        enableInput(false)

        collapseAppBar()

        val msgId = messageIdCounter++
        val userMessage = ChatMessage.UserMessage(
            id = msgId,
            text = userMsg,
            imageBitmap = null,
            imageInfo = null
        )
        messages.add(userMessage)
        chatAdapter.submitList(messages.toList()) {
            scrollToBottom()
        }

        isImagePrefilled = false

        val aiMsgId = messageIdCounter++
        val aiMessage = ChatMessage.AiMessage(id = aiMsgId, text = "", isGenerating = true)
        messages.add(aiMessage)
        chatAdapter.setActiveAiMessage(aiMsgId)
        chatAdapter.submitList(messages.toList()) {
            scrollToBottom()
        }

        val maxTokens = RuntimeConfig.load(this).maxTokens
        generationJob = lifecycleScope.launch {
            val response = StringBuilder()
            var notice: String? = null
            var telemetryFooter: String? = null
            try {
                engine.generate(userMsg, predictLength = maxTokens).collect { event ->
                    when (event) {
                        is GenerationEvent.Text -> {
                            response.append(event.fragment)
                            val index = messages.indexOfFirst { it.id == aiMsgId }
                            if (index >= 0) {
                                messages[index] = aiMessage.copy(text = response.toString())
                            }
                            chatAdapter.updateStreamingText(aiMsgId, response.toString())
                            scrollToBottom()
                        }
                        is GenerationEvent.Terminal -> {
                            val o = event.outcome
                            if (o.reason == FinishReason.Rejected) {
                                o.error?.let {
                                    Toast.makeText(this@MainActivity, it.publicMessage, Toast.LENGTH_SHORT).show()
                                }
                            }
                            notice = when (o.reason) {
                                FinishReason.Cancelled -> getString(R.string.runtime_conversation_reset)
                                FinishReason.Length -> getString(R.string.runtime_length_reset)
                                FinishReason.Failed -> o.error?.publicMessage
                                else -> null
                            }
                            if (o.reason == FinishReason.Completed ||
                                o.reason == FinishReason.Length ||
                                o.reason == FinishReason.Cancelled
                            ) {
                                val parts = mutableListOf<String>()
                                o.completionTokens?.let { parts.add("$it tok") }
                                o.decodeTokPerSec?.let { parts.add("${"%.1f".format(it)} tok/s") }
                                o.ttftMs?.let { parts.add("TTFT ${"%.2f".format(it / 1000.0)}s") }
                                if (parts.isNotEmpty()) telemetryFooter = parts.joinToString(" · ")
                            }
                        }
                    }
                }
            } finally {
                val index = messages.indexOfFirst { it.id == aiMsgId }
                if (index >= 0) {
                    if (response.isEmpty() && notice == null) messages.removeAt(index)
                    else messages[index] = aiMessage.copy(
                        text = response.toString(),
                        isGenerating = false,
                        notice = notice,
                        telemetryFooter = telemetryFooter,
                    )
                }
                chatAdapter.setGeneratingDone(aiMsgId)
                chatAdapter.clearActiveAiMessage()
                chatAdapter.submitList(messages.toList())
                enableInput(isModelReady && !isProcessingVideo)
                scrollToBottom()
            }
        }
    }

    private fun showRecovery(code: RuntimeErrorCode) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(code.name)
            .setMessage(code.publicMessage)
            .setNegativeButton(R.string.cancel, null)
        if (code.recovery == RecoveryAction.Reload) {
            dialog.setPositiveButton(R.string.runtime_recover) { _, _ ->
                triggerRecoveryReload()
            }
        }
        dialog.show()
    }

    private fun showLabActions() {
        if (!::engine.isInitialized || !BuildConfig.RUNTIME_LAB) return
        AlertDialog.Builder(this)
            .setTitle("Runtime lab")
            .setItems(
                arrayOf(
                    "Open Runtime & Lab panel",
                    "Open local text GGUF (read-only)",
                    "Fail next prefill",
                    "Fail next preparation",
                    "Unload twice and reload the same GGUF",
                ),
            ) { _, option ->
                when (option) {
                    0 -> startActivity(Intent(this, RuntimeSettingsActivity::class.java))
                    1 -> pickLocalGguf.launch(arrayOf("application/octet-stream", "*/*"))
                    2, 3 -> lifecycleScope.launch {
                        try {
                            engine.armLabFault(option - 1)
                            Toast.makeText(this@MainActivity, "One-shot fault armed", Toast.LENGTH_SHORT).show()
                        } catch (e: IllegalStateException) {
                            Toast.makeText(this@MainActivity, e.message, Toast.LENGTH_SHORT).show()
                        }
                    }
                    4 -> triggerRecoveryReload(unloadTwice = true)
                }
            }
            .show()
    }

    private fun showIncompatibleGgufDialog(inspection: GgufInspectionResult) {
        AlertDialog.Builder(this)
            .setTitle(R.string.gguf_incompatible_title)
            .setMessage(inspection.rejectionDialogMessage())
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun inspectAndImportLocalGguf(uri: Uri, displayName: String) {
        lifecycleScope.launch {
            val inspection = withContext(Dispatchers.IO) {
                LlamaEngine.inspectSafGguf(applicationContext, uri, displayName)
            }
            Log.i("GgufInspector", "Inspected $displayName in ${inspection.inspectionTimeMs}ms: ${inspection.compatibility} (${inspection.dominantTensorSummary()})")
            if (!inspection.isCompatible) {
                // Reject BEFORE JNI and BEFORE unloading any currently active model or overwriting saved URI.
                if (::engine.isInitialized) engine.recordInspection(inspection)
                showIncompatibleGgufDialog(inspection)
                return@launch
            }
            loadLocalGguf(uri, displayName, precheckedInspection = inspection, rememberSelection = true)
        }
    }

    private fun loadLocalGguf(
        uri: Uri,
        displayName: String,
        unloadTwice: Boolean = false,
        precheckedInspection: GgufInspectionResult? = null,
        rememberSelection: Boolean = false,
    ) {
        enableInput(false)
        val cfg = RuntimeConfig.load(this)
        lifecycleScope.launch {
            try {
                val inspection = precheckedInspection ?: withContext(Dispatchers.IO) {
                    LlamaEngine.inspectSafGguf(applicationContext, uri, displayName)
                }
                if (!inspection.isCompatible) {
                    engine.recordInspection(inspection)
                    showIncompatibleGgufDialog(inspection)
                    return@launch
                }
                if (unloadTwice) {
                    engine.unloadModel()
                    engine.unloadModel()
                }
                withContext(Dispatchers.IO) {
                    val descriptor = contentResolver.openFileDescriptor(uri, "r")
                        ?: throw RuntimeError(RuntimeErrorCode.MODEL_LOAD_FAILED)
                    descriptor.use {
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
                        )
                    }
                }
                if (rememberSelection) {
                    try {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        LlamaEngine.setLocalGguf(applicationContext, uri.toString(), displayName)
                    } catch (_: SecurityException) {
                        // The provider can still allow the current session without a persistent grant.
                    }
                }
                clearChatUI()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IncompatibleGgufException) {
                showIncompatibleGgufDialog(e.inspection)
            } catch (_: Exception) {
                if (engine.state.value !is LlamaState.Error) showRecovery(RuntimeErrorCode.MODEL_LOAD_FAILED)
            } finally {
                enableInput(isModelReady)
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            val v = currentFocus
            if (v is TextInputEditText) {
                val barRect = android.graphics.Rect()
                cardInputBar.getGlobalVisibleRect(barRect)
                if (!barRect.contains(ev.rawX.toInt(), ev.rawY.toInt())) {
                    v.clearFocus()
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.hideSoftInputFromWindow(v.windowToken, 0)
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        val currentTag = LocaleManager.currentLanguage(this).tag
        if (createdWithLocale != null && createdWithLocale != currentTag) {
            isLocaleRestart = true
            LocaleManager.recreateSeamlessly(this)
            return
        }
        // Re-check: if the model was switched to a TTS model while this
        // activity was in the background, redirect to TtsActivity.
        if (shouldRedirectToTts()) {
            startActivity(Intent(this, TtsActivity::class.java))
            finish()
            return
        }
        if (shouldRedirectToOcr()) {
            leavingForOcr = true
            val next = Intent(this, OcrActivity::class.java)
            intent.getStringExtra(OcrActivity.EXTRA_OCR_PATH)?.let { path ->
                next.putExtra(OcrActivity.EXTRA_OCR_PATH, path)
            }
            startActivity(next)
            finish()
            return
        }
        if (!::engine.isInitialized) return
        val selectedId = LlamaEngine.getSelectedModel(applicationContext).id

        if (loadedModelId != null && loadedModelId != selectedId) {
            loadedModelId = null
            hasAutoLoaded = false
            reloadAfterModelSwitch()
        } else if (LlamaEngine.consumeModelSwitched(applicationContext)) {
            loadedModelId = selectedId
            clearChatUI()
            updateUIForModelType()
        }
    }

    private fun reloadAfterModelSwitch(unloadTwice: Boolean = false) {
        hasAutoLoaded = true
        enableInput(false)
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                engine.unloadModel()
                if (unloadTwice) engine.unloadModel()
            } catch (e: Exception) {
                Log.w(TAG, "Error unloading during model switch", e)
            }
            withContext(Dispatchers.Main) {
                clearChatUI()
                loadDefaultModel()
            }
        }
    }

    override fun onStop() {
        if (::engine.isInitialized && generationJob?.isActive == true) engine.cancelGeneration()
        generationJob?.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing && !isLocaleRestart && !leavingForOcr && ::engine.isInitialized) {
            engine.destroy()
        }
        super.onDestroy()
    }

    companion object {
        private val TAG = MainActivity::class.java.simpleName
        internal const val LAB_PREFS = "runtime_lab"
        internal const val LAB_URI = "model_uri"
        internal const val LAB_FORCE_BASELINE_CPU = "force_baseline_cpu"
    }
}
