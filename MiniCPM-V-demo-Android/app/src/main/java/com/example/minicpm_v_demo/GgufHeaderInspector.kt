package com.example.minicpm_v_demo

import android.os.ParcelFileDescriptor
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.Locale

enum class GgufCompatibility {
    COMPATIBLE_LES,
    COMPATIBLE_STANDARD,
    INCOMPATIBLE_FORMAT,
}

class IncompatibleGgufException(val inspection: GgufInspectionResult) :
    Exception(inspection.failureReason ?: "Incompatible GGUF format")

data class GgufInspectionResult(
    val compatibility: GgufCompatibility,
    val displayName: String? = null,
    val fileSizeBytes: Long? = null,
    val inspectionTimeMs: Long = 0L,
    val magic: String = "",
    val version: Int = 0,
    val tensorCount: Long = 0L,
    val kvCount: Long = 0L,
    val architecture: String? = null,
    val modelName: String? = null,
    val sizeLabel: String? = null,
    val fileType: Int? = null,
    val blockCount: Int? = null,
    val contextLength: Int? = null,
    val expertCount: Int? = null,
    val expertUsedCount: Int? = null,
    val lesKeys: List<String> = emptyList(),
    val hasLesLayout: Boolean = false,
    val prismKeys: List<String> = emptyList(),
    val hasPrismHadamard: Boolean = false,
    val tensorTypeCounts: Map<Int, Int> = emptyMap(),
    val unsupportedTensorTypes: Map<Int, Int> = emptyMap(),
    val failureReason: String? = null,
    val requiredBackend: String? = null,
) {
    val isCompatible: Boolean
        get() = compatibility == GgufCompatibility.COMPATIBLE_LES ||
            compatibility == GgufCompatibility.COMPATIBLE_STANDARD

    /**
     * Format-only rule: `llama_model_params.use_extra_bufts = false` (`noExtraBufts = true`) is
     * mandatory for LES/LCO models (`les.moe.layout`), where weight repacking would corrupt strided
     * expert views (AGENTS.md Rule 1). Standard GGUFs are format-eligible for `CPU_REPACK`/`KleidiAI`.
     */
    val recommendedNoExtraBufts: Boolean
        get() = compatibility == GgufCompatibility.COMPATIBLE_LES

    /**
     * Memory-aware automatic `noExtraBufts` policy calibrated empirically on Huawei P50 Pro (8 GB RAM):
     * - LES/LCO (`les.moe.layout`): always `true` (mandatory layout invariant).
     * - Standard GGUF with `repackEligibleTensorCount == 0`: `false` (zero anonymous RAM overhead).
     * - Standard GGUF whose file size exceeds [GgufHeaderInspector.REPACK_MAX_MODEL_TO_RAM_RATIO] (45 %)
     *   of total physical RAM: `true` (guards against Android `lmkd` SIGKILL caused by repacked
     *   non-reclaimable anonymous RAM; measured +746 MiB `RssAnon` -> SIGKILL on 6.19 GB / 8 GB RAM).
     * - Otherwise: `false` (enables `CPU_REPACK` / `KleidiAI`).
     */
    fun recommendedNoExtraBuftsForMemory(totalDeviceRamBytes: Long?): Boolean {
        if (compatibility == GgufCompatibility.COMPATIBLE_LES) return true
        if (repackEligibleTensorCount <= 0) return false
        val modelBytes = fileSizeBytes
        if (modelBytes != null && totalDeviceRamBytes != null && totalDeviceRamBytes > 0L) {
            val safeLimit = (totalDeviceRamBytes.toDouble() * GgufHeaderInspector.REPACK_MAX_MODEL_TO_RAM_RATIO).toLong()
            if (modelBytes > safeLimit) return true
        }
        return false
    }

    fun extraBuftsDecisionReason(totalDeviceRamBytes: Long?): String = when {
        compatibility == GgufCompatibility.COMPATIBLE_LES -> "OFF (LES layout invariant)"
        repackEligibleTensorCount <= 0 -> "ON (no repack-eligible tensors)"
        recommendedNoExtraBuftsForMemory(totalDeviceRamBytes) -> "OFF (RAM-guarded: model > 45% physical RAM)"
        else -> "ON (standard GGUF within RAM budget)"
    }

    /** True only when the file declares `les.moe.layout` and is opened by file path (not SAF FD). */
    fun supportsSlotBank(descriptorBacked: Boolean): Boolean =
        compatibility == GgufCompatibility.COMPATIBLE_LES && !descriptorBacked

    /** Number of tensors in this file eligible for ARMv8.2+ `CPU_REPACK` (Q4_0, Q4_K, Q5_K, Q6_K, IQ4_NL, MXFP4, Q8_0). */
    val repackEligibleTensorCount: Int
        get() = tensorTypeCounts.entries
            .filter { it.key in GgufHeaderInspector.ARM_CPU_REPACK_TYPES }
            .sumOf { it.value }

    /** Number of tensors eligible for KleidiAI (`Q4_0`, `Q8_0` only in `llama.cpp-omni@eefebf4e399a`). */
    val kleidiAiEligibleTensorCount: Int
        get() = tensorTypeCounts.entries
            .filter { it.key in GgufHeaderInspector.KLEIDIAI_TYPES }
            .sumOf { it.value }

    fun dominantTensorSummary(maxTypes: Int = 4): String {
        if (tensorTypeCounts.isEmpty()) return "none"
        return tensorTypeCounts.entries
            .sortedByDescending { it.value }
            .take(maxTypes)
            .joinToString(", ") { (typeId, count) ->
                "${GgufHeaderInspector.tensorTypeName(typeId)}($count)"
            }
    }

    fun formatLabel(): String = when (compatibility) {
        GgufCompatibility.COMPATIBLE_LES -> "LES/LCO (les.moe.layout)"
        GgufCompatibility.COMPATIBLE_STANDARD -> "Standard GGUF"
        GgufCompatibility.INCOMPATIBLE_FORMAT -> "Incompatible GGUF"
    }

    fun compactUiSummary(effectiveUseExtraBufts: Boolean? = null): String {
        val arch = architecture ?: "unknown"
        val moe = if (expertCount != null && expertCount > 0) {
            " · MoE ${expertUsedCount ?: "?"}/${expertCount}"
        } else ""
        val extra = when (effectiveUseExtraBufts) {
            true -> " · extra_bufts=ON"
            false -> " · extra_bufts=OFF"
            null -> " · auto noExtraBufts=$recommendedNoExtraBufts"
        }
        return "GGUF v$version · arch=$arch$moe · ${formatLabel()}\n" +
            "Tensors($tensorCount): ${dominantTensorSummary()} · repack_eligible=$repackEligibleTensorCount · kleidiai_eligible=$kleidiAiEligibleTensorCount$extra"
    }

    fun rejectionDialogMessage(): String = buildString {
        if (!displayName.isNullOrBlank()) {
            appendLine("File: $displayName")
        }
        if (magic.isNotBlank()) {
            appendLine("Header: magic=$magic, version=$version, tensors=$tensorCount, kv=$kvCount")
        }
        appendLine("Architecture: ${architecture ?: "unknown"}${sizeLabel?.let { " ($it)" } ?: ""}")
        if (fileType != null) {
            appendLine("GGUF file_type: $fileType")
        }
        if (unsupportedTensorTypes.isNotEmpty()) {
            val bad = unsupportedTensorTypes.entries
                .sortedByDescending { it.value }
                .joinToString(", ") { (id, cnt) ->
                    "${GgufHeaderInspector.tensorTypeName(id)} [ggml_type=$id] x$cnt"
                }
            appendLine("Unsupported tensor types: $bad")
        }
        if (hasPrismHadamard) {
            appendLine("Prism metadata detected: ${prismKeys.take(4).joinToString(", ")}")
        }
        if (!failureReason.isNullOrBlank()) {
            appendLine("Reason: $failureReason")
        }
        if (!requiredBackend.isNullOrBlank()) {
            appendLine("Required backend: $requiredBackend")
        }
        append("Rejected before JNI load; any currently loaded model remains intact.")
    }
}

