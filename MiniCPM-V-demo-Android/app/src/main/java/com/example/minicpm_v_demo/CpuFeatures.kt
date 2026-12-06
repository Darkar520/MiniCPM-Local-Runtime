package com.example.minicpm_v_demo

import android.util.Log
import java.io.File

object CpuFeatures {
    private const val TAG = "CpuFeatures"

    private val features: Set<String> by lazy { readFeatures() }

    val hasI8mm: Boolean get() = "i8mm" in features
    val hasBf16: Boolean get() = "bf16" in features
    val hasSve2: Boolean get() = "sve2" in features
    val hasDotprod: Boolean get() = "asimddp" in features
    // ARMv8.2-a FP16 vector arithmetic requires ASIMD FP16 (`asimdhp`) alongside scalar `fphp`.
    val hasFp16: Boolean get() = "fphp" in features && "asimdhp" in features

    /**
     * Returns the best available ggml-cpu library variant tag for the current CPU:
     * - `"v86"` for ARMv8.6-a (`i8mm && bf16 && dotprod && fp16`)
     * - `"v82"` for ARMv8.2-a (`dotprod && fp16`, e.g., Snapdragon 888 / Kryo 680)
     * - `null` for baseline ARMv8-a (`libggml-cpu.so`)
     */
    fun bestGgmlCpuVariant(): String? = selectGgmlCpuVariant(
        hasI8mm = hasI8mm,
        hasBf16 = hasBf16,
        hasDotprod = hasDotprod,
        hasFp16 = hasFp16,
    )

    internal fun ggmlCpuVariants(): List<String> = when (bestGgmlCpuVariant()) {
        "v86" -> listOf("v86", "v82")
        "v82" -> listOf("v82")
        else -> emptyList()
    }

    internal fun selectGgmlCpuVariant(
        hasI8mm: Boolean,
        hasBf16: Boolean,
        hasDotprod: Boolean,
        hasFp16: Boolean,
    ): String? = when {
        hasI8mm && hasBf16 && hasDotprod && hasFp16 -> "v86"
        hasDotprod && hasFp16 -> "v82"
        else -> null
    }

    internal fun parseCpuInfoFeatures(cpuInfoText: String): Set<String> =
        cpuInfoText.lineSequence()
            .firstOrNull { it.startsWith("Features") }
            ?.substringAfter(":")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.split(Regex("\\s+"))
            ?.toSet()
            ?: emptySet()

    fun summary(): String = buildString {
        append("CPU features: ${features.joinToString()}\n")
        append("dotprod=$hasDotprod fp16=$hasFp16 i8mm=$hasI8mm bf16=$hasBf16 sve2=$hasSve2\n")
        append("Selected ggml-cpu variant: ${bestGgmlCpuVariant() ?: "baseline"}")
    }

    private fun readFeatures(): Set<String> = try {
        val parsed = parseCpuInfoFeatures(File("/proc/cpuinfo").readText())
        if (parsed.isEmpty()) {
            Log.w(TAG, "No Features line in /proc/cpuinfo")
        }
        parsed
    } catch (e: Exception) {
        Log.e(TAG, "Failed to read /proc/cpuinfo", e)
        emptySet()
    }
}
