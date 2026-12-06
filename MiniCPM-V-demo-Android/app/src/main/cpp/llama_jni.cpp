#include <android/log.h>
#include <jni.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <cerrno>
#include <climits>
#include <fstream>
#include <memory>
#include <mutex>
#include <sys/stat.h>
#include <iomanip>
#include <cmath>
#include <exception>
#include <string>
#include <string_view>
#include <unistd.h>
#include <vector>
#if defined(__ANDROID__)
#include <dlfcn.h>
#include <sched.h>
#endif
#if defined(_OPENMP)
#include <omp.h>
#endif

#include "logging.h"
#include "chat.h"
#include "common.h"
#include "llama.h"
#include "sampling.h"
#include "mtmd.h"
#include "mtmd-helper.h"
#include "ggml-backend.h"
#include "ggml-cpu.h"
#include "qnn_vit.h"
#include "token_batch.h"

template<class T>
static std::string join(const std::vector<T> &values, const std::string &delim) {
    std::ostringstream str;
    for (size_t i = 0; i < values.size(); i++) {
        str << values[i];
        if (i < values.size() - 1) { str << delim; }
    }
    return str.str();
}

// Inference parameters mirror the iOS demo defaults (MTMDParams.swift / mtmd-ios.cpp):
//   nThreads=4, nCtx=4096 (8192 for MiniCPM-V-4.6 to fit video frames),
//   nBatch=2048, temperature=0.7, top_k=0, top_p=1.0, penalty_repeat=1.0,
//   nPredict=100. Keeping Android in lockstep avoids per-platform
//   divergence in generation quality and prefill latency.
constexpr int   N_THREADS               = 4;

constexpr int   DEFAULT_CONTEXT_SIZE    = 4096;
// MiniCPM-V-4.6 video understanding feeds up to 64 frames * ~64 visual
// tokens each into the KV cache; 4096 is not enough.  iOS demo
// (MBHomeViewController+LoadModel.swift) bumps n_ctx to 8192 only on
// V-4.6 load so older / non-vision models keep the cheaper 4096 budget.
constexpr int   V46_CONTEXT_SIZE        = 8192;
constexpr int   OVERFLOW_HEADROOM       = 4;
constexpr int   BATCH_SIZE              = 2048;
// Aligned with the model's generation_config.json (do_sample=true,
// temperature=0.7, top_k=0, top_p=1.0, repetition_penalty=1.0). top_k=0 and
// top_p=1.0 effectively disable those filters, so sampling is pure
// temperature-only as the model card recommends.
constexpr float DEFAULT_SAMPLER_TEMP    = 0.7f;

using ModelOwner = std::unique_ptr<llama_model, decltype(&llama_model_free)>;
using ContextOwner = std::unique_ptr<llama_context, decltype(&llama_free)>;
using SamplerOwner = std::unique_ptr<common_sampler, decltype(&common_sampler_free)>;
using VisionOwner = std::unique_ptr<mtmd_context, decltype(&mtmd_free)>;

struct DecoderResources {
    ContextOwner context{nullptr, llama_free};
    std::unique_ptr<TokenBatch> batch;
    common_chat_templates_ptr templates;
    SamplerOwner sampler{nullptr, common_sampler_free};
};

static std::unique_ptr<FILE, decltype(&fclose)> g_model_file{nullptr, fclose};
static ModelOwner g_model{nullptr, llama_model_free};
static VisionOwner g_vision{nullptr, mtmd_free};
static std::unique_ptr<DecoderResources> g_decoder;

static llama_context *context() { return g_decoder->context.get(); }
static llama_batch &batch() { return g_decoder->batch->view(); }

static void release_model_resources();

enum class DecodeStatus : jint { Running, Completed, Length, Failed };
static DecodeStatus g_decode_status = DecodeStatus::Failed;
static int g_prompt_tokens = -1;
static int g_completion_tokens = 0;
static std::atomic_bool g_abort_requested{false};

#if defined(MINICPM_RUNTIME_LAB)
static std::atomic_int g_lab_fault{0};