/**
 * Fast, read-only GGUF v2/v3 header and tensor-table inspector (<50 ms, zero copies, zero mmap).
 * Safe on multi-GB files via [File], [ParcelFileDescriptor], or synthetic [InputStream] in JVM tests.
 */
object GgufHeaderInspector {

    private const val GGUF_MAGIC_LE = 0x46554747 // "GGUF" in little-endian
    private const val MIN_SUPPORTED_VERSION = 2
    private const val MAX_SUPPORTED_VERSION = 3

    // Defensive bounds against corrupt/adversarial headers (negative controls).
    private const val MAX_SANE_TENSORS = 1_000_000L
    private const val MAX_SANE_KV = 1_000_000L
    private const val MAX_SANE_KEY_BYTES = 4096L
    private const val MAX_SANE_STRING_CAPTURE_BYTES = 16_384L
    private const val MAX_SANE_SKIP_BYTES = 256L * 1024L * 1024L
    private const val MAX_SANE_ARRAY_LEN = 50_000_000L
    private const val MAX_ARRAY_DEPTH = 4
    private const val MAX_TENSOR_DIMS = 16
    private const val READER_BUFFER_BYTES = 64 * 1024

    // GGUF metadata value types (gguf.h)
    private const val GGUF_TYPE_UINT8 = 0
    private const val GGUF_TYPE_INT8 = 1
    private const val GGUF_TYPE_UINT16 = 2
    private const val GGUF_TYPE_INT16 = 3
    private const val GGUF_TYPE_UINT32 = 4
    private const val GGUF_TYPE_INT32 = 5
    private const val GGUF_TYPE_FLOAT32 = 6
    private const val GGUF_TYPE_BOOL = 7
    private const val GGUF_TYPE_STRING = 8
    private const val GGUF_TYPE_ARRAY = 9
    private const val GGUF_TYPE_UINT64 = 10
    private const val GGUF_TYPE_INT64 = 11
    private const val GGUF_TYPE_FLOAT64 = 12

