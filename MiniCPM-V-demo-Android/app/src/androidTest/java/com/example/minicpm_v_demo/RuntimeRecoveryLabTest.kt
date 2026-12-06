package com.example.minicpm_v_demo

import android.content.Context
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RuntimeRecoveryLabTest {
    @Test
    fun recoverFromRealPrefillAndPartialPreparationInSameActivity() {
        assumeTrue(BuildConfig.RUNTIME_LAB)
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.tianchi.minicpmv.lab", app.packageName)
        val privateFile = if (InstrumentationRegistry.getArguments().getString("model_source") == "private") {
            File(LlamaEngine.modelDir(app), MODEL_RELATIVE_PATH)
        } else null
        val uri = if (privateFile == null) {
            (LlamaEngine.getLocalGgufUri(app)
                ?: app.getSharedPreferences(MainActivity.LAB_PREFS, Context.MODE_PRIVATE)
                    .getString(MainActivity.LAB_URI, null))?.let(Uri::parse)
                ?: error("Select the independently verified MiniCPM GGUF in Runtime lab first.")
        } else null
        verifyReference(privateFile?.inputStream() ?: checkNotNull(app.contentResolver.openInputStream(checkNotNull(uri))))
        val catalogModel = if (privateFile != null) {
            ModelInfo.AVAILABLE_MODELS.first { it.ggufFileName == privateFile.name }
        } else null
        if (catalogModel != null) {
            LlamaEngine.setSelectedModel(app, catalogModel.id)
            LlamaEngine.setLocalGguf(app, null, null)
        }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var originalActivity: MainActivity
            val pid = Process.myPid()
            scenario.onActivity { originalActivity = it }
            val engine = LlamaEngine.getInstance(app)
            runBlocking {
                withTimeout(300_000) {
                    val ready = engine.state.first { it is LlamaState.ModelReady || it is LlamaState.Error }
                    assertTrue(ready is LlamaState.ModelReady)
                    engine.clearKv()
                    val control = expectHealthy(engine, "before_fault", pid)

                    engine.armLabFault(1)
                    val (_, failure) = runTurn(engine, "prefill_fault", pid)
                    assertEquals(FinishReason.Failed, failure.reason)
                    assertEquals(RuntimeErrorCode.PREFILL_FAILED, failure.error)
                    assertEquals(SessionDisposition.Invalidated, failure.session)
                    assertTrue(checkNotNull(failure.promptTokens) > 0)
                    assertEquals(RuntimeErrorCode.PREFILL_FAILED, (engine.state.value as LlamaState.Error).exception.code)

                    val (text, rejection) = runTurn(engine, "rejected_before_recovery", pid)
                    assertEquals("", text)
                    assertEquals(FinishReason.Rejected, rejection.reason)
                    assertEquals(RuntimeErrorCode.MODEL_NOT_READY, rejection.error)
                    assertEquals(failure, engine.lastOutcome.value)

                    engine.unloadModel()
                    assertEquals(0, engine.labResourceFlags())
                    engine.unloadModel()
                    assertEquals(0, engine.labResourceFlags())
                    log("unload_twice", pid)
                    reload(app, engine, uri, privateFile)
                    assertEquals(control, expectHealthy(engine, "after_reload", pid))

                    engine.unloadModel()
                    engine.armLabFault(2)
                    val preparation = runCatching { reload(app, engine, uri, privateFile) }.exceptionOrNull()
                    assertEquals(RuntimeErrorCode.MODEL_LOAD_FAILED, (preparation as RuntimeError).code)
                    assertEquals(0, engine.labResourceFlags())
                    log("partial_preparation_released", pid)
                    reload(app, engine, uri, privateFile)
                    assertEquals(control, expectHealthy(engine, "after_partial_fault", pid))
                }
            }
            scenario.onActivity { assertSame(originalActivity, it) }
            assertEquals(pid, Process.myPid())
            log("same_activity_and_pid", pid)
        }
    }

    private fun verifyReference(stream: InputStream) {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        stream.use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                size += count
                check(size <= MODEL_SIZE) { "Selected object is larger than the reference GGUF." }
                digest.update(buffer, 0, count)
            }
        }
        assertEquals(MODEL_SIZE, size)
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        assertEquals(MODEL_SHA256, hash)
        log("reference_sha256_verified", Process.myPid())
    }

    private suspend fun reload(app: Context, engine: LlamaEngine, uri: Uri?, privateFile: File?) {
        if (privateFile != null) {
            engine.loadModel(privateFile.absolutePath, temperature = 0f, noExtraBufts = true)
            return
        }
        checkNotNull(app.contentResolver.openFileDescriptor(checkNotNull(uri), "r")).use { fd ->
            engine.loadModel("", temperature = 0f, noExtraBufts = true, laboratoryDescriptor = fd.fd)
        }
    }

    private suspend fun expectHealthy(engine: LlamaEngine, stage: String, pid: Int): String {
        val (text, outcome) = runTurn(engine, stage, pid)
        assertEquals(EXPECTED, text.trim())
        assertEquals(FinishReason.Completed, outcome.reason)
        assertTrue(engine.state.value is LlamaState.ModelReady)
        return text.trim()
    }

    private suspend fun runTurn(engine: LlamaEngine, stage: String, pid: Int): Pair<String, RequestOutcome> {
        val text = StringBuilder()
        var terminal: RequestOutcome? = null
        log("${stage}_started", pid)
        engine.generate(PROMPT, predictLength = 160).collect { event ->
            check(terminal == null) { "Event after terminal" }
            when (event) {
                is GenerationEvent.Text -> text.append(event.fragment)
                is GenerationEvent.Terminal -> terminal = event.outcome
            }
        }
        val outcome = checkNotNull(terminal)
        log("${stage}_${outcome.reason}_${outcome.error}", pid)
        return text.toString() to outcome
    }

    private fun log(stage: String, pid: Int) {
        Log.i("Func001Acceptance", "stage=$stage pid=$pid monotonic_ns=${SystemClock.elapsedRealtimeNanos()}")
    }

    private companion object {
        const val MODEL_SIZE = 6_819_610_624L
        const val MODEL_RELATIVE_PATH = "minicpm5-15b-a2_5b-les/MiniCPM5-15B-A2_5B-Q3_gud-LCO.gguf"
        const val MODEL_SHA256 = "eaf2ebe86871055a18785b2dc2ab57879db6da36bf6d01bf0a5742aef5870e17"
        const val PROMPT = "Compute 37 times 19. Reply on one line: the integer, one space, then the words alpha beta gamma delta epsilon zeta eta theta in that order. No punctuation."
        const val EXPECTED = "703 alpha beta gamma delta epsilon zeta eta theta"
    }
}
