// This executable includes the Android wrapper, with small tracked substitute
// allocations in place of Omni. The production allocation, fault, release and
// replacement logic runs unchanged. No model inference or Android is exercised.
#include "llama_jni.cpp"

#include <cassert>
#include <cstdio>

struct llama_model {};
struct llama_context {
    llama_model *model;
    uint32_t n_ctx = DEFAULT_CONTEXT_SIZE;
    uint32_t n_batch = BATCH_SIZE;
    uint32_t n_ubatch = BATCH_SIZE;
    int32_t n_threads = N_THREADS;
    int32_t n_threads_batch = N_THREADS;
    int32_t prefetch_depth = 0;
};
struct mtmd_context { llama_model *model; };
struct common_sampler {};
struct common_chat_templates {};

namespace {
int models = 0;
int contexts = 0;
int projectors = 0;
int samplers = 0;
int templates = 0;
bool fail_sampler = false;
float last_sampler_min_p = -1.0f;
}

int __android_log_print(int, const char *, const char *, ...) { return 0; }
int __android_log_write(int, const char *, const char *) { return 0; }

llama_model_params llama_model_default_params() { return {}; }
llama_model *llama_model_load_from_file(const char *, llama_model_params) {
    assert(models == 0 && contexts == 0 && projectors == 0);
    ++models;
    return new llama_model;
}
llama_model *llama_model_load_from_file_ptr(FILE *, llama_model_params params) {
    return llama_model_load_from_file(nullptr, params);
}
void llama_model_free(llama_model *model) {
    assert(model && models == 1 && contexts == 0 && projectors == 0);
    --models;
    delete model;
}
int32_t llama_model_n_ctx_train(const llama_model *) { return DEFAULT_CONTEXT_SIZE; }
int32_t llama_model_desc(const llama_model *, char *buf, size_t buf_size) {
    return std::snprintf(buf, buf_size, "mock-minicpm-moe");
}
uint64_t llama_model_size(const llama_model *) { return 1024ULL * 1024ULL; }
llama_context_params llama_context_default_params() { return {}; }
llama_context *llama_init_from_model(llama_model *model, llama_context_params params) {
    assert(model && models == 1 && contexts == 0);
    ++contexts;
    auto *ctx = new llama_context{model};
    ctx->n_ctx = params.n_ctx ? params.n_ctx : DEFAULT_CONTEXT_SIZE;
    ctx->n_batch = params.n_batch ? params.n_batch : BATCH_SIZE;
    ctx->n_ubatch = params.n_ubatch ? params.n_ubatch : BATCH_SIZE;
    ctx->n_threads = params.n_threads ? params.n_threads : N_THREADS;
    ctx->n_threads_batch = params.n_threads_batch ? params.n_threads_batch : N_THREADS;
    return ctx;
}
uint32_t llama_n_ctx(const llama_context *ctx) { return ctx->n_ctx; }
uint32_t llama_n_batch(const llama_context *ctx) { return ctx->n_batch; }
uint32_t llama_n_ubatch(const llama_context *ctx) { return ctx->n_ubatch; }
int32_t llama_n_threads(llama_context *ctx) { return ctx->n_threads; }
int32_t llama_n_threads_batch(llama_context *ctx) { return ctx->n_threads_batch; }
void llama_set_n_threads(llama_context *ctx, int32_t n_threads, int32_t n_threads_batch) {
    ctx->n_threads = n_threads;
    ctx->n_threads_batch = n_threads_batch;
}
void llama_set_moe_lookahead_prefetch_depth(llama_context *ctx, int32_t depth) {
    ctx->prefetch_depth = depth;
}
int32_t llama_get_moe_lookahead_prefetch_depth(const llama_context *ctx) {
    return ctx->prefetch_depth;
}
void llama_synchronize(llama_context *ctx) { assert(ctx && ctx->model && contexts == 1); }
struct llama_perf_context_data llama_perf_context(const struct llama_context *) {
    return llama_perf_context_data{};
}
void llama_perf_context_reset(struct llama_context *) {}
void llama_free(llama_context *ctx) {
    assert(ctx && models == 1 && contexts == 1 && samplers == 0 && templates == 0);
    --contexts;
    delete ctx;
}
llama_memory_t llama_get_memory(const llama_context *) { return nullptr; }
void llama_memory_clear(llama_memory_t, bool) {}

