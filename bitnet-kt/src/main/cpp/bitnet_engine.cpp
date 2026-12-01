#include "bitnet_engine.h"
#include "llama.h"
#include <jni.h>
#include <android/log.h>
#include <sched.h>
#include <unistd.h>
#include <fstream>
#include <algorithm>
#include <string>
#include <vector>
#include <mutex>
#include <atomic>
#include <cstring>

#define TAG "BitNetEngineNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

struct CpuCoreInfo {
    int id;
    long metric;
};

// Detects performance/prime cores (e.g., 4x Cortex-A720 on Snapdragon 7s Gen 3)
// so OpenMP/ggml threads never stall waiting on Cortex-A520 efficiency cores.
std::vector<int> detect_performance_cores() {
    int n_cpus = (int)sysconf(_SC_NPROCESSORS_CONF);
    if (n_cpus <= 0) n_cpus = 8;
    std::vector<CpuCoreInfo> cores;
    long min_metric = -1;
    long max_metric = -1;

    for (int i = 0; i < n_cpus; i++) {
        long metric = 0;
        std::string cap_path = "/sys/devices/system/cpu/cpu" + std::to_string(i) + "/cpu_capacity";
        std::ifstream cap_file(cap_path);
        if (cap_file.is_open()) {
            cap_file >> metric;
        }
        if (metric <= 0) {
            std::string freq_path = "/sys/devices/system/cpu/cpu" + std::to_string(i) + "/cpufreq/cpuinfo_max_freq";
            std::ifstream freq_file(freq_path);
            if (freq_file.is_open()) {
                freq_file >> metric;
            }
        }
        if (metric > 0) {
            if (min_metric < 0 || metric < min_metric) min_metric = metric;
            if (max_metric < 0 || metric > max_metric) max_metric = metric;
        }
        cores.push_back({i, metric});
    }

    std::vector<int> perf_cores;
    if (max_metric > min_metric && min_metric > 0) {
        // Filter out efficiency cluster (cores with capacity/freq == min_metric)
        for (const auto & c : cores) {
            if (c.metric > min_metric) {
                perf_cores.push_back(c.id);
            }
        }
    }

    // Fallback: on 8-core Android ARM64 SoCs, cores 4..7 are typically big/prime cores
    if (perf_cores.empty()) {
        int start = (n_cpus >= 8) ? 4 : 0;
        for (int i = start; i < n_cpus; i++) {
            perf_cores.push_back(i);
        }
    }
    return perf_cores;
}

void pin_to_performance_cores(const std::vector<int> & perf_cores) {
    if (perf_cores.empty()) return;
    cpu_set_t mask;
    CPU_ZERO(&mask);
    for (int core_id : perf_cores) {
        CPU_SET(core_id, &mask);
    }
    sched_setaffinity(0, sizeof(mask), &mask);
}

