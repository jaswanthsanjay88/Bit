#include <cstdio>
#include <cstdlib>
#include <cstdint>
#include <cstring>
#include <vector>
#include <chrono>
#include <string>

#include "ggml.h"
#include "ggml-backend.h"
#include "ggml-cpu.h"

struct BenchShape {
    int64_t M;
    int64_t K;
    const char * name;
};

static const BenchShape SHAPES[] = {
    { 2560, 6912, "2560x6912 (Gate/Up Proj)" },
    { 6912, 2560, "6912x2560 (Down Proj)" },
    { 2560, 2560, "2560x2560 (Attn Q/O Proj)" }
};

static const int BATCH_SIZES[] = { 1, 512 };
static const int THREAD_COUNTS[] = { 4, 6 };
static constexpr int WARMUP_ITERS = 5;
static constexpr int BENCH_ITERS = 20;

void run_shape_bench(ggml_type wtype, const BenchShape & shape, int batch, int threads, ggml_backend_t backend) {
    int64_t M = shape.M;
    int64_t K = shape.K;
    int64_t N = batch;

    // Weight tensor: [K, M] in GGML row-major convention (ne0 = K, ne1 = M)
    // Activation tensor: [K, N] (ne0 = K, ne1 = N)
    // Result: [M, N] (ne0 = M, ne1 = N)

    size_t mem_size = 128 * 1024 * 1024;
    struct ggml_init_params params = {
        /* .mem_size   = */ mem_size,
        /* .mem_buffer = */ nullptr,
        /* .no_alloc   = */ true,
    };

    struct ggml_context * ctx = ggml_init(params);

    struct ggml_tensor * w = ggml_new_tensor_2d(ctx, wtype, K, M);
    struct ggml_tensor * a = ggml_new_tensor_2d(ctx, GGML_TYPE_F32, K, N);
    struct ggml_tensor * out = ggml_mul_mat(ctx, w, a);

    struct ggml_cgraph * gf = ggml_new_graph(ctx);
    ggml_build_forward_expand(gf, out);

    // Allocate backend buffer
    ggml_backend_buffer_t buf = ggml_backend_alloc_ctx_tensors(ctx, backend);
    if (!buf) {
        fprintf(stderr, "Failed to allocate backend buffer for shape %s\n", shape.name);
        ggml_free(ctx);
        return;
    }

    // Set thread count
    ggml_backend_cpu_set_n_threads(backend, threads);

    // Warmup
    for (int i = 0; i < WARMUP_ITERS; ++i) {
        ggml_backend_graph_compute(backend, gf);
    }

    // Benchmark
    auto t0 = std::chrono::high_resolution_clock::now();
    for (int i = 0; i < BENCH_ITERS; ++i) {
        ggml_backend_graph_compute(backend, gf);
    }
    auto t1 = std::chrono::high_resolution_clock::now();

    double total_ms = std::chrono::duration<double, std::milli>(t1 - t0).count();
    double avg_ms = total_ms / BENCH_ITERS;

    // FLOPs: 2 * M * N * K
    double gflops = (2.0 * static_cast<double>(M) * static_cast<double>(N) * static_cast<double>(K)) / 1e9;
    double tflops_s = (gflops / (avg_ms / 1000.0)) / 1000.0;

    // Weight bytes: row_size(wtype, K) * M
    size_t w_bytes = ggml_row_size(wtype, K) * M;
    size_t a_bytes = N * K * sizeof(float);
    size_t out_bytes = M * N * sizeof(float);
    double total_bytes = static_cast<double>(w_bytes + a_bytes + out_bytes);
    double gb_s = (total_bytes / (avg_ms / 1000.0)) / 1e9;

    printf("| %-28s | %5d | %7d | %8.3f ms | %8.3f TFLOPS | %8.2f GB/s |\n",
           shape.name, batch, threads, avg_ms, tflops_s, gb_s);

    ggml_backend_buffer_free(buf);
    ggml_free(ctx);
}

int main(int argc, char ** argv) {
    ggml_type target_type = GGML_TYPE_F32;
    std::string type_name = "f32";

    for (int i = 1; i < argc; ++i) {
        if (strcmp(argv[i], "--type") == 0 && i + 1 < argc) {
            type_name = argv[++i];
        }
    }

    if (type_name == "ptq1_0") {
#if defined(GGML_TYPE_PTQ1_0)
        target_type = GGML_TYPE_PTQ1_0;
#else
        target_type = static_cast<ggml_type>(143);
#endif
    } else if (type_name == "pq2_0") {
#if defined(GGML_TYPE_PQ2_0)
        target_type = GGML_TYPE_PQ2_0;
#else
        target_type = static_cast<ggml_type>(142);
#endif
    } else if (type_name == "i2_s") {
#if defined(GGML_TYPE_I2_S)
        target_type = GGML_TYPE_I2_S;
#else
        target_type = static_cast<ggml_type>(36);
#endif
    } else if (type_name == "q4_k") {
        target_type = GGML_TYPE_Q4_K;
    } else if (type_name == "q8_0") {
        target_type = GGML_TYPE_Q8_0;
    } else {
        target_type = GGML_TYPE_F16;
        type_name = "f16";
    }

    printf("========================================================================================\n");
    printf("GGML mul_mat Microbenchmark (Type: %s, ID: %d)\n", type_name.c_str(), static_cast<int>(target_type));
    printf("========================================================================================\n");
    printf("| %-28s | Batch | Threads |   Latency  |  Compute Perf | Memory Bandwidth |\n", "Layer Shape");
    printf("+------------------------------+-------+---------+------------+---------------+------------------+\n");

    ggml_backend_t backend = ggml_backend_cpu_init();
    if (!backend) {
        fprintf(stderr, "Failed to initialize GGML CPU backend\n");
        return 1;
    }

    for (const auto & shape : SHAPES) {
        for (int batch : BATCH_SIZES) {
            for (int threads : THREAD_COUNTS) {
                run_shape_bench(target_type, shape, batch, threads, backend);
            }
        }
    }

    printf("+------------------------------+-------+---------+------------+---------------+------------------+\n");
    ggml_backend_free(backend);
    return 0;
}