    // Verified against llama.cpp-omni@eefebf4e399a ggml/include/ggml.h:389-432
    val SUPPORTED_GGML_TYPES: Set<Int> = setOf(
        0,  // F32
        1,  // F16
        2,  // Q4_0
        3,  // Q4_1
        // 4, 5 removed
        6,  // Q5_0
        7,  // Q5_1
        8,  // Q8_0
        9,  // Q8_1
        10, // Q2_K
        11, // Q3_K
        12, // Q4_K
        13, // Q5_K
        14, // Q6_K
        15, // Q8_K
        16, // IQ2_XXS
        17, // IQ2_XS
        18, // IQ3_XXS
        19, // IQ1_S
        20, // IQ4_NL
        21, // IQ3_S
        22, // IQ2_S
        23, // IQ4_XS
        24, // I8
        25, // I16
        26, // I32
        27, // I64
        28, // F64
        29, // IQ1_M
        30, // BF16
        // 31, 32, 33 removed
        34, // TQ1_0
        35, // TQ2_0
        // 36, 37, 38 removed
        39, // MXFP4
        40, // NVFP4
        41, // Q1_0
    )

    // Verified against llama.cpp-omni/ggml/src/ggml-cpu/repack.cpp:4573-4723 (ARM + DOTPROD)
    val ARM_CPU_REPACK_TYPES: Set<Int> = setOf(
        2,  // Q4_0
        8,  // Q8_0
        12, // Q4_K
        13, // Q5_K
        14, // Q6_K
        20, // IQ4_NL
        39, // MXFP4
    )

    // Verified against llama.cpp-omni/ggml/src/ggml-cpu/kleidiai/kleidiai.cpp:453
    val KLEIDIAI_TYPES: Set<Int> = setOf(
        2,  // Q4_0
        8,  // Q8_0
    )

    const val PRISM_PTQ1_0_TYPE_ID = 143

    /**
     * Empirical safety threshold (Huawei P50 Pro 8 GB RAM, C2b ablation): models above 45 % of
     * physical RAM (~3.35 GiB on 8 GB) disable `CPU_REPACK` by default to prevent `lmkd` SIGKILL
     * from non-reclaimable anonymous repacked weight buffers.
     */
    const val REPACK_MAX_MODEL_TO_RAM_RATIO = 0.45