// Formats prompt using BitNet-b1.58-2B-4T's required template if not already formatted,
// and converts generic "User: ... \nAssistant:" fallback wrappers into native format.
std::string ensure_bitnet_chat_format(const llama_model * model, const char * raw_prompt) {
    std::string input(raw_prompt ? raw_prompt : "");
    if (input.empty()) return input;

    const char * tmpl = llama_model_chat_template(model, nullptr);
    const bool is_bitnet_native_tmpl = (tmpl && std::strstr(tmpl, "BITNETAssistant:") != nullptr) || (tmpl == nullptr);

    if (!is_bitnet_native_tmpl) {
        // For Falcon3-1B-1.58bit or Llama3-8B-1.58bit, preserve caller formatting if already templated
        return input;
    }

    // Already formatted with native BITNETAssistant: prefix
    if (input.find("BITNETAssistant:") != std::string::npos) {
        return input;
    }

    // If upstream GGUFEngine wrapped the prompt in generic "User: ...\nAssistant:", rewrite to BitNet native format
    if (input.rfind("User: ", 0) == 0 || input.find("\nUser: ") != std::string::npos) {
        std::string out;
        size_t pos = 0;
        while (pos < input.size()) {
            size_t u_pos = input.find("User: ", pos);
            if (u_pos == std::string::npos) break;
            size_t a_pos = input.find("\nAssistant:", u_pos);
            if (a_pos == std::string::npos) {
                std::string user_msg = input.substr(u_pos + 6);
                out += "Human: " + user_msg + "\n\nBITNETAssistant: </s>";
                break;
            } else {
                std::string user_msg = input.substr(u_pos + 6, a_pos - (u_pos + 6));
                out += "Human: " + user_msg + "\n\nBITNETAssistant: </s>";
                size_t next_u = input.find("\nUser: ", a_pos + 11);
                if (next_u == std::string::npos) {
                    std::string asst_tail = input.substr(a_pos + 11);
                    // Trim leading space
                    if (!asst_tail.empty() && asst_tail[0] == ' ') asst_tail.erase(0, 1);
                    if (!asst_tail.empty()) {
                        out += asst_tail + "</s>";
                    }
                    break;
                } else {
                    std::string asst_msg = input.substr(a_pos + 11, next_u - (a_pos + 11));
                    if (!asst_msg.empty() && asst_msg[0] == ' ') asst_msg.erase(0, 1);
                    out += asst_msg + "</s>";
                    pos = next_u + 1;
                }
            }
        }
        if (!out.empty()) return out;
    }

    // Raw single-turn prompt -> wrap in native BitNet-b1.58-2B-4T template
    return "Human: " + input + "\n\nBITNETAssistant: </s>";
}

} // namespace

struct BitNetContext {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    llama_sampler * smpl = nullptr;
    int32_t n_threads = 4;
    int32_t n_ctx = 2048;
    int32_t n_batch = 512;
    std::vector<int> perf_cores;
    std::vector<llama_token> session_tokens;
    std::mutex mtx;
    std::atomic<bool> stop_flag{false};
};

extern "C" {

BITNET_API bn_context_t bn_load(const char * path, int32_t n_ctx, int32_t n_threads) {
    if (!path) return nullptr;

    llama_backend_init();

    std::vector<int> perf_cores = detect_performance_cores();
    pin_to_performance_cores(perf_cores);

    int32_t max_perf_threads = (int32_t)perf_cores.size();
    if (max_perf_threads <= 0) max_perf_threads = 4;
    // Cap thread count to big/performance cores (e.g., 4x Cortex-A720 on Snapdragon 7s Gen 3)
    int32_t optimal_threads = (n_threads > 0) ? std::min(n_threads, max_perf_threads) : max_perf_threads;

    llama_model_params mparams = llama_model_default_params();
    mparams.use_mmap = true;

    llama_model * model = llama_model_load_from_file(path, mparams);
    if (!model) {
        LOGE("Failed to load model from %s", path);
        return nullptr;
    }

    const llama_vocab * vocab = llama_model_get_vocab(model);

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = n_ctx > 0 ? (uint32_t)n_ctx : 2048;
    cparams.n_batch = std::min<uint32_t>(cparams.n_ctx, 512);
    cparams.n_ubatch = cparams.n_batch;
    cparams.n_threads = optimal_threads;
    cparams.n_threads_batch = optimal_threads;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        LOGE("Failed to create llama_context");
        llama_model_free(model);
        return nullptr;
    }

    llama_sampler * smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(128, 1.15f, 0.20f, 0.10f));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.90f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    BitNetContext * bn = new BitNetContext();
    bn->model = model;
    bn->ctx = ctx;
    bn->vocab = vocab;
    bn->smpl = smpl;
    bn->n_threads = optimal_threads;
    bn->n_ctx = cparams.n_ctx;
    bn->n_batch = cparams.n_batch;
    bn->perf_cores = std::move(perf_cores);

    LOGI("BitNet model loaded from %s (n_ctx=%d, n_batch=%d, perf_threads=%d)", path, bn->n_ctx, bn->n_batch, bn->n_threads);
    return static_cast<bn_context_t>(bn);
}

