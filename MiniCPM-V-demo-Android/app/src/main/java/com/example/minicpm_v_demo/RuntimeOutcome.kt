package com.example.minicpm_v_demo

enum class RequestPhase { Prefill, Decode }

data class ActiveRequest(val id: Long, val phase: RequestPhase, val cancelling: Boolean = false)

data class LoadedModelSnapshot(
    val requestedStructure: RuntimeModelStructure,
    val slotBankSupported: Boolean,
    val descriptorBacked: Boolean,
    val visionAvailable: Boolean,
    val displayName: String = "",
    val effectiveConfig: EffectiveRuntimeConfig? = null,
    val ggufInspection: GgufInspectionResult? = null,
)

enum class RuntimeErrorCode(val publicMessage: String, val recovery: RecoveryAction) {
    INVALID_REQUEST("Enter a non-empty prompt within the supported token limit.", RecoveryAction.None),
    MODEL_NOT_READY("The model is not ready. Load or recover it before retrying.", RecoveryAction.Reload),
    RUNTIME_BUSY("Another operation is using the model.", RecoveryAction.None),
    MODEL_LOAD_FAILED("Could not load and prepare the selected model.", RecoveryAction.Reload),
    CONTEXT_LENGTH_EXCEEDED("The prompt exceeds the model context. Reload to start a new conversation.", RecoveryAction.Reload),
    PREFILL_FAILED("Processing the prompt failed. Reload the model to recover.", RecoveryAction.Reload),
    DECODE_FAILED("Generation failed. Reload the model to recover.", RecoveryAction.Reload),
    CONTEXT_RESET_FAILED("Could not reset the context. Reload the model to recover.", RecoveryAction.Reload),
    BACKEND_UNAVAILABLE("The native runtime is unavailable.", RecoveryAction.None),
}

enum class RecoveryAction { None, Reload }

class RuntimeError(val code: RuntimeErrorCode) : Exception(code.publicMessage)

enum class FinishReason { Completed, Length, Cancelled, Failed, Rejected }

enum class SessionDisposition { Unchanged, Committed, Invalidated }

data class RequestOutcome(
    val requestId: Long,
    val reason: FinishReason,
    val error: RuntimeErrorCode? = null,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val finalPosition: Int? = null,
    val session: SessionDisposition = SessionDisposition.Unchanged,
    val ttftMs: Long? = null,
    val totalMs: Long? = null,
    val prefillMs: Double? = null,
    val prefillTokPerSec: Double? = null,
    val decodeTokPerSec: Double? = null,
)

sealed interface GenerationEvent {
    data class Text(val fragment: String) : GenerationEvent
    data class Terminal(val outcome: RequestOutcome) : GenerationEvent
}