    fun tensorTypeName(typeId: Int): String = when (typeId) {
        0 -> "F32"
        1 -> "F16"
        2 -> "Q4_0"
        3 -> "Q4_1"
        6 -> "Q5_0"
        7 -> "Q5_1"
        8 -> "Q8_0"
        9 -> "Q8_1"
        10 -> "Q2_K"
        11 -> "Q3_K"
        12 -> "Q4_K"
        13 -> "Q5_K"
        14 -> "Q6_K"
        15 -> "Q8_K"
        16 -> "IQ2_XXS"
        17 -> "IQ2_XS"
        18 -> "IQ3_XXS"
        19 -> "IQ1_S"
        20 -> "IQ4_NL"
        21 -> "IQ3_S"
        22 -> "IQ2_S"
        23 -> "IQ4_XS"
        24 -> "I8"
        25 -> "I16"
        26 -> "I32"
        27 -> "I64"
        28 -> "F64"
        29 -> "IQ1_M"
        30 -> "BF16"
        34 -> "TQ1_0"
        35 -> "TQ2_0"
        39 -> "MXFP4"
        40 -> "NVFP4"
        41 -> "Q1_0"
        PRISM_PTQ1_0_TYPE_ID -> "PTQ1_0"
        else -> "UNKNOWN_$typeId"
    }