common_sampler *common_sampler_init(const llama_model *, common_params_sampling &sparams) {
    if (fail_sampler) return nullptr;
    last_sampler_min_p = sparams.min_p;
    ++samplers;
    return new common_sampler;
}
void common_sampler_free(common_sampler *value) {
    assert(value && samplers >= 1);
    --samplers;
    delete value;
}
common_chat_templates_ptr common_chat_templates_init(const llama_model *, const std::string &, const std::string &, const std::string &) {
    ++templates;
    return common_chat_templates_ptr(new common_chat_templates);
}
void common_chat_templates_free(common_chat_templates *value) {
    assert(value && templates == 1);
    --templates;
    delete value;
}
void mtmd_free(mtmd_context *projector) {
    assert(projector && projector->model && models == 1 && projectors == 1);
    --projectors;
    delete projector;
}
const float *qnnvit::take_pending(int *n_tokens) { *n_tokens = 0; return nullptr; }

int main() {
    JNINativeInterface_ functions{};
    functions.GetStringUTFChars = [](JNIEnv *, jstring, jboolean *) { return "ownership-fixture"; };
    functions.ReleaseStringUTFChars = [](JNIEnv *, jstring, const char *) {};
    JNIEnv env{&functions};
    _jstring path;
    auto load = [&] { return Java_com_example_minicpm_1v_1demo_LlamaEngine_load(&env, nullptr, &path, 0, false, false, -1); };
    auto prepare = [&] { return Java_com_example_minicpm_1v_1demo_LlamaEngine_prepare(&env, nullptr); };
    auto unload = [&] { Java_com_example_minicpm_1v_1demo_LlamaEngine_unload(&env, nullptr); };

    assert(load() == 0 && prepare() == 0);
    assert(models == 1 && contexts == 1 && samplers == 1 && templates == 1);
    // Live inference parameter update must replace sampler safely and update threads (decode/batch), affinity & prefetch depth.
    assert(Java_com_example_minicpm_1v_1demo_LlamaEngine_applyLiveInferenceParamsNative(
               &env, nullptr, 0.35f, 40, 0.9f, 0.0f, 1.1f, 42, 4, 6, 1, 4) == 0);
    assert(samplers == 1 && last_sampler_min_p == 0.0f);
    assert(llama_n_threads(context()) == 4 && llama_n_threads_batch(context()) == 6 &&
           llama_get_moe_lookahead_prefetch_depth(context()) == 4);
    // Failed sampler replacement must keep the active sampler intact without leaking.
    fail_sampler = true;
    assert(Java_com_example_minicpm_1v_1demo_LlamaEngine_applyLiveInferenceParamsNative(
               &env, nullptr, 0.5f, 0, 1.0f, 0.05f, 1.0f, -1, 4, 4, 0, 2) == 2);
    assert(samplers == 1);
    fail_sampler = false;
    g_vision.reset(new mtmd_context{g_model.get()});
    ++projectors;
    unload();
    unload();
    assert(models == 0 && contexts == 0 && projectors == 0 && samplers == 0 && templates == 0);

    assert(load() == 0 && prepare() == 0);
    assert(load() == 0 && prepare() == 0);
    unload();
    assert(models == 0 && contexts == 0 && samplers == 0 && templates == 0);

    assert(load() == 0);
    Java_com_example_minicpm_1v_1demo_LlamaEngine_armLabFaultNative(&env, nullptr, 2);
    assert(prepare() == 90);
    assert(!g_decoder && models == 0 && contexts == 0 && samplers == 0 && templates == 0);
    unload();
    assert(models == 0);

    assert(load() == 0);
    fail_sampler = true;
    assert(prepare() != 0);
    assert(!g_decoder && models == 0 && contexts == 0 && samplers == 0 && templates == 0);
    unload();
    fail_sampler = false;
    assert(load() == 0 && prepare() == 0);
    unload();
    assert(models == 0 && contexts == 0 && projectors == 0 && samplers == 0 && templates == 0);
    std::puts("PASS: replacement, repeated release, injected partial preparation, and sampler failure");
}