BITNET_API bn_context_t bn_load_fd(int32_t fd, int32_t n_ctx, int32_t n_threads) {
    if (fd < 0) return nullptr;
    int dup_fd = dup(fd);
    if (dup_fd < 0) return nullptr;
    lseek(dup_fd, 0, SEEK_SET);
    FILE * file = fdopen(dup_fd, "rb");
    if (!file) {
        close(dup_fd);
        return nullptr;
    }
    llama_backend_init();
    std::vector<int> perf_cores = detect_performance_cores();
    pin_to_performance_cores(perf_cores);
    int32_t max_perf_threads = (int32_t)perf_cores.size();
    if (max_perf_threads <= 0) max_perf_threads = 4;
    int32_t optimal_threads = (n_threads > 0) ? std::min(n_threads, max_perf_threads) : max_perf_threads;

    llama_model_params mparams = llama_model_default_params();
    mparams.use_mmap = false;
    llama_model * model = llama_model_load_from_file_ptr(file, mparams);
    if (!model) {
        LOGE("Failed to load model from fd %d", fd);
        fclose(file);
        return nullptr;
    }

    const llama_vocab * vocab = llama_model_get_vocab(model);

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = n_ctx > 0 ? (uint32_t)n_ctx : 2048;
    cparams.n_batch = std::min<uint32_t>(cparams.n_ctx, 512);
    cparams.n_ubatch = cparams.n_batch;
    cparams.n_threads = optimal_threads;
    cparams.n_threads_batch = optimal_threads;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        LOGE("Failed to create llama_context from fd");
        llama_model_free(model);
        fclose(file);
        return nullptr;
    }

    llama_sampler * smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(128, 1.15f, 0.20f, 0.10f));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.90f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    BitNetContext * bn = new BitNetContext();
    bn->model = model;
    bn->ctx = ctx;
    bn->vocab = vocab;
    bn->smpl = smpl;
    bn->n_threads = optimal_threads;
    bn->n_ctx = cparams.n_ctx;
    bn->n_batch = cparams.n_batch;
    bn->perf_cores = std::move(perf_cores);

    LOGI("BitNet model loaded from fd %d (n_ctx=%d, n_batch=%d, perf_threads=%d)", fd, bn->n_ctx, bn->n_batch, bn->n_threads);
    return static_cast<bn_context_t>(bn);
}

BITNET_API void bn_reset(bn_context_t handle) {
    if (!handle) return;
    BitNetContext * bn = static_cast<BitNetContext *>(handle);
    std::lock_guard<std::mutex> lock(bn->mtx);
    bn->stop_flag.store(true);

    if (bn->ctx) {
        llama_memory_clear(llama_get_memory(bn->ctx), true);
    }
    if (bn->smpl) {
        llama_sampler_reset(bn->smpl);
    }
    bn->session_tokens.clear();
    LOGI("BitNet KV cache and session state reset");
}