    fun inspect(file: File): GgufInspectionResult {
        val t0 = System.nanoTime()
        if (!file.isFile || !file.canRead()) {
            return invalidResult(
                displayName = file.name,
                fileSizeBytes = null,
                elapsedMs = elapsedMsSince(t0),
                reason = "File does not exist or is unreadable",
            )
        }
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val size = raf.length()
                val reader = ChannelBinaryReader(raf.channel, size)
                parseHeader(reader, file.name, size, t0)
            }
        } catch (e: Exception) {
            invalidResult(
                displayName = file.name,
                fileSizeBytes = runCatching { file.length() }.getOrNull(),
                elapsedMs = elapsedMsSince(t0),
                reason = e.message ?: "Failed to read GGUF header (${e.javaClass.simpleName})",
            )
        }
    }

    /**
     * Inspects a [ParcelFileDescriptor] using explicit-offset [FileChannel.read] (`pread`) so the
     * caller's descriptor remains open and its file offset is untouched.
     */
    fun inspect(pfd: ParcelFileDescriptor, displayName: String? = null): GgufInspectionResult {
        val t0 = System.nanoTime()
        return try {
            val size = pfd.statSize.takeIf { it > 0L }
            val fis = FileInputStream(pfd.fileDescriptor)
            val channel = fis.channel
            val effectiveSize = size ?: runCatching { channel.size() }.getOrNull()?.takeIf { it > 0L }
            val reader = ChannelBinaryReader(channel, effectiveSize)
            parseHeader(reader, displayName, effectiveSize, t0)
        } catch (e: Exception) {
            invalidResult(
                displayName = displayName,
                fileSizeBytes = pfd.statSize.takeIf { it > 0L },
                elapsedMs = elapsedMsSince(t0),
                reason = e.message ?: "Failed to inspect GGUF descriptor (${e.javaClass.simpleName})",
            )
        }
    }

    fun inspect(
        input: InputStream,
        fileSizeBytes: Long? = null,
        displayName: String? = null,
    ): GgufInspectionResult {
        val t0 = System.nanoTime()
        return try {
            val reader = StreamBinaryReader(BufferedInputStream(input, READER_BUFFER_BYTES))
            parseHeader(reader, displayName, fileSizeBytes, t0)
        } catch (e: Exception) {
            invalidResult(
                displayName = displayName,
                fileSizeBytes = fileSizeBytes,
                elapsedMs = elapsedMsSince(t0),
                reason = e.message ?: "Failed to parse GGUF stream (${e.javaClass.simpleName})",
            )
        }
    }

    private fun parseHeader(
        reader: BinaryReader,
        displayName: String?,
        fileSizeBytes: Long?,
        t0Ns: Long,
    ): GgufInspectionResult {
        val magicBytes = ByteArray(4)
        reader.readFully(magicBytes, 4)
        val magicInt = (magicBytes[0].toInt() and 0xFF) or
            ((magicBytes[1].toInt() and 0xFF) shl 8) or
            ((magicBytes[2].toInt() and 0xFF) shl 16) or
            ((magicBytes[3].toInt() and 0xFF) shl 24)
        val magicStr = String(magicBytes, Charsets.US_ASCII)
        if (magicInt != GGUF_MAGIC_LE) {
            return invalidResult(
                displayName = displayName,
                fileSizeBytes = fileSizeBytes,
                elapsedMs = elapsedMsSince(t0Ns),
                magic = magicStr,
                reason = "Invalid GGUF magic header (expected 'GGUF')",
            )
        }

        val version = reader.readIntLE()
        if (version < MIN_SUPPORTED_VERSION || version > MAX_SUPPORTED_VERSION) {
            return invalidResult(
                displayName = displayName,
                fileSizeBytes = fileSizeBytes,
                elapsedMs = elapsedMsSince(t0Ns),
                magic = magicStr,
                version = version,
                reason = "Unsupported GGUF version $version (supported: v2..v3)",
            )
        }

        val tensorCount = reader.readLongLE()
        val kvCount = reader.readLongLE()
        if (tensorCount < 0L || tensorCount > MAX_SANE_TENSORS || kvCount < 0L || kvCount > MAX_SANE_KV) {
            return invalidResult(
                displayName = displayName,
                fileSizeBytes = fileSizeBytes,
                elapsedMs = elapsedMsSince(t0Ns),
                magic = magicStr,
                version = version,
                tensorCount = tensorCount,
                kvCount = kvCount,
                reason = "Corrupt GGUF header counts (tensors=$tensorCount, kv=$kvCount)",
            )
        }

        var architecture: String? = null
        var modelName: String? = null
        var sizeLabel: String? = null
        var fileType: Int? = null
        val intCandidates = mutableMapOf<String, Int>()
        val lesKeys = mutableListOf<String>()
        val prismKeys = mutableListOf<String>()

        for (i in 0L until kvCount) {
            val key = reader.readKeyString()
            val valueType = reader.readIntLE()
            if (key.startsWith("les.")) lesKeys.add(key)
            if (key.startsWith("prism.")) prismKeys.add(key)

            val wantString = key == "general.architecture" || key == "general.name" || key == "general.size_label"
            val wantInt = key == "general.file_type" ||
                key.endsWith(".block_count") ||
                key.endsWith(".context_length") ||
                key.endsWith(".expert_count") ||
                key.endsWith(".expert_used_count")

            when {
                wantString && valueType == GGUF_TYPE_STRING -> {
                    val v = reader.readCapturedString()
                    when (key) {
                        "general.architecture" -> architecture = v
                        "general.name" -> modelName = v
                        "general.size_label" -> sizeLabel = v
                    }
                }
                wantInt && isIntegerType(valueType) -> {
                    val v = readIntegerAsInt(reader, valueType)
                    if (key == "general.file_type") {
                        fileType = v
                    } else if (v != null) {
                        intCandidates[key] = v
                    }
                }
                else -> skipValue(reader, valueType, depth = 0, fileSizeBytes = fileSizeBytes)
            }
        }

        fun pickArchInt(suffix: String): Int? {
            if (!architecture.isNullOrBlank()) {
                intCandidates["$architecture.$suffix"]?.let { return it }
            }
            return intCandidates.entries.firstOrNull { it.key.endsWith(".$suffix") }?.value
        }

        val blockCount = pickArchInt("block_count")
        val contextLength = pickArchInt("context_length")
        val expertCount = pickArchInt("expert_count")
        val expertUsedCount = pickArchInt("expert_used_count")

        val tensorTypeCounts = LinkedHashMap<Int, Int>()
        for (i in 0L until tensorCount) {
            val nameLen = reader.readLongLE()
            if (nameLen < 0L || nameLen > MAX_SANE_KEY_BYTES) {
                throw IllegalArgumentException("Corrupt tensor name length ($nameLen) at tensor #$i")
            }
            reader.skipFully(nameLen)
            val nDims = reader.readIntLE()
            if (nDims < 0 || nDims > MAX_TENSOR_DIMS) {
                throw IllegalArgumentException("Corrupt tensor dimensions ($nDims) at tensor #$i")
            }
            reader.skipFully(nDims.toLong() * 8L)
            val ggmlType = reader.readIntLE()
            reader.skipFully(8L) // tensor data offset
            tensorTypeCounts[ggmlType] = (tensorTypeCounts[ggmlType] ?: 0) + 1
        }

        val hasLesLayout = "les.moe.layout" in lesKeys
        val hasPrismHadamard = prismKeys.any { it.startsWith("prism.hadamard.") }
        val unsupported = tensorTypeCounts.filterKeys { it !in SUPPORTED_GGML_TYPES }

        val compatibility: GgufCompatibility
        var failureReason: String? = null
        var requiredBackend: String? = null

        if (unsupported.isNotEmpty() || hasPrismHadamard) {
            compatibility = GgufCompatibility.INCOMPATIBLE_FORMAT
            val isPrism = hasPrismHadamard || PRISM_PTQ1_0_TYPE_ID in unsupported
            if (isPrism) {
                requiredBackend = "Prism / BONSAI-001 (1-bit/ternary PTQ1_0 + Hadamard backend)"
                failureReason = "Model requires Prism quant/Hadamard kernels not supported by llama.cpp-omni@eefebf4e399a"
            } else {
                requiredBackend = "Unsupported ggml_type for llama.cpp-omni@eefebf4e399a"
                failureReason = "Unsupported tensor type(s): ${unsupported.keys.sorted().joinToString(", ")}"
            }
        } else if (hasLesLayout) {
            compatibility = GgufCompatibility.COMPATIBLE_LES
        } else {
            compatibility = GgufCompatibility.COMPATIBLE_STANDARD
        }

        return GgufInspectionResult(
            compatibility = compatibility,
            displayName = displayName,
            fileSizeBytes = fileSizeBytes,
            inspectionTimeMs = elapsedMsSince(t0Ns),
            magic = magicStr,
            version = version,
            tensorCount = tensorCount,
            kvCount = kvCount,
            architecture = architecture,
            modelName = modelName,
            sizeLabel = sizeLabel,
            fileType = fileType,
            blockCount = blockCount,
            contextLength = contextLength,
            expertCount = expertCount,
            expertUsedCount = expertUsedCount,
            lesKeys = lesKeys,
            hasLesLayout = hasLesLayout,
            prismKeys = prismKeys,
            hasPrismHadamard = hasPrismHadamard,
            tensorTypeCounts = tensorTypeCounts,
            unsupportedTensorTypes = unsupported,
            failureReason = failureReason,
            requiredBackend = requiredBackend,
        )
    }

    private fun isIntegerType(valueType: Int): Boolean = when (valueType) {
        GGUF_TYPE_UINT8, GGUF_TYPE_INT8,
        GGUF_TYPE_UINT16, GGUF_TYPE_INT16,
        GGUF_TYPE_UINT32, GGUF_TYPE_INT32,
        GGUF_TYPE_UINT64, GGUF_TYPE_INT64 -> true
        else -> false
    }

    private fun readIntegerAsInt(reader: BinaryReader, valueType: Int): Int? = when (valueType) {
        GGUF_TYPE_UINT8 -> reader.readByteUnsigned()
        GGUF_TYPE_INT8 -> reader.readByteSigned().toInt()
        GGUF_TYPE_UINT16 -> reader.readShortLEUnsigned()
        GGUF_TYPE_INT16 -> reader.readShortLESigned().toInt()
        GGUF_TYPE_UINT32 -> reader.readIntLE()
        GGUF_TYPE_INT32 -> reader.readIntLE()
        GGUF_TYPE_UINT64, GGUF_TYPE_INT64 -> {
            val v = reader.readLongLE()
            if (v in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) v.toInt() else null
        }
        else -> null
    }

    private fun scalarByteSize(valueType: Int): Long = when (valueType) {
        GGUF_TYPE_UINT8, GGUF_TYPE_INT8, GGUF_TYPE_BOOL -> 1L
        GGUF_TYPE_UINT16, GGUF_TYPE_INT16 -> 2L
        GGUF_TYPE_UINT32, GGUF_TYPE_INT32, GGUF_TYPE_FLOAT32 -> 4L
        GGUF_TYPE_UINT64, GGUF_TYPE_INT64, GGUF_TYPE_FLOAT64 -> 8L
        else -> -1L
    }

    private fun skipValue(reader: BinaryReader, valueType: Int, depth: Int, fileSizeBytes: Long?) {
        if (depth > MAX_ARRAY_DEPTH) {
            throw IllegalArgumentException("GGUF metadata array nesting too deep")
        }
        val fixed = scalarByteSize(valueType)
        if (fixed > 0L) {
            reader.skipFully(fixed)
            return
        }
        when (valueType) {
            GGUF_TYPE_STRING -> {
                val len = reader.readLongLE()
                validateSkipLen(len, fileSizeBytes, "metadata string")
                reader.skipFully(len)
            }
            GGUF_TYPE_ARRAY -> {
                val elemType = reader.readIntLE()
                val arrLen = reader.readLongLE()
                if (arrLen < 0L || arrLen > MAX_SANE_ARRAY_LEN) {
                    throw IllegalArgumentException("Corrupt GGUF array length ($arrLen)")
                }
                val elemSize = scalarByteSize(elemType)
                if (elemSize > 0L) {
                    val total = safeMultiply(arrLen, elemSize)
                    validateSkipLen(total, fileSizeBytes, "metadata scalar array")
                    reader.skipFully(total)
                } else if (elemType == GGUF_TYPE_STRING) {
                    for (j in 0L until arrLen) {
                        val sLen = reader.readLongLE()
                        validateSkipLen(sLen, fileSizeBytes, "metadata string array element")
                        reader.skipFully(sLen)
                    }
                } else if (elemType == GGUF_TYPE_ARRAY) {
                    for (j in 0L until arrLen) {
                        skipValue(reader, elemType, depth + 1, fileSizeBytes)
                    }
                } else {
                    throw IllegalArgumentException("Unknown GGUF array element type ($elemType)")
                }
            }
            else -> throw IllegalArgumentException("Unknown GGUF metadata value type ($valueType)")
        }
    }

    private fun safeMultiply(a: Long, b: Long): Long {
        if (a > 0L && b > MAX_SANE_SKIP_BYTES / a) {
            throw IllegalArgumentException("GGUF array byte size overflow ($a * $b)")
        }
        return a * b
    }

    private fun validateSkipLen(len: Long, fileSizeBytes: Long?, label: String) {
        val maxAllowed = if (fileSizeBytes != null && fileSizeBytes > 0L) {
            minOf(fileSizeBytes, MAX_SANE_SKIP_BYTES)
        } else {
            MAX_SANE_SKIP_BYTES
        }
        if (len < 0L || len > maxAllowed) {
            throw IllegalArgumentException("Corrupt $label length ($len)")
        }
    }

    private fun elapsedMsSince(t0Ns: Long): Long =
        ((System.nanoTime() - t0Ns) / 1_000_000L).coerceAtLeast(0L)

    private fun invalidResult(
        displayName: String?,
        fileSizeBytes: Long?,
        elapsedMs: Long,
        magic: String = "",
        version: Int = 0,
        tensorCount: Long = 0L,
        kvCount: Long = 0L,
        reason: String,
    ) = GgufInspectionResult(
        compatibility = GgufCompatibility.INCOMPATIBLE_FORMAT,
        displayName = displayName,
        fileSizeBytes = fileSizeBytes,
        inspectionTimeMs = elapsedMs,
        magic = magic,
        version = version,
        tensorCount = tensorCount,
        kvCount = kvCount,
        failureReason = reason,
    )

    private abstract class BinaryReader {
        private val scratch = ByteArray(8)
        private val keyBuf = ByteArray(MAX_SANE_KEY_BYTES.toInt())

        abstract fun readFully(dst: ByteArray, length: Int)
        abstract fun skipFully(bytes: Long)

        fun readByteUnsigned(): Int {
            readFully(scratch, 1)
            return scratch[0].toInt() and 0xFF
        }

        fun readByteSigned(): Byte {
            readFully(scratch, 1)
            return scratch[0]
        }

        fun readShortLEUnsigned(): Int {
            readFully(scratch, 2)
            return (scratch[0].toInt() and 0xFF) or ((scratch[1].toInt() and 0xFF) shl 8)
        }

        fun readShortLESigned(): Short = readShortLEUnsigned().toShort()

        fun readIntLE(): Int {
            readFully(scratch, 4)
            return (scratch[0].toInt() and 0xFF) or
                ((scratch[1].toInt() and 0xFF) shl 8) or
                ((scratch[2].toInt() and 0xFF) shl 16) or
                ((scratch[3].toInt() and 0xFF) shl 24)
        }

        fun readLongLE(): Long {
            readFully(scratch, 8)
            var v = 0L
            for (i in 0 until 8) {
                v = v or ((scratch[i].toLong() and 0xFFL) shl (8 * i))
            }
            return v
        }

        fun readKeyString(): String {
            val len = readLongLE()
            if (len < 0L || len > MAX_SANE_KEY_BYTES) {
                throw IllegalArgumentException("Corrupt GGUF metadata key length ($len)")
            }
            val n = len.toInt()
            readFully(keyBuf, n)
            return String(keyBuf, 0, n, Charsets.UTF_8)
        }

        fun readCapturedString(): String {
            val len = readLongLE()
            if (len < 0L || len > MAX_SANE_STRING_CAPTURE_BYTES) {
                throw IllegalArgumentException("Corrupt GGUF metadata string length ($len)")
            }
            val buf = ByteArray(len.toInt())
            readFully(buf, buf.size)
            return String(buf, Charsets.UTF_8)
        }
    }

    /**
     * Explicit-offset buffered reader over [FileChannel] (`pread`), leaving the underlying
     * file descriptor offset completely untouched and enabling O(1) skips over large arrays.
     */
    private class ChannelBinaryReader(
        private val channel: FileChannel,
        private val knownSize: Long?,
    ) : BinaryReader() {
        private val buf = ByteArray(READER_BUFFER_BYTES)
        private val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        private var bufPos = 0
        private var bufLimit = 0
        private var filePos = 0L

        private fun refill(): Boolean {
            bb.clear()
            val n = channel.read(bb, filePos)
            if (n <= 0) {
                bufPos = 0
                bufLimit = 0
                return false
            }
            filePos += n
            bufPos = 0
            bufLimit = n
            return true
        }

        override fun readFully(dst: ByteArray, length: Int) {
            var off = 0
            while (off < length) {
                val avail = bufLimit - bufPos
                if (avail <= 0) {
                    if (!refill()) throw EOFException("Truncated GGUF header (unexpected EOF)")
                    continue
                }
                val take = minOf(avail, length - off)
                System.arraycopy(buf, bufPos, dst, off, take)
                bufPos += take
                off += take
            }
        }

        override fun skipFully(bytes: Long) {
            if (bytes <= 0L) return
            val avail = (bufLimit - bufPos).toLong()
            if (bytes <= avail) {
                bufPos += bytes.toInt()
                return
            }
            val remaining = bytes - avail
            val targetPos = filePos + remaining
            if (knownSize != null && targetPos > knownSize) {
                throw EOFException("Truncated GGUF header (skip past EOF: $targetPos > $knownSize)")
            }
            filePos = targetPos
            bufPos = 0
            bufLimit = 0
        }
    }

    private class StreamBinaryReader(private val input: BufferedInputStream) : BinaryReader() {
        private val skipScratch = ByteArray(4096)

        override fun readFully(dst: ByteArray, length: Int) {
            var off = 0
            while (off < length) {
                val n = input.read(dst, off, length - off)
                if (n < 0) throw EOFException("Truncated GGUF header (unexpected EOF)")
                off += n
            }
        }

        override fun skipFully(bytes: Long) {
            var remaining = bytes
            while (remaining > 0L) {
                val skipped = input.skip(remaining)
                if (skipped > 0L) {
                    remaining -= skipped
                } else {
                    val toRead = minOf(remaining, skipScratch.size.toLong()).toInt()
                    val n = input.read(skipScratch, 0, toRead)
                    if (n < 0) throw EOFException("Truncated GGUF header (unexpected EOF while skipping)")
                    remaining -= n
                }
            }
        }
    }
}
