package com.example.minicpm_v_demo

import android.graphics.Bitmap

sealed class ChatMessage {
    abstract val id: Long

    data class UserMessage(
        override val id: Long,
        val text: String,
        val imageBitmap: Bitmap? = null,
        val imageInfo: String? = null,
        val isPrefilling: Boolean = false,
        val isVideo: Boolean = false
    ) : ChatMessage()

    data class AiMessage(
        override val id: Long,
        val text: String,
        val isGenerating: Boolean = false,
        val notice: String? = null,
        val telemetryFooter: String? = null,
    ) : ChatMessage()

    data class WelcomeCard(
        override val id: Long = 0L,
        val isTextOnly: Boolean = false
    ) : ChatMessage()
}