static bool take_lab_fault(int code) {
    return g_lab_fault.compare_exchange_strong(code, 0);
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_armLabFaultNative(JNIEnv *, jobject, jint code) {
    g_lab_fault.store(code);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_labResourceFlagsNative(JNIEnv *, jobject) {
    return (g_model ? 1 : 0) | (g_vision ? 2 : 0) | (g_decoder ? 4 : 0) | (g_model_file ? 8 : 0);
}
#endif

class UtfChars {
public:
    UtfChars(JNIEnv *env, jstring value)
        : env_(env), value_(value), chars_(value ? env->GetStringUTFChars(value, nullptr) : nullptr) {}
    ~UtfChars() { if (chars_) env_->ReleaseStringUTFChars(value_, chars_); }
    UtfChars(const UtfChars &) = delete;
    UtfChars &operator=(const UtfChars &) = delete;
    const char *get() const { return chars_; }
private:
    JNIEnv *env_;
    jstring value_;
    const char *chars_;
};

// MiniCPM-V family version of the loaded mmproj. 0 = not minicpmv / no mmproj.
// 5  = V-4.0
// 6  = o-4.0
// 100045 = o-4.5
// 46/460/461 = V-4.6 (instruct/thinking)
static int                                g_minicpmv_version = 0;
// Most recent slice cap requested by the upper layer.  Persists across
// loadMmproj calls so a user-chosen value survives e.g. an unload/reload
// of the model.  Initial fallback = 9 (MiniCPM-V's built-in upper bound)
// so anything that calls into native before Kotlin has had a chance to
// thread the user-preference value through gets the "high quality"
// default rather than the legacy "no slicing" one.  In practice every
// real call site uses LlamaEngine.loadMmproj(path, n) which passes the
// persisted preference, so this only matters for the very first
// setImageMaxSliceNumsNative call before mmproj is loaded.
static int                                g_image_max_slice_nums = 9;

// Effective n_ctx used to create context().  Set by prepare(); reads by
// the few stay-under-context guards scattered through this file.  Kept
// as a global rather than a llama_n_ctx() call so we don't depend on
// llama-side defaults when llama_context_default_params changes.
static int                                g_n_ctx = DEFAULT_CONTEXT_SIZE;

// OCR (model version 471) and user runtime overrides.
// Chat defaults: temp 0.7, top_k disabled (0), top_p disabled (1.0),
// min_p 0.05 (explicit, closing GLM-06), repeat_penalty 1.0, threads 4/4, ubatch = n_batch.
// Set from Kotlin before prepare() or live via applyLiveInferenceParamsNative().
static int                                g_override_n_ctx = 0;
static float                              g_sampler_temp = DEFAULT_SAMPLER_TEMP;
static int                                g_top_k = 0;
static float                              g_top_p = 1.0f;
static float                              g_min_p = 0.05f;
static float                              g_repeat_penalty = 1.0f;
static int                                g_sampler_seed = -1; // < 0 -> LLAMA_DEFAULT_SEED
static int                                g_n_threads = N_THREADS;
static int                                g_n_threads_batch = N_THREADS;
static int                                g_cpu_affinity_mode = 0; // 0 = default, 1 = big+prime
static int                                g_n_ubatch = BATCH_SIZE;
static int                                g_les_prefetch_depth = 0;

// Effective load-time metadata recorded on successful load() for getEffectiveConfigNative().
static int                                g_loaded_moe_slot_bank = 0;
static bool                               g_loaded_moe_predictor = false;
static bool                               g_loaded_use_extra_bufts = true;
static bool                               g_loaded_descriptor_backed = false;

// Real native buffer allocations captured from llama_model_load ("model buffer size").
static std::mutex                         g_load_log_mutex;
static std::atomic_bool                   g_capturing_load_logs{false};
static std::vector<std::string>           g_loaded_buffers;
#if defined(MINICPM_RUNTIME_LAB)
static bool g_lab_request_direct_io = false;
static int g_lab_kv_flash_profile = 0; // default, F16+flash, Q8_0+flash, F16 without flash
static bool g_lab_prewarm = false;
static std::string g_lab_model_io;
static std::string g_lab_kv_receipt;
static std::string g_lab_flash_receipt;
static std::string g_lab_les_receipt;
#endif

// Verified OS CPU affinity state (queried via sched_getaffinity on Android).
static bool                               g_cpu_affinity_applied = false;
static std::string                        g_cpu_affinity_mask_str = "default";
static std::string                        g_cpu_backend_library;
static std::string                        g_cpu_perf_cores_str = "";

static std::string format_cpu_list(const std::vector<int> &cpus) {
    if (cpus.empty()) return "";
    std::ostringstream oss;
    size_t i = 0;
    while (i < cpus.size()) {
        const int start = cpus[i];
        int end = start;
        while (i + 1 < cpus.size() && cpus[i + 1] == end + 1) {
            ++i;
            end = cpus[i];
        }
        if (oss.tellp() > 0) oss << ",";
        if (start == end) oss << start;
        else oss << start << "-" << end;
        ++i;
    }
    return oss.str();
}

#if defined(__ANDROID__)
struct AffinityThread {
    pid_t tid = 0;
    cpu_set_t original{};
    int cpu = -1;
};

static constexpr int MAX_AFFINITY_THREADS = 8;
static std::array<AffinityThread, MAX_AFFINITY_THREADS> g_affinity_team{};

static void restore_cpu_affinity() {
    for (auto &worker : g_affinity_team) {
        if (!worker.tid) continue;
        char task_path[64];
        snprintf(task_path, sizeof(task_path), "/proc/self/task/%d", worker.tid);
        if (access(task_path, F_OK) == 0 &&
                sched_setaffinity(worker.tid, sizeof(worker.original), &worker.original) != 0) {
            LOGw("CPU affinity restore failed for tid=%d errno=%d", worker.tid, errno);
            continue;
        }
        worker = {};
    }
    g_cpu_affinity_applied = false;
}

static std::vector<int> performance_cores(const cpu_set_t &allowed) {
    std::vector<std::pair<int, long long>> frequencies;
    long long minimum = LLONG_MAX;
    const long count = sysconf(_SC_NPROCESSORS_CONF);
    for (int cpu = 0; cpu < count && cpu < CPU_SETSIZE; ++cpu) {
        const auto path = "/sys/devices/system/cpu/cpu" + std::to_string(cpu) + "/cpufreq/cpuinfo_max_freq";
        std::ifstream input(path);
        long long frequency = 0;
        if (input >> frequency && frequency > 0) {
            minimum = std::min(minimum, frequency);
            if (CPU_ISSET(cpu, &allowed)) frequencies.emplace_back(cpu, frequency);
        }
    }
    // Prefer the efficiency of the lower-frequency performance cores when
    // the team does not need the prime core. Break frequency ties by CPU ID.
    std::sort(frequencies.begin(), frequencies.end(), [](const auto &a, const auto &b) {
        return a.second != b.second ? a.second < b.second : a.first < b.first;
    });
    std::vector<int> cores;
    for (const auto &[cpu, frequency] : frequencies) {
        if (frequency > minimum) cores.push_back(cpu);
    }
    return cores;
}
#endif

static void apply_cpu_affinity(int mode, int n_threads_hint) {
#if defined(__ANDROID__)
    restore_cpu_affinity();
    cpu_set_t original;
    if (sched_getaffinity(0, sizeof(original), &original) != 0) {
        g_cpu_affinity_mask_str.clear();
        return;
    }
    const auto cores = mode == 1 ? performance_cores(original) : std::vector<int>{};
    g_cpu_perf_cores_str = format_cpu_list(cores);
    const int team_size = n_threads_hint;
    std::vector<int> observed;
#if defined(_OPENMP)
    const bool pending_restore = std::any_of(g_affinity_team.begin(), g_affinity_team.end(),
        [](const AffinityThread &worker) { return worker.tid != 0; });
    if (mode == 1 && !pending_restore && team_size >= 1 && team_size <= MAX_AFFINITY_THREADS &&
            static_cast<size_t>(team_size) <= cores.size()) {
        int actual_team_size = 0;
        int failures = 0;
        // OpenMP must create or wake the team with the master's original mask.
        // Each member saves its own mask before any member applies a new one.
        #pragma omp parallel num_threads(team_size) reduction(+:failures)
        {
            const int index = omp_get_thread_num();
            auto &worker = g_affinity_team[index];
            const pid_t tid = gettid();
            const bool captured = sched_getaffinity(0, sizeof(worker.original), &worker.original) == 0;
            #pragma omp master
            { actual_team_size = omp_get_num_threads(); }
            #pragma omp barrier
            cpu_set_t target{};
            CPU_SET(cores[index], &target);
            cpu_set_t actual{};
            if (!captured) {
                ++failures;
            } else {
                worker.tid = tid;
                if (!CPU_ISSET(cores[index], &worker.original) ||
                        sched_setaffinity(0, sizeof(target), &target) != 0 ||
                        sched_getaffinity(0, sizeof(actual), &actual) != 0 || !CPU_EQUAL(&target, &actual)) {
                    ++failures;
                } else {
                    worker.cpu = cores[index];
                }
            }
        }
        if (failures == 0 && actual_team_size == team_size) {
            observed.assign(cores.begin(), cores.begin() + team_size);
            g_cpu_affinity_applied = true;
        } else {
            restore_cpu_affinity();
            LOGw("CPU affinity unavailable: requested=%d observed=%d failures=%d", team_size, actual_team_size, failures);
        }
    }
#endif
    if (observed.empty()) {
        cpu_set_t actual{};
        if (sched_getaffinity(0, sizeof(actual), &actual) == 0) {
            for (int cpu = 0; cpu < CPU_SETSIZE; ++cpu) {
                if (CPU_ISSET(cpu, &actual)) observed.push_back(cpu);
            }
        }
    }
    g_cpu_affinity_mask_str = format_cpu_list(observed);
    LOGi("CPU affinity mode=%d team=%d applied=%d mask=%s", mode, team_size,
         (int) g_cpu_affinity_applied, g_cpu_affinity_mask_str.c_str());
#else
    (void) n_threads_hint;
    g_cpu_affinity_applied = false;
    g_cpu_affinity_mask_str = (mode == 1) ? "host_noop" : "default";
#endif
}

static void minicpm_llama_log_callback(enum ggml_log_level level, const char *text, void *user) try {
    minicpm_android_log_callback(level, text, user);
#if defined(MINICPM_RUNTIME_LAB)
    if (text) {
        const std::string_view log(text);
        const bool io = log.find("(mmap = ") != log.npos && log.find(", direct_io = ") != log.npos;
        const bool flash = log.find("flash_attn    = ") != log.npos;
        const bool kv = log.find("K (") != log.npos && log.find(", V (") != log.npos;
        const bool les = log.find("init pack=") != log.npos && log.find("io_threads=") != log.npos;
        if (io || flash || kv || les) {
            std::lock_guard<std::mutex> lock(g_load_log_mutex);
            const auto line = log.substr(0, log.find('\n'));
            if (io) g_lab_model_io = line;
            if (flash) g_lab_flash_receipt = line;
            if (kv) g_lab_kv_receipt = line;
            if (les) g_lab_les_receipt = line;
        }
    }
#endif
    if (text && g_capturing_load_logs.load(std::memory_order_relaxed)) {
        std::string line(text);
        if (line.find("model buffer size") != std::string::npos) {
            while (!line.empty() && (line.back() == '\n' || line.back() == '\r')) line.pop_back();
            const auto colon = line.find(':');
            std::string trimmed = (colon != std::string::npos) ? line.substr(colon + 1) : line;
            size_t first = trimmed.find_first_not_of(' ');
            if (first != std::string::npos) trimmed = trimmed.substr(first);
            std::lock_guard<std::mutex> lock(g_load_log_mutex);
            if (g_loaded_buffers.size() < 8) {
                g_loaded_buffers.push_back(std::move(trimmed));
            }
        }
    }
} catch (...) {
    // The log callback crosses C interfaces.
}

static std::string loaded_buffer_summary() {
    std::lock_guard<std::mutex> lock(g_load_log_mutex);
    return join(g_loaded_buffers, "; ");
}

// Version 471 defers the image into the user turn. Bytes live here until
// processUserPrompt tokenizes `<__media__>` inside <|im_start|>user.
static std::vector<uint8_t>               g_pending_image_bytes;

// MiniCPM5 / V-4.6 thinking toggle. Default off so the first reply is
// not a long <think> dump.
static bool                               g_enable_thinking = false;

static void apply_minicpm5_thinking_suffix(std::string &prompt) {
    static const char kAss[] = "<|im_start|>assistant\n";
    static const char kOpen[] = "<think>\n";
    static const char kClosed[] = "<think>\n\n</think>\n\n";
    const size_t assLen = sizeof(kAss) - 1;
    const auto pos = prompt.rfind(kAss);
    if (pos != std::string::npos) {
        const std::string rest = prompt.substr(pos + assLen);
        if (rest.empty() || rest == kOpen || rest == kClosed) {
            prompt.resize(pos);
        }
    }
    prompt += kAss;
    prompt += g_enable_thinking ? kOpen : kClosed;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_init(JNIEnv *env, jobject /*unused*/, jstring nativeLibDir) try {
    llama_log_set(minicpm_llama_log_callback, nullptr);
    // Route mtmd logs (per-slice encode timing, image decode batch sizes) to logcat.
    mtmd_helper_log_set(minicpm_android_log_callback, nullptr);

    // Android links a CPU backend through its SONAME. Do not scan sibling CPU
    // variants when this backend is already registered.
    if (ggml_backend_reg_count() == 0) {
        const UtfChars path(env, nativeLibDir);
        if (!path.get()) return 1;
        ggml_backend_load_all_from_path(path.get());
    }
    if (ggml_backend_dev_count() == 0) return 1;

#if defined(__ANDROID__)
    Dl_info origin{};
    if (dladdr(reinterpret_cast<const void *>(&ggml_backend_cpu_reg), &origin) && origin.dli_fname) {
        g_cpu_backend_library = origin.dli_fname;
        const auto slash = g_cpu_backend_library.find_last_of('/');
        if (slash != std::string::npos) g_cpu_backend_library.erase(0, slash + 1);
        LOGi("CPU registry symbol resolves to %s", g_cpu_backend_library.c_str());
    }
#endif

    LOGi("%s: Backend count: %zu", __func__, ggml_backend_reg_count());
    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        LOGi("%s: device[%zu] %s type=%d", __func__, i,
             ggml_backend_dev_name(dev), (int) ggml_backend_dev_type(dev));
    }

    llama_backend_init();
    LOGi("Backend initiated; Log handler set.");
    return 0;
} catch (...) {
    LOGe("%s: native backend initialization failed", __func__);
    return 1;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_load(JNIEnv *env, jobject, jstring jmodel_path,
        jint jmoe_slot_bank, jboolean jmoe_expert_predictor, jboolean jno_extra_bufts, jint descriptor) try {
    release_model_resources();
    llama_model_params model_params = llama_model_default_params();
#if defined(MINICPM_RUNTIME_LAB)
    if (g_lab_request_direct_io && descriptor >= 0) return 1;
    model_params.use_direct_io = g_lab_request_direct_io;
#endif
    // Language model stays on CPU. main_gpu < 0 with split NONE drops the GPU
    // from this model's device list, so decode is not split across Vulkan.
    // The vision encoder still picks the GPU on its own.
    model_params.n_gpu_layers = 0;
    model_params.split_mode = LLAMA_SPLIT_MODE_NONE;
    model_params.main_gpu = -1;
    // LES: non-zero streams experts into slots; zero maps the packed file.
    model_params.moe_slot_bank = (int32_t) jmoe_slot_bank;
    // Expert predictor only applies when streaming via slot bank (llama.h:328).
    model_params.moe_expert_predictor = (model_params.moe_slot_bank > 0) && (bool) jmoe_expert_predictor;
    // Repack rearranges bytes. An LES carrier is a strided view, so either
    // path has to skip the extra buffer. Other models leave it on.
    if (model_params.moe_slot_bank > 0 || jno_extra_bufts) {
        model_params.use_extra_bufts = false;
    }
    LOGi("%s: n_gpu_layers=0 split=none main_gpu=-1 moe_slot_bank=%d moe_predictor=%d use_extra_bufts=%d",
         __func__, (int) model_params.moe_slot_bank, (int) model_params.moe_expert_predictor,
         (int) model_params.use_extra_bufts);

    {
        std::lock_guard<std::mutex> lock(g_load_log_mutex);
        g_loaded_buffers.clear();
    }
    struct LoadLogGuard {
        LoadLogGuard() { g_capturing_load_logs.store(true, std::memory_order_relaxed); }
        ~LoadLogGuard() { g_capturing_load_logs.store(false, std::memory_order_relaxed); }
    } capture_guard;

    if (descriptor >= 0) {
        // A FILE-backed model has no reopenable path for the expert slot bank.
        if (jmoe_slot_bank != 0) return 1;
        struct stat info{};
        if (fstat(descriptor, &info) != 0 || !S_ISREG(info.st_mode) || info.st_size <= 0) return 1;
        const int dup_fd = dup(descriptor);
        if (dup_fd < 0) return 1;
        std::unique_ptr<FILE, decltype(&fclose)> file(fdopen(dup_fd, "rb"), fclose);
        if (!file) {
            close(dup_fd);
            return 1;
        }
        if (fseeko(file.get(), 0, SEEK_SET) != 0) return 1;
        g_model.reset(llama_model_load_from_file_ptr(file.get(), model_params));
        if (!g_model) return 2;
        g_model_file = std::move(file);
        g_loaded_moe_slot_bank = model_params.moe_slot_bank;
        g_loaded_moe_predictor = model_params.moe_expert_predictor;
        g_loaded_use_extra_bufts = model_params.use_extra_bufts;
        g_loaded_descriptor_backed = true;
        return 0;
    }
    const UtfChars model_path(env, jmodel_path);
    if (!model_path.get()) return 1;
    g_model.reset(llama_model_load_from_file(model_path.get(), model_params));
    if (!g_model) return 2;
    g_loaded_moe_slot_bank = model_params.moe_slot_bank;
    g_loaded_moe_predictor = model_params.moe_expert_predictor;
    g_loaded_use_extra_bufts = model_params.use_extra_bufts;
    g_loaded_descriptor_backed = false;
    return 0;
} catch (...) {
    LOGe("%s: native model load failed", __func__);
    return 2;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_loadMmproj(JNIEnv *env, jobject,
                                                        jstring jmmproj_path,
                                                        jint jimage_max_slice_nums) try {
    if (!g_model || g_decoder) {
        LOGe("%s: Base model must be loaded first!", __func__);
        return 1;
    }

    const UtfChars mmproj_path(env, jmmproj_path);
    if (!mmproj_path.get()) return 1;

    mtmd_context_params mparams = mtmd_context_params_default();
    bool use_gpu = false;
    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        const auto type = ggml_backend_dev_type(ggml_backend_dev_get(i));
        if (type == GGML_BACKEND_DEVICE_TYPE_GPU || type == GGML_BACKEND_DEVICE_TYPE_IGPU) {
            use_gpu = true;
        }
    }
    mparams.use_gpu = use_gpu;
    mparams.print_timings = false;
    LOGi("%s: vision use_gpu=%d, llm graph stays on CPU", __func__, (int) use_gpu);

    g_image_max_slice_nums       = (jint) jimage_max_slice_nums;
    mparams.image_max_slice_nums = g_image_max_slice_nums;

    mparams.n_threads = N_THREADS;

    VisionOwner vision(mtmd_init_from_file(mmproj_path.get(), g_model.get(), mparams), mtmd_free);
    if (!vision) {
        LOGe("%s: Failed to load mmproj model!", __func__);
        return 2;
    }

    // mtmd_get_minicpmv_version() was a fork-only API that lived in the
    // demo-private mtmd-ios.h.  Upstream master mtmd does not expose the
    // mmproj's MiniCPM-V family version.  The Kotlin layer now sets
    // g_minicpmv_version explicitly via setMinicpmvVersionNative() based
    // on the selected ModelInfo id (4.6 -> 46).  See iOS opt-r1's
    // MBHomeViewController+LoadModel.swift for the symmetric move.

    g_vision = std::move(vision);
    LOGi("%s: mmproj model loaded successfully! Vision: %s, slice-cap: %d (applied)",
         __func__,
         mtmd_support_vision(g_vision.get()) ? "yes" : "no",
         g_image_max_slice_nums);
    return 0;
} catch (...) {
    LOGe("%s: native projector load failed", __func__);
    return 2;
}

// Returns the MiniCPM-V family version of the currently loaded mmproj
// (0 if no mmproj is loaded).  Backed by [setMinicpmvVersionNative]: the
// Kotlin layer infers the version from the selected ModelInfo id (4.6 ->
// 46) and pushes it down after loadMmproj.  Replaces the legacy
// mtmd_get_minicpmv_version() introspection that the fork mtmd-ios.h used
// to expose but upstream master mtmd removed.
extern "C"
JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_getMinicpmvVersionNative(JNIEnv * /*env*/, jobject) {
    return (jint) g_minicpmv_version;
}

// Kotlin-driven setter for the mmproj version (see comment on
// getMinicpmvVersionNative).  Affects prepare()'s n_ctx selection and
// the assistant-turn prefix logic; should be called immediately after
// loadMmproj() succeeds.  Passing 0 disables both branches.
extern "C"
JNIEXPORT void JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_setMinicpmvVersionNative(JNIEnv * /*env*/,
                                                                      jobject,
                                                                      jint jversion) {
    g_minicpmv_version = (int) jversion;
    LOGi("%s: minicpmv_version set to %d", __func__, g_minicpmv_version);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_setImageMaxSliceNumsNative(JNIEnv * /*env*/,
                                                                        jobject,
                                                                        jint jn) {
    g_image_max_slice_nums = (int) jn;
    if (g_vision.get()) {
        mtmd_set_image_max_slice_nums(g_vision.get(), g_image_max_slice_nums);
        LOGi("%s: image_max_slice_nums set to %d (applied)", __func__, g_image_max_slice_nums);
    } else {
        LOGi("%s: image_max_slice_nums set to %d (stored)", __func__, g_image_max_slice_nums);
    }
}

extern "C"
JNIEXPORT void JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_setEnableThinkingNative(JNIEnv * /*env*/,
                                                                     jobject,
                                                                     jboolean jenable) {
    g_enable_thinking = (bool) jenable;
    LOGi("%s: enable_thinking=%d", __func__, (int) g_enable_thinking);
}

static llama_context *init_context(llama_model *model, const int n_ctx = DEFAULT_CONTEXT_SIZE) {
    if (!model) {
        LOGe("%s: model cannot be null", __func__);
        return nullptr;
    }

    const int threads = std::max(1, std::min(g_n_threads, 8));
    const int threads_batch = std::max(1, std::min(g_n_threads_batch, 8));
    LOGi("%s: Using %d/%d threads (decode/batch), affinity=%d, n_ctx=%d, n_ubatch=%d",
         __func__, threads, threads_batch, g_cpu_affinity_mode, n_ctx, g_n_ubatch);

    llama_context_params ctx_params = llama_context_default_params();
    const int trained_context_size = llama_model_n_ctx_train(model);
    if (n_ctx > trained_context_size) {
        LOGw("%s: Model was trained with only %d context size! Requesting %d...",
             __func__, trained_context_size, n_ctx);
    }
    ctx_params.n_ctx = n_ctx;
    ctx_params.n_batch = BATCH_SIZE;
    ctx_params.n_ubatch = std::max(64, std::min(g_n_ubatch, BATCH_SIZE));
    ctx_params.n_threads = threads;
    ctx_params.n_threads_batch = threads_batch;
#if defined(MINICPM_RUNTIME_LAB)
    if (g_lab_kv_flash_profile != 0) {
        ctx_params.type_k = ctx_params.type_v =
            g_lab_kv_flash_profile == 2 ? GGML_TYPE_Q8_0 : GGML_TYPE_F16;
        ctx_params.flash_attn_type = g_lab_kv_flash_profile == 3
            ? LLAMA_FLASH_ATTN_TYPE_DISABLED : LLAMA_FLASH_ATTN_TYPE_ENABLED;
    }
#endif
    ctx_params.abort_callback = [](void *) { return g_abort_requested.load(); };
    apply_cpu_affinity(g_cpu_affinity_mode, std::max(threads, threads_batch));
    auto *context = llama_init_from_model(model, ctx_params);
    if (context == nullptr) {
        LOGe("%s: llama_new_context_with_model() returned null)", __func__);
    }
    return context;
}

static common_sampler *new_sampler(llama_model *model) {
    common_params_sampling sparams;
    sparams.temp = g_sampler_temp;
    sparams.top_k = g_top_k;
    sparams.top_p = g_top_p;
    sparams.min_p = g_min_p;
    sparams.penalty_repeat = g_repeat_penalty;
    if (g_sampler_seed >= 0) {
        sparams.seed = static_cast<uint32_t>(g_sampler_seed);
    }
    return common_sampler_init(model, sparams);
}

static int prepare_decoder(int n_ctx) {
    if (!g_model || g_decoder) return 1;
    auto resources = std::make_unique<DecoderResources>();
    resources->context.reset(init_context(g_model.get(), n_ctx));
    if (!resources->context) return 1;
    resources->batch = std::make_unique<TokenBatch>(BATCH_SIZE);
#if defined(MINICPM_RUNTIME_LAB)
    if (take_lab_fault(2)) return 90;
#endif
    resources->templates = common_chat_templates_init(g_model.get(), "");
    resources->sampler.reset(new_sampler(g_model.get()));
    if (!resources->templates || !resources->sampler) return 1;
    const int prefetch_depth = std::max(0, std::min(g_les_prefetch_depth, 16));
    llama_set_moe_lookahead_prefetch_depth(resources->context.get(), prefetch_depth);
    g_n_ctx = static_cast<int>(llama_n_ctx(resources->context.get()));
    if (g_n_ctx <= 0) g_n_ctx = n_ctx;
    g_decoder = std::move(resources);
    return 0;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_prepare(JNIEnv *, jobject) try {
    // MiniCPM-V-4.6 video understanding (up to 64 frames per turn) needs
    // a larger KV budget than the 4096 default; everything else stays at
    // 4096 to keep memory pressure low on older / non-vision models.
    // Matches the iOS demo's MTMDParams.nCtx = 8192 on V46MultiModel.
    const bool is_v46 = (g_minicpmv_version == 46) ||
                        (g_minicpmv_version == 460) ||
                        (g_minicpmv_version == 461);
    const int  n_ctx  = g_override_n_ctx > 0
                        ? g_override_n_ctx
                        : (is_v46 ? V46_CONTEXT_SIZE : DEFAULT_CONTEXT_SIZE);
    LOGi("%s: minicpmv_version=%d -> n_ctx=%d n_ubatch=%d threads=%d temp=%.3f top_k=%d top_p=%.3f min_p=%.3f rep=%.3f prefetch=%d",
         __func__, g_minicpmv_version, n_ctx, g_n_ubatch, g_n_threads,
         g_sampler_temp, g_top_k, g_top_p, g_min_p, g_repeat_penalty, g_les_prefetch_depth);

    const int result = prepare_decoder(n_ctx);
    if (result != 0) release_model_resources();
    return result;
} catch (...) {
    LOGe("%s: native decoder preparation failed", __func__);
    release_model_resources();
    return 1;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_setInferenceProfileNative(
        JNIEnv * /*env*/, jobject,
        jint jn_ctx, jfloat jtemp, jint jtop_k, jfloat jtop_p, jfloat jmin_p,
        jfloat jrepeat_penalty, jint jseed, jint jn_threads, jint jn_threads_batch,
        jint jcpu_affinity_mode, jint jn_ubatch, jint jprefetch_depth) {
    g_override_n_ctx = (int) jn_ctx;
    g_sampler_temp = jtemp;
    g_top_k = (int) jtop_k;
    g_top_p = jtop_p;
    g_min_p = jmin_p >= 0.0f ? jmin_p : 0.0f;
    g_repeat_penalty = jrepeat_penalty >= 1.0f ? jrepeat_penalty : 1.0f;
    g_sampler_seed = (int) jseed;
    g_n_threads = jn_threads > 0 ? std::max(1, std::min((int) jn_threads, 8)) : N_THREADS;
    g_n_threads_batch = jn_threads_batch > 0 ? std::max(1, std::min((int) jn_threads_batch, 8)) : g_n_threads;
    g_cpu_affinity_mode = ((int) jcpu_affinity_mode == 1) ? 1 : 0;
    g_n_ubatch = jn_ubatch > 0 ? std::max(64, std::min((int) jn_ubatch, BATCH_SIZE)) : BATCH_SIZE;
    g_les_prefetch_depth = std::max(0, std::min((int) jprefetch_depth, 16));
    LOGi("%s: n_ctx=%d temp=%.3f top_k=%d top_p=%.3f min_p=%.3f rep=%.3f seed=%d threads=%d/%d affinity=%d ubatch=%d prefetch=%d",
         __func__, g_override_n_ctx, g_sampler_temp, g_top_k, g_top_p, g_min_p,
         g_repeat_penalty, g_sampler_seed, g_n_threads, g_n_threads_batch,
         g_cpu_affinity_mode, g_n_ubatch, g_les_prefetch_depth);
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_applyLiveInferenceParamsNative(
        JNIEnv * /*env*/, jobject,
        jfloat jtemp, jint jtop_k, jfloat jtop_p, jfloat jmin_p,
        jfloat jrepeat_penalty, jint jseed, jint jn_threads, jint jn_threads_batch,
        jint jcpu_affinity_mode, jint jprefetch_depth) try {
    g_sampler_temp = jtemp;
    g_top_k = (int) jtop_k;
    g_top_p = jtop_p;
    g_min_p = jmin_p >= 0.0f ? jmin_p : 0.0f;
    g_repeat_penalty = jrepeat_penalty >= 1.0f ? jrepeat_penalty : 1.0f;
    g_sampler_seed = (int) jseed;
    g_n_threads = jn_threads > 0 ? std::max(1, std::min((int) jn_threads, 8)) : N_THREADS;
    g_n_threads_batch = jn_threads_batch > 0 ? std::max(1, std::min((int) jn_threads_batch, 8)) : g_n_threads;
    g_cpu_affinity_mode = ((int) jcpu_affinity_mode == 1) ? 1 : 0;
    g_les_prefetch_depth = std::max(0, std::min((int) jprefetch_depth, 16));
    if (!g_model || !g_decoder) {
        apply_cpu_affinity(g_cpu_affinity_mode, std::max(g_n_threads, g_n_threads_batch));
        return 0;
    }

    SamplerOwner replacement(new_sampler(g_model.get()), common_sampler_free);
    if (!replacement) return 2;
    g_decoder->sampler = std::move(replacement);
    llama_set_n_threads(context(), g_n_threads, g_n_threads_batch);
    apply_cpu_affinity(g_cpu_affinity_mode, std::max(g_n_threads, g_n_threads_batch));
    llama_set_moe_lookahead_prefetch_depth(context(), g_les_prefetch_depth);
    LOGi("%s: applied live temp=%.3f top_k=%d top_p=%.3f min_p=%.3f rep=%.3f seed=%d threads=%d/%d affinity=%d mask=%s prefetch=%d",
         __func__, g_sampler_temp, g_top_k, g_top_p, g_min_p, g_repeat_penalty, g_sampler_seed,
         g_n_threads, g_n_threads_batch, g_cpu_affinity_mode, g_cpu_affinity_mask_str.c_str(),
         g_les_prefetch_depth);
    return 0;
} catch (...) {
    LOGe("%s: live inference parameter update failed", __func__);
    return 2;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_systemInfo(JNIEnv *env, jobject /*unused*/) {
    return env->NewStringUTF(llama_print_system_info());
}

constexpr const char *ROLE_SYSTEM       = "system";
constexpr const char *ROLE_USER         = "user";
constexpr const char *ROLE_ASSISTANT    = "assistant";

static std::vector<common_chat_msg> chat_msgs;
static llama_pos system_prompt_position;
static llama_pos current_position;
static llama_pos generation_start_position;
static bool g_image_prefilled = false;
static bool g_vision_mode = false;

static void reset_long_term_states(const bool clear_kv_cache = true) {
    chat_msgs.clear();
    system_prompt_position = 0;
    current_position = 0;
    g_image_prefilled = false;
    g_vision_mode = false;
    g_pending_image_bytes.clear();

    if (clear_kv_cache && g_decoder)
        llama_memory_clear(llama_get_memory(context()), false);
}

// Mirror of iOS MBMtmd.mm prefill_text role="user":
// MiniCPM-V-4.6 (46/460/461) follows g_enable_thinking, same as MiniCPM5.
// v4.0 / v2.x use plain ChatML and have no thinking toggle.
static const char * assistant_turn_prefix() {
    switch (g_minicpmv_version) {
        case 46:
        case 460:
        case 461:
            return g_enable_thinking
                ? "<|im_start|>assistant\n<think>\n"
                : "<|im_start|>assistant\n<think>\n\n</think>\n\n";
        default:
            return "<|im_start|>assistant\n";
    }
}

static bool make_context_room(llama_pos tokens) {
    const int overflow = current_position + tokens - (g_n_ctx - OVERFLOW_HEADROOM);
    if (overflow <= 0) return true;
    const int available = current_position - system_prompt_position;
    const int n_discard = std::max(overflow, available / 2);
    if (n_discard > available) return false;
    auto memory = llama_get_memory(context());
    if (!memory || !llama_memory_can_shift(memory)) return false;
    if (!llama_memory_seq_rm(memory, 0, system_prompt_position, system_prompt_position + n_discard)) return false;
    llama_memory_seq_add(memory, 0, system_prompt_position + n_discard, current_position, -n_discard);
    current_position -= n_discard;
    return true;
}

static std::string chat_add_and_format(const std::string &role, const std::string &content) {
    common_chat_msg new_msg;
    new_msg.role = role;
    new_msg.content = content;
    auto formatted = common_chat_format_single(
            g_decoder->templates.get(), chat_msgs, new_msg, role == ROLE_USER, true);
    chat_msgs.push_back(new_msg);
    return formatted;
}

static std::string cached_token_chars;
static std::ostringstream assistant_ss;

static void reset_short_term_states() {
    cached_token_chars.clear();
    assistant_ss.str("");
    assistant_ss.clear();
}

static int decode_tokens_in_batches(
        llama_context *context,
        llama_batch &batch,
        const llama_tokens &tokens,
        const bool compute_last_logit = false) {
    LOGd("%s: Decode %d tokens starting at position %d", __func__, (int) tokens.size(), current_position);
    for (int i = 0; i < (int) tokens.size(); i += BATCH_SIZE) {
        const int cur_batch_size = std::min((int) tokens.size() - i, BATCH_SIZE);
        common_batch_clear(batch);
        LOGv("%s: Preparing a batch size of %d starting at: %d", __func__, cur_batch_size, i);

        if (!make_context_room(cur_batch_size)) return 3;

        for (int j = 0; j < cur_batch_size; j++) {
            const llama_token token_id = tokens[i + j];
            const llama_pos position = current_position + j;
            const bool want_logit = compute_last_logit && (i + j == tokens.size() - 1);
            common_batch_add(batch, token_id, position, {0}, want_logit);
        }

        const int decode_result = llama_decode(context, batch);
        if (decode_result) {
            LOGe("%s: llama_decode failed w/ %d", __func__, decode_result);
            return 1;
        }
        current_position += cur_batch_size;
    }
    return 0;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_processSystemPrompt(
        JNIEnv *env,
        jobject /*unused*/,
        jstring jsystem_prompt
) try {
    if (!g_decoder) return 1;
    reset_short_term_states();

    const UtfChars system_prompt(env, jsystem_prompt);
    if (!system_prompt.get()) return 1;
    std::string formatted_system_prompt(system_prompt.get());

    if (common_chat_templates_was_explicit(g_decoder->templates.get())) {
        formatted_system_prompt = chat_add_and_format(ROLE_SYSTEM, system_prompt.get());
    }

    if (g_vision.get()) {
        mtmd_input_text input_text;
        input_text.text = formatted_system_prompt.c_str();
        input_text.add_special = current_position == 0;
        input_text.parse_special = true;

        std::unique_ptr<mtmd_input_chunks, decltype(&mtmd_input_chunks_free)>
            chunks(mtmd_input_chunks_init(), mtmd_input_chunks_free);
    if (!chunks) return 2;
        int32_t res = mtmd_tokenize(g_vision.get(), chunks.get(), &input_text, nullptr, 0);
        if (res != 0) {
            LOGe("%s: mtmd_tokenize failed with code %d", __func__, res);
            return 2;
        }

        llama_pos new_n_past;
        if (mtmd_helper_eval_chunks(g_vision.get(), context(), chunks.get(),
                                    current_position, 0, BATCH_SIZE,
                                    true, &new_n_past)) {
            LOGe("%s: mtmd_helper_eval_chunks failed!", __func__);
            return 2;
        }

        current_position = new_n_past;
        generation_start_position = current_position;
    } else {
        const auto system_tokens = common_tokenize(context(), formatted_system_prompt,
                                                   current_position == 0, true);

        const int max_batch_size = g_n_ctx - OVERFLOW_HEADROOM;
        if ((int) system_tokens.size() > max_batch_size) {
            LOGe("%s: System prompt too long for context! %d tokens, max: %d",
                 __func__, (int) system_tokens.size(), max_batch_size);
            return 1;
        }

        if (decode_tokens_in_batches(context(), batch(), system_tokens, true)) {
            LOGe("%s: llama_decode() failed!", __func__);
            return 2;
        }

    }

    system_prompt_position = current_position;
    return 0;
} catch (...) {
    LOGe("%s: native system prefill failed", __func__);
    return 2;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_prefillImage(
        JNIEnv *env,
        jobject /*unused*/,
        jbyteArray jimage_data,
        jint jimage_size
) try {
    if (!g_decoder || !g_vision) {
        LOGe("%s: mmproj not loaded!", __func__);
        return 1;
    }

    if (!jimage_data || jimage_size <= 0 || jimage_size > env->GetArrayLength(jimage_data)) return 2;
    const auto return_bytes = [env, jimage_data](jbyte *bytes) {
        env->ReleaseByteArrayElements(jimage_data, bytes, JNI_ABORT);
    };
    const std::unique_ptr<jbyte, decltype(return_bytes)>
        data(env->GetByteArrayElements(jimage_data, nullptr), return_bytes);
    if (!data) {
        LOGe("%s: Failed to get image data from Java", __func__);
        return 2;
    }

    // OCR 1.0 (471): keep the bytes. The media marker has to sit inside the
    // user turn, which does not exist until processUserPrompt.
    if (g_minicpmv_version == 471) {
        g_pending_image_bytes.assign(
            reinterpret_cast<const uint8_t *>(data.get()),
            reinterpret_cast<const uint8_t *>(data.get()) + jimage_size);
        g_image_prefilled = true;
        LOGi("%s: stashed %d image bytes for chatml user turn", __func__, jimage_size);
        return 0;
    }

    std::unique_ptr<mtmd_bitmap, decltype(&mtmd_bitmap_free)> bitmap(
        mtmd_helper_bitmap_init_from_buf(g_vision.get(),
            reinterpret_cast<const unsigned char *>(data.get()), static_cast<size_t>(jimage_size)),
        mtmd_bitmap_free
    );


    if (!bitmap) {
        LOGe("%s: Failed to create bitmap from image buffer", __func__);
        return 3;
    }

    mtmd_input_text text;
    text.text = mtmd_default_marker();
    text.add_special = current_position == 0;
    text.parse_special = true;

    std::unique_ptr<mtmd_input_chunks, decltype(&mtmd_input_chunks_free)>
            chunks(mtmd_input_chunks_init(), mtmd_input_chunks_free);
    if (!chunks) return 2;
    const mtmd_bitmap * bitmaps_cptr[] = { bitmap.get() };
    int32_t res = mtmd_tokenize(g_vision.get(), chunks.get(), &text,
                                bitmaps_cptr, 1);


    if (res != 0) {
        LOGe("%s: mtmd_tokenize failed with code %d", __func__, res);
        return 4;
    }

    llama_pos new_n_past;
    if (mtmd_helper_eval_chunks(g_vision.get(), context(), chunks.get(),
                                current_position, 0, BATCH_SIZE,
                                false, &new_n_past)) {
        LOGe("%s: mtmd_helper_eval_chunks failed!", __func__);
        return 5;
    }

    current_position = new_n_past;
    g_image_prefilled = true;
    g_vision_mode = true;

    LOGi("%s: Image prefilled, current_position: %d", __func__, current_position);
    return 0;
} catch (...) {
    LOGe("%s: native image prefill failed", __func__);
    return 2;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_fullReset(JNIEnv *, jobject) try {
    if (!g_decoder) return 1;
    reset_long_term_states();
    reset_short_term_states();
    g_decoder.reset();
    return prepare_decoder(g_n_ctx);
} catch (...) {
    LOGe("%s: native decoder reset failed", __func__);
    return 1;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_nativeSetAbort(JNIEnv *, jobject, jboolean requested) {
    g_abort_requested.store(requested);
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_nativeTurnStats(JNIEnv *env, jobject) {
    const jint stats[] = {static_cast<jint>(g_decode_status), g_prompt_tokens,
                          g_completion_tokens, current_position};
    auto result = env->NewIntArray(4);
    if (result) env->SetIntArrayRegion(result, 0, 4, stats);
    return result;
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_nativePerfMetrics(JNIEnv *env, jobject) {
    jdouble metrics[4] = {0.0, 0.0, 0.0, 0.0};
    if (g_decoder) {
        const auto perf = llama_perf_context(context());
        metrics[0] = perf.t_p_eval_ms;
        metrics[1] = static_cast<jdouble>(perf.n_p_eval);
        metrics[2] = perf.t_eval_ms;
        metrics[3] = static_cast<jdouble>(perf.n_eval);
    }
    auto result = env->NewDoubleArray(4);
    if (result) env->SetDoubleArrayRegion(result, 0, 4, metrics);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_nativeDrain(JNIEnv *, jobject) {
    if (g_decoder) llama_synchronize(context());
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_getEffectiveConfigNative(JNIEnv *env, jobject) try {
    std::ostringstream out;
    const bool loaded = (g_model != nullptr) && (g_decoder != nullptr);
    out << "loaded=" << (loaded ? 1 : 0) << "\n";
    out << "descriptor_backed=" << (g_loaded_descriptor_backed ? 1 : 0) << "\n";
    out << "vision_loaded=" << (g_vision ? 1 : 0) << "\n";
    out << "moe_slot_bank=" << g_loaded_moe_slot_bank << "\n";
    out << "moe_predictor=" << (g_loaded_moe_predictor ? 1 : 0) << "\n";
    out << "use_extra_bufts=" << (g_loaded_use_extra_bufts ? 1 : 0) << "\n";
    const auto bufs = loaded_buffer_summary();
    if (!bufs.empty()) {
        out << "native_buffers=" << bufs << "\n";
    }
    out << "cpu_affinity_mode=" << (g_cpu_affinity_mode == 1 ? "big_prime" : "default") << "\n";
    out << "cpu_affinity_applied=" << (g_cpu_affinity_applied ? 1 : 0) << "\n";
    if (!g_cpu_backend_library.empty()) {
        out << "cpu_backend_library=" << g_cpu_backend_library << "\n";
    }
    if (!g_cpu_affinity_mask_str.empty()) {
        out << "cpu_affinity_mask=" << g_cpu_affinity_mask_str << "\n";
    }
    if (!g_cpu_perf_cores_str.empty()) {
        out << "cpu_perf_cores=" << g_cpu_perf_cores_str << "\n";
    }
#if defined(MINICPM_RUNTIME_LAB)
    {
        std::lock_guard<std::mutex> lock(g_load_log_mutex);
        if (!g_lab_model_io.empty()) out << "lab_model_io=" << g_lab_model_io << "\n";
        if (!g_lab_kv_receipt.empty()) out << "lab_kv_receipt=" << g_lab_kv_receipt << "\n";
        if (!g_lab_flash_receipt.empty()) out << "lab_flash_receipt=" << g_lab_flash_receipt << "\n";
        if (!g_lab_les_receipt.empty()) out << "lab_les_receipt=" << g_lab_les_receipt << "\n";
    }
#if defined(_OPENMP)
    out << "lab_omp_blocktime_ms=" << kmp_get_blocktime() << "\n";
    out << "lab_omp_library_mode=" << kmp_get_library() << "\n";
#endif
#endif
    out << "seed=" << g_sampler_seed << "\n";
    out << std::fixed << std::setprecision(4);
    out << "temp=" << g_sampler_temp << "\n";
    out << "top_k=" << g_top_k << "\n";
    out << "top_p=" << g_top_p << "\n";
    out << "min_p=" << g_min_p << "\n";
    out << "repeat_penalty=" << g_repeat_penalty << "\n";
    if (loaded) {
        char desc_buf[256] = {0};
        llama_model_desc(g_model.get(), desc_buf, sizeof(desc_buf));
        out << "model_desc=" << desc_buf << "\n";
        out << "model_size_bytes=" << llama_model_size(g_model.get()) << "\n";
        out << "n_ctx_train=" << llama_model_n_ctx_train(g_model.get()) << "\n";
        out << "n_ctx=" << llama_n_ctx(context()) << "\n";
        out << "n_batch=" << llama_n_batch(context()) << "\n";
        out << "n_ubatch=" << llama_n_ubatch(context()) << "\n";
        out << "n_threads=" << llama_n_threads(context()) << "\n";
        out << "n_threads_batch=" << llama_n_threads_batch(context()) << "\n";
        out << "les_prefetch_depth=" << llama_get_moe_lookahead_prefetch_depth(context()) << "\n";
        out << "kv_position=" << current_position << "\n";
    } else {
        out << "n_threads=" << g_n_threads << "\n";
        out << "n_threads_batch=" << g_n_threads_batch << "\n";
        out << "les_prefetch_depth=" << g_les_prefetch_depth << "\n";
    }
    return env->NewStringUTF(out.str().c_str());
} catch (...) {
    return env->NewStringUTF("loaded=0\n");
}

// Evaluates chunks exactly like mtmd_helper_eval_chunks(), except that an
// image chunk may be fed embeddings computed elsewhere -- the Hexagon NPU in
// our case. Anything unexpected (no embedding published, or a token count that
// does not match the chunk) silently falls back to the ggml encoder, so the
// NPU is always an optimisation and never a correctness dependency.
static int eval_chunks_with_npu(
        mtmd_context * ctx,
        llama_context * lctx,
        const mtmd_input_chunks * chunks,
        llama_pos n_past,
        int32_t n_batch,
        bool logits_last,
        llama_pos * new_n_past) {
    const size_t n_chunks = mtmd_input_chunks_size(chunks);
    if (n_chunks == 0) {
        *new_n_past = n_past;
        return 0;
    }

    for (size_t i = 0; i < n_chunks; ++i) {
        const bool chunk_logits_last = (i == n_chunks - 1) && logits_last;
        const mtmd_input_chunk * chunk = mtmd_input_chunks_get(chunks, i);

        int32_t res;
        if (mtmd_input_chunk_get_type(chunk) == MTMD_INPUT_CHUNK_TYPE_IMAGE) {
            // Drain unconditionally. A stale embedding left over from a
            // cancelled OCR run must never survive into the next turn, and the
            // only way to guarantee that is to consume it here no matter what
            // happens next.
            int n_tokens = 0;
            const float * embd = qnnvit::take_pending(&n_tokens);
            const int32_t want = (int32_t) mtmd_input_chunk_get_n_tokens(chunk);
            // Version 471 is MiniCPM-OCR 1.0, the only tower this binary was
            // built from. Other MiniCPM-V builds also produce 256 tokens for a
            // 448x448 input, so a token-count check alone would happily feed
            // one model's embedding to another and silently corrupt its output.
            const bool npu_matches_model = (g_minicpmv_version == 471);
            if (npu_matches_model && embd != nullptr && n_tokens == want) {
                LOGi("%s: image chunk fed from NPU (%d tokens)", __func__, n_tokens);
                // The OCR prompt always puts text after the image, so the
                // image chunk is never the one that needs logits.
                res = mtmd_helper_decode_image_chunk(ctx, lctx, chunk,
                        const_cast<float *>(embd), n_past, 0, n_batch, &n_past);
            } else {
                if (embd != nullptr) {
                    if (!npu_matches_model) {
                        LOGw("%s: dropping NPU embedding, minicpmv_version=%d is not the OCR tower",
                             __func__, g_minicpmv_version);
                    } else {
                        LOGw("%s: NPU embedding has %d tokens, chunk wants %d - using ggml",
                             __func__, n_tokens, want);
                    }
                }
                res = mtmd_helper_eval_chunk_single(ctx, lctx, chunk, n_past, 0,
                                                    n_batch, chunk_logits_last, &n_past);
            }
        } else {
            res = mtmd_helper_eval_chunk_single(ctx, lctx, chunk, n_past, 0,
                                                n_batch, chunk_logits_last, &n_past);
        }

        if (res != 0) {
            LOGe("%s: chunk %zu failed (%d)", __func__, i, res);
            return res;
        }
        *new_n_past = n_past;
    }
    return 0;
}

// OCR 1.0 / version 471. Image marker sits inside the user turn and the
// assistant header is an empty <think> block. Mirrors MBMtmd.mm prefill_text
// for is_chatml_image_deferred.
static int prefill_chatml_user_turn(const std::string & content) {
    const bool has_image = !g_pending_image_bytes.empty();
    std::string formatted = "<|im_start|>user\n";
    if (has_image) {
        formatted += std::string(mtmd_default_marker()) + "\n";
    }
    formatted += content;
    formatted += "<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n";
    LOGi("%s: chatml user turn image=%d chars=%zu", __func__, (int) has_image, formatted.size());

    std::unique_ptr<mtmd_bitmap, decltype(&mtmd_bitmap_free)> bitmap(nullptr, mtmd_bitmap_free);
    if (has_image) {
        bitmap.reset(mtmd_helper_bitmap_init_from_buf(
            g_vision.get(), g_pending_image_bytes.data(), g_pending_image_bytes.size()));
        g_pending_image_bytes.clear();
        if (!bitmap) {
            LOGe("%s: failed to decode stashed image", __func__);
            return 2;
        }
    }

    mtmd_input_text text;
    text.text = formatted.c_str();
    text.add_special = current_position == 0;
    text.parse_special = true;

    std::unique_ptr<mtmd_input_chunks, decltype(&mtmd_input_chunks_free)>
            chunks(mtmd_input_chunks_init(), mtmd_input_chunks_free);
    if (!chunks) return 2;
    const mtmd_bitmap * bitmaps_cptr[] = { bitmap.get() };
    const int32_t res = mtmd_tokenize(
        g_vision.get(), chunks.get(), &text,
        bitmap ? bitmaps_cptr : nullptr,
        bitmap ? 1 : 0);
    if (res != 0) {
        LOGe("%s: mtmd_tokenize failed %d", __func__, res);
        return 2;
    }

    llama_pos new_n_past = current_position;
    if (eval_chunks_with_npu(g_vision.get(), context(), chunks.get(),
                             current_position, BATCH_SIZE,
                             true, &new_n_past)) {
        LOGe("%s: eval_chunks_with_npu failed", __func__);
        return 2;
    }
    current_position = new_n_past;
    generation_start_position = current_position;
    g_image_prefilled = false;
    return 0;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_clearKvNative(JNIEnv *, jobject) {
    if (!g_decoder) return;
    reset_long_term_states();
    reset_short_term_states();
    common_sampler_reset(g_decoder->sampler.get());
    int unused = 0;
    qnnvit::take_pending(&unused);
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_processUserPrompt(
        JNIEnv *env,
        jobject /*unused*/,
        jstring juser_prompt
) try {
    if (!g_decoder) return 1;
    reset_short_term_states();
    llama_perf_context_reset(context());
    if (g_cpu_affinity_mode == 1) {
        apply_cpu_affinity(g_cpu_affinity_mode, std::max(g_n_threads, g_n_threads_batch));
    }
#if defined(MINICPM_RUNTIME_LAB)
    if (g_lab_prewarm) llama_moe_prewarm_experts(context());
#endif
    g_prompt_tokens = -1;
    g_completion_tokens = 0;
    g_decode_status = DecodeStatus::Running;
    const UtfChars user_prompt(env, juser_prompt);
    if (!user_prompt.get()) return 1;
    std::string content_for_format(user_prompt.get());
    if (content_for_format.empty()) content_for_format = " ";

    if (g_minicpmv_version == 471) {
        const int result = prefill_chatml_user_turn(content_for_format);
#if defined(MINICPM_RUNTIME_LAB)
        if (result == 0 && take_lab_fault(1)) return 90;
#endif
        return result;
    }

    std::string formatted_user_prompt;
    if (g_vision.get()) {
        // No default system prompt: aligned with iOS opt-r1's MBMtmd.mm.
        // An English-only "You are a helpful assistant." was observed to
        // bias MiniCPM-V into answering Chinese queries in English. The
        // reference Python pipeline (`AutoModel.chat(...)` /
        // `apply_chat_template`) does not inject one either when the
        // caller passes only a user message. If a system message is
        // required it must be added through processSystemPrompt()
        // *before* the first processUserPrompt() call.
        formatted_user_prompt += "<|im_start|>user\n" + content_for_format + "<|im_end|>\n";
        formatted_user_prompt += assistant_turn_prefix();

        common_chat_msg new_msg;
        new_msg.role = ROLE_USER;
        new_msg.content = content_for_format;
        chat_msgs.push_back(new_msg);

        LOGi("%s: Vision prefill (image=%s, minicpmv=%d)", __func__,
             g_image_prefilled ? "yes" : "no", g_minicpmv_version);

        g_image_prefilled = false;
    } else {
        const bool has_chat_template = common_chat_templates_was_explicit(g_decoder->templates.get());
        if (has_chat_template) {
            formatted_user_prompt = chat_add_and_format(ROLE_USER, content_for_format.c_str());
        } else {
            formatted_user_prompt = content_for_format;
        }
        apply_minicpm5_thinking_suffix(formatted_user_prompt);
    }

    if (formatted_user_prompt.size() >= 8 &&
        formatted_user_prompt.compare(formatted_user_prompt.size() - 8, 8, "<think>\n") == 0) {
        cached_token_chars = "<think>\n";
    }

    if (g_vision.get()) {
        mtmd_input_text text;
        text.text          = formatted_user_prompt.c_str();
        text.add_special   = current_position == 0;
        text.parse_special = true;

        std::unique_ptr<mtmd_input_chunks, decltype(&mtmd_input_chunks_free)>
            chunks(mtmd_input_chunks_init(), mtmd_input_chunks_free);
    if (!chunks) return 2;
        int32_t res = mtmd_tokenize(g_vision.get(), chunks.get(), &text, nullptr, 0);
        if (res != 0) {
            LOGe("%s: mtmd_tokenize failed with code %d", __func__, res);
            return 2;
        }

        llama_pos new_n_past;
        if (mtmd_helper_eval_chunks(g_vision.get(), context(), chunks.get(),
                                    current_position, 0, BATCH_SIZE,
                                    true, &new_n_past)) {
            LOGe("%s: mtmd_helper_eval_chunks failed!", __func__);
            return 2;
        }

        current_position = new_n_past;
        generation_start_position = current_position;
    } else {
        const auto user_tokens = common_tokenize(context(), formatted_user_prompt, current_position == 0, true);
        const int user_prompt_size = static_cast<int>(user_tokens.size());
        g_prompt_tokens = user_prompt_size;
        if (user_prompt_size >= g_n_ctx - OVERFLOW_HEADROOM) return 3;

        const int result = decode_tokens_in_batches(context(), batch(), user_tokens, true);
        if (result != 0) return result == 3 ? 3 : 2;
        generation_start_position = current_position;
    }

#if defined(MINICPM_RUNTIME_LAB)
    if (take_lab_fault(1)) return 90;
#endif
    return 0;
} catch (...) {
    LOGe("%s: native prefill failed", __func__);
    return 2;
}

static bool is_valid_utf8(const char *string) {
    if (!string) { return true; }

    const auto *bytes = (const unsigned char *) string;
    int num;

    while (*bytes != 0x00) {
        if ((*bytes & 0x80) == 0x00) {
            num = 1;
        } else if ((*bytes & 0xE0) == 0xC0) {
            num = 2;
        } else if ((*bytes & 0xF0) == 0xE0) {
            num = 3;
        } else if ((*bytes & 0xF8) == 0xF0) {
            num = 4;
        } else {
            return false;
        }

        bytes += 1;
        for (int i = 1; i < num; ++i) {
            if ((*bytes & 0xC0) != 0x80) {
                return false;
            }
            bytes += 1;
        }
    }
    return true;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_generateNextToken(
        JNIEnv *env,
        jobject /*unused*/,
        jint token_limit
) try {
    if (!g_decoder || g_abort_requested.load()) {
        g_decode_status = DecodeStatus::Failed;
        return nullptr;
    }
    if (g_completion_tokens >= token_limit) {
        g_decode_status = DecodeStatus::Length;
        return nullptr;
    }
    if (!make_context_room(1)) {
        g_decode_status = DecodeStatus::Length;
        return nullptr;
    }

    const auto new_token_id = common_sampler_sample(g_decoder->sampler.get(), context(), -1);
    common_sampler_accept(g_decoder->sampler.get(), new_token_id, true);

    const bool is_eog = llama_vocab_is_eog(llama_model_get_vocab(g_model.get()), new_token_id);

    common_batch_clear(batch());
    common_batch_add(batch(), new_token_id, current_position, {0}, true);
    if (llama_decode(context(), batch()) != 0) {
        LOGe("%s: llama_decode() failed for generated token", __func__);
        g_decode_status = DecodeStatus::Failed;
        return nullptr;
    }

    current_position++;

    if (is_eog) {
        g_decode_status = DecodeStatus::Completed;
        LOGd("id: %d,\tIS EOG!\nSTOP.", new_token_id);
        std::string assistant_content = assistant_ss.str();
        auto think_end = assistant_content.find("</think>");
        if (think_end != std::string::npos) {
            assistant_content = assistant_content.substr(think_end + 8);
            while (!assistant_content.empty() && assistant_content[0] == '\n') {
                assistant_content.erase(0, 1);
            }
        }
        // OCR prefills ChatML itself and never records the user turn.
        // The GGUF Jinja template then raises "No user query found" and
        // the uncaught C++ exception aborts the process. iOS just ends
        // the turn here, so version 471 does the same.
        if (g_minicpmv_version != 471) {
            try {
                chat_add_and_format(ROLE_ASSISTANT, assistant_content);
            } catch (const std::exception &e) {
                LOGe("%s: chat template failed, ending turn", __func__);
                g_decode_status = DecodeStatus::Failed;
            }
        }
        return nullptr;
    }

    ++g_completion_tokens;
    auto new_token_chars = common_token_to_piece(context(), new_token_id);
    cached_token_chars += new_token_chars;

    jstring result = nullptr;
    if (is_valid_utf8(cached_token_chars.c_str())) {
        result = env->NewStringUTF(cached_token_chars.c_str());

        assistant_ss << cached_token_chars;
        cached_token_chars.clear();
    } else {
        LOGv("id: %d,\tappend to cache", new_token_id);
        result = env->NewStringUTF("");
    }
    return result;
} catch (...) {
    LOGe("%s: native decode failed", __func__);
    g_decode_status = DecodeStatus::Failed;
    return nullptr;
}

static void release_model_resources() {
    reset_long_term_states(false);
    reset_short_term_states();
    if (g_decoder) llama_synchronize(context());
    g_decoder.reset();
    g_vision.reset();
    g_model.reset();
    g_model_file.reset();
    apply_cpu_affinity(0, 0);
    std::vector<uint8_t>().swap(g_pending_image_bytes);
    int unused = 0;
    qnnvit::take_pending(&unused);
    g_minicpmv_version = 0;
    g_loaded_moe_slot_bank = 0;
    g_loaded_moe_predictor = false;
    g_loaded_use_extra_bufts = true;
    g_loaded_descriptor_backed = false;
    {
        std::lock_guard<std::mutex> lock(g_load_log_mutex);
        g_loaded_buffers.clear();
    }
    g_abort_requested.store(false);
#if defined(MINICPM_RUNTIME_LAB)
    std::lock_guard<std::mutex> lock(g_load_log_mutex);
    g_lab_model_io.clear();
    g_lab_kv_receipt.clear();
    g_lab_flash_receipt.clear();
    g_lab_les_receipt.clear();
#endif
}

extern "C"
JNIEXPORT void JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_unload(JNIEnv *, jobject) {
    release_model_resources();
}

#if defined(MINICPM_RUNTIME_LAB)
extern "C" JNIEXPORT void JNICALL
Java_com_example_minicpm_1v_1demo_LlamaEngine_configureLabLoadNative(
        JNIEnv *, jobject, jboolean direct_io, jint kv_flash_profile, jboolean prewarm, jint blocktime) {
    g_lab_request_direct_io = direct_io;
    g_lab_kv_flash_profile = kv_flash_profile;
    g_lab_prewarm = prewarm;
#if defined(_OPENMP)
    static const int initial_blocktime = kmp_get_blocktime();
    kmp_set_blocktime(blocktime < 0 ? initial_blocktime : blocktime);
#else
    (void) blocktime;
#endif
}
#endif