BITNET_API int32_t bn_generate(
    bn_context_t handle,
    const char * prompt,
    int32_t max_tokens,
    bn_token_callback_fn callback,
    void * user_data
) {
    if (!handle || !prompt) return -1;
    BitNetContext * bn = static_cast<BitNetContext *>(handle);
    std::lock_guard<std::mutex> lock(bn->mtx);
    bn->stop_flag.store(false);
    pin_to_performance_cores(bn->perf_cores);

    std::string formatted_prompt = ensure_bitnet_chat_format(bn->model, prompt);

    const int n_prompt = -llama_tokenize(
        bn->vocab,
        formatted_prompt.c_str(),
        (int32_t)formatted_prompt.size(),
        nullptr,
        0,
        true, // add_special (BOS <s> at start of sequence)
        true  // parse_special (tokenizes </s> inside BITNETAssistant: </s>)
    );

    if (n_prompt <= 0) {
        LOGE("Tokenization failed for prompt");
        return -2;
    }

    std::vector<llama_token> tokens(n_prompt);
    if (llama_tokenize(
            bn->vocab,
            formatted_prompt.c_str(),
            (int32_t)formatted_prompt.size(),
            tokens.data(),
            (int32_t)tokens.size(),
            true,
            true) < 0) {
        LOGE("Tokenization failed");
        return -3;
    }

    // Compute longest common token prefix with cached session_tokens for instant multi-turn KV reuse
    size_t common_prefix = 0;
    const size_t max_prefix = std::min(bn->session_tokens.size(), tokens.size());
    while (common_prefix < max_prefix && bn->session_tokens[common_prefix] == tokens[common_prefix]) {
        common_prefix++;
    }

    // Always re-evaluate at least the final token so logits are freshly computed
    if (common_prefix == tokens.size() && common_prefix > 0) {
        common_prefix--;
    }

    llama_memory_t mem = llama_get_memory(bn->ctx);
    if (common_prefix == 0) {
        llama_memory_clear(mem, true);
        bn->session_tokens.clear();
    } else if (common_prefix < bn->session_tokens.size()) {
        llama_memory_seq_rm(mem, 0, (llama_pos)common_prefix, -1);
        bn->session_tokens.resize(common_prefix);
    }

    // Chunked prompt prefill for tokens[common_prefix .. tokens.size())
    const int32_t cur_ctx = (int32_t)llama_n_ctx(bn->ctx);
    if ((int32_t)tokens.size() >= cur_ctx - 4) {
        LOGE("Prompt length (%d) exceeds context window (%d)", (int)tokens.size(), cur_ctx);
        return -5;
    }

    for (size_t i = common_prefix; i < tokens.size(); ) {
        if (bn->stop_flag.load()) {
            return 0;
        }
        int32_t chunk = (int32_t)std::min<size_t>((size_t)bn->n_batch, tokens.size() - i);
        llama_batch batch = llama_batch_get_one(tokens.data() + i, chunk);
        if (llama_decode(bn->ctx, batch) != 0) {
            LOGE("llama_decode error during prefill at offset %zu", i);
            return -4;
        }
        bn->session_tokens.insert(bn->session_tokens.end(), tokens.begin() + i, tokens.begin() + i + chunk);
        i += chunk;
    }

    const int32_t limit_tokens = (max_tokens > 0) ? max_tokens : (cur_ctx - (int32_t)tokens.size());
    int32_t generated_tokens = 0;
    int32_t consecutive_identical = 0;
    llama_token last_token = -1;

    while (!bn->stop_flag.load() && generated_tokens < limit_tokens) {
        int32_t cur_used = (int32_t)bn->session_tokens.size();
        if (cur_used + 1 >= cur_ctx) {
            LOGI("Context window filled (%d/%d)", cur_used, cur_ctx);
            break;
        }

        llama_token next_token = llama_sampler_sample(bn->smpl, bn->ctx, -1);
        llama_sampler_accept(bn->smpl, next_token);

        if (llama_vocab_is_eog(bn->vocab, next_token)) {
            bn->session_tokens.push_back(next_token);
            break;
        }

        if (next_token == last_token) {
            consecutive_identical++;
            if (consecutive_identical >= 3) {
                LOGI("Repetition loop detected (token %d x%d), stopping generation", next_token, consecutive_identical + 1);
                bn->session_tokens.push_back(next_token);
                break;
            }
        } else {
            consecutive_identical = 0;
            last_token = next_token;
        }

        char piece_buf[256];
        int piece_len = llama_token_to_piece(bn->vocab, next_token, piece_buf, sizeof(piece_buf), 0, false);
        if (piece_len > 0) {
            std::string piece(piece_buf, piece_len);
            if (piece == "<|endoftext|>" || piece == "<|eot_id|>" || piece == "<|im_end|>" ||
                piece == "</s>" || piece == "<eos>" || piece == "<|end_of_text|>") {
                bn->session_tokens.push_back(next_token);
                break;
            }
            if (callback) {
                callback(piece.c_str(), user_data);
            }
        }

        bn->session_tokens.push_back(next_token);
        generated_tokens++;
        llama_batch next_batch = llama_batch_get_one(&next_token, 1);
        if (llama_decode(bn->ctx, next_batch) != 0) {
            LOGE("llama_decode error during token generation");
            return -4;
        }
    }

    return generated_tokens;
}

