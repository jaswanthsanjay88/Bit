#include <cstdio>
#include <cstdlib>
#include <cstdint>
#include <chrono>
#include <vector>
#include <thread>
#include <atomic>
#include <cstring>

#if defined(__ARM_NEON)
#include <arm_neon.h>
#endif

// 512 MB buffer to blow past L3 caches (Dimensity 8200/8300 has 4MB-8MB system cache)
static constexpr size_t BUFFER_SIZE = 512 * 1024 * 1024;
static constexpr int WARMUP_RUNS = 2;
static constexpr int BENCH_RUNS = 5;

void worker_read_sequential(const uint8_t * data, size_t size, std::atomic<uint64_t> & global_sum) {
    uint64_t local_sum = 0;
#if defined(__ARM_NEON)
    const uint8_t * ptr = data;
    const uint8_t * end = data + size;
    uint32x4_t vsum0 = vdupq_n_u32(0);
    uint32x4_t vsum1 = vdupq_n_u32(0);

    while (ptr + 64 <= end) {
        uint8x16_t v0 = vld1q_u8(ptr);
        uint8x16_t v1 = vld1q_u8(ptr + 16);
        uint8x16_t v2 = vld1q_u8(ptr + 32);
        uint8x16_t v3 = vld1q_u8(ptr + 48);

        vsum0 = vpadalq_u16(vsum0, vpaddlq_u8(v0));
        vsum1 = vpadalq_u16(vsum1, vpaddlq_u8(v1));
        vsum0 = vpadalq_u16(vsum0, vpaddlq_u8(v2));
        vsum1 = vpadalq_u16(vsum1, vpaddlq_u8(v3));

        ptr += 64;
    }
    while (ptr < end) {
        local_sum += *ptr++;
    }
    local_sum += vgetq_lane_u32(vsum0, 0) + vgetq_lane_u32(vsum0, 1) + vgetq_lane_u32(vsum0, 2) + vgetq_lane_u32(vsum0, 3);
    local_sum += vgetq_lane_u32(vsum1, 0) + vgetq_lane_u32(vsum1, 1) + vgetq_lane_u32(vsum1, 2) + vgetq_lane_u32(vsum1, 3);
#else
    const uint64_t * ptr64 = reinterpret_cast<const uint64_t *>(data);
    size_t count64 = size / sizeof(uint64_t);
    for (size_t i = 0; i < count64; ++i) {
        local_sum += ptr64[i];
    }
#endif
    global_sum.fetch_add(local_sum, std::memory_order_relaxed);
}

void run_test(const uint8_t * buffer, int num_threads) {
    std::atomic<uint64_t> sum(0);

    // Warmup
    for (int w = 0; w < WARMUP_RUNS; ++w) {
        std::vector<std::thread> threads;
        size_t chunk_size = BUFFER_SIZE / num_threads;
        for (int t = 0; t < num_threads; ++t) {
            size_t start = t * chunk_size;
            size_t len = (t == num_threads - 1) ? (BUFFER_SIZE - start) : chunk_size;
            threads.emplace_back(worker_read_sequential, buffer + start, len, std::ref(sum));
        }
        for (auto & th : threads) th.join();
    }

    double total_time_sec = 0;
    for (int r = 0; r < BENCH_RUNS; ++r) {
        sum.store(0, std::memory_order_relaxed);
        auto t0 = std::chrono::high_resolution_clock::now();

        std::vector<std::thread> threads;
        size_t chunk_size = BUFFER_SIZE / num_threads;
        for (int t = 0; t < num_threads; ++t) {
            size_t start = t * chunk_size;
            size_t len = (t == num_threads - 1) ? (BUFFER_SIZE - start) : chunk_size;
            threads.emplace_back(worker_read_sequential, buffer + start, len, std::ref(sum));
        }
        for (auto & th : threads) th.join();

        auto t1 = std::chrono::high_resolution_clock::now();
        double elapsed = std::chrono::duration<double>(t1 - t0).count();
        total_time_sec += elapsed;
    }

    double avg_time = total_time_sec / BENCH_RUNS;
    double gb_read = static_cast<double>(BUFFER_SIZE) / (1024.0 * 1024.0 * 1024.0);
    double bandwidth_gb_s = gb_read / avg_time;

    printf("| %2d threads | %8.3f ms | %8.2f GB/s | (sum=%llu)\n", 
           num_threads, avg_time * 1000.0, bandwidth_gb_s, static_cast<unsigned long long>(sum.load()));
}

int main() {
    printf("=== Memory Read-Bandwidth Benchmark (Sequential Read) ===\n");
    printf("Allocating %.1f MB buffer...\n", BUFFER_SIZE / (1024.0 * 1024.0));

    uint8_t * buffer = static_cast<uint8_t *>(aligned_alloc(64, BUFFER_SIZE));
    if (!buffer) {
        fprintf(stderr, "Failed to allocate buffer\n");
        return 1;
    }
    // Touch all pages to fault them in
    memset(buffer, 0x5A, BUFFER_SIZE);

    printf("+------------+-------------+--------------+\n");
    printf("| Threads    | Latency     | Bandwidth    |\n");
    printf("+------------+-------------+--------------+\n");

    const int thread_counts[] = { 1, 4, 6 };
    for (int tc : thread_counts) {
        run_test(buffer, tc);
    }
    printf("+------------+-------------+--------------+\n");

    free(buffer);
    return 0;
}