BITNET_API void bn_free(bn_context_t handle) {
    if (!handle) return;
    BitNetContext * bn = static_cast<BitNetContext *>(handle);
    std::lock_guard<std::mutex> lock(bn->mtx);
    bn->stop_flag.store(true);

    if (bn->smpl) {
        llama_sampler_free(bn->smpl);
        bn->smpl = nullptr;
    }
    if (bn->ctx) {
        llama_free(bn->ctx);
        bn->ctx = nullptr;
    }
    if (bn->model) {
        llama_model_free(bn->model);
        bn->model = nullptr;
    }
    delete bn;
    LOGI("BitNet context freed");
}

// ----------------- JNI Entry Points -----------------

struct JniCallbackData {
    JNIEnv * env;
    jobject callback;
    jmethodID onPieceMethod;
};

static void jni_token_callback(const char * piece, void * user_data) {
    JniCallbackData * cb = static_cast<JniCallbackData *>(user_data);
    if (cb && cb->env && cb->callback && cb->onPieceMethod) {
        jstring jpiece = cb->env->NewStringUTF(piece);
        cb->env->CallVoidMethod(cb->callback, cb->onPieceMethod, jpiece);
        cb->env->DeleteLocalRef(jpiece);
    }
}

JNIEXPORT jlong JNICALL Java_com_bit_bitnet_BitNetNative_nativeBnLoad(
    JNIEnv * env, jclass, jstring pathStr, jint n_ctx, jint n_threads) {
    if (!pathStr) return 0;
    const char * path = env->GetStringUTFChars(pathStr, nullptr);
    bn_context_t ctx = bn_load(path, n_ctx, n_threads);
    env->ReleaseStringUTFChars(pathStr, path);
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT jlong JNICALL Java_com_bit_bitnet_BitNetNative_nativeBnLoadFd(
    JNIEnv * env, jclass, jint fd, jint n_ctx, jint n_threads) {
    if (fd < 0) return 0;
    bn_context_t ctx = bn_load_fd(fd, n_ctx, n_threads);
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT jint JNICALL Java_com_bit_bitnet_BitNetNative_nativeBnGenerate(
    JNIEnv * env, jclass, jlong handle, jstring promptStr, jint max_tokens, jobject callback) {
    if (!handle || !promptStr) return -1;
    const char * prompt = env->GetStringUTFChars(promptStr, nullptr);

    JniCallbackData cbData{nullptr, nullptr, nullptr};
    if (callback) {
        jclass cbClass = env->GetObjectClass(callback);
        jmethodID mid = env->GetMethodID(cbClass, "onPiece", "(Ljava/lang/String;)V");
        cbData = { env, callback, mid };
    }

    int32_t ret = bn_generate(
        reinterpret_cast<bn_context_t>(handle),
        prompt,
        (int32_t)max_tokens,
        callback ? jni_token_callback : nullptr,
        &cbData
    );
    env->ReleaseStringUTFChars(promptStr, prompt);
    return ret;
}

JNIEXPORT void JNICALL Java_com_bit_bitnet_BitNetNative_nativeBnReset(
    JNIEnv *, jclass, jlong handle) {
    if (!handle) return;
    bn_reset(reinterpret_cast<bn_context_t>(handle));
}

JNIEXPORT void JNICALL Java_com_bit_bitnet_BitNetNative_nativeBnStop(
    JNIEnv *, jclass, jlong handle) {
    if (!handle) return;
    BitNetContext * bn = reinterpret_cast<BitNetContext *>(handle);
    bn->stop_flag.store(true);
}

JNIEXPORT void JNICALL Java_com_bit_bitnet_BitNetNative_nativeBnFree(
    JNIEnv *, jclass, jlong handle) {
    if (!handle) return;
    bn_free(reinterpret_cast<bn_context_t>(handle));
}

} // extern "C"
