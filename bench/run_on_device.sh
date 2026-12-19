#!/bin/bash
set -e

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BIN_DIR="$DIR/bin/arm64-v8a"

echo "=== Pushing Benchmarks to /data/local/tmp ==="
adb push "$BIN_DIR/bench_mem_bw" /data/local/tmp/bench_mem_bw
adb push "$BIN_DIR/bench_mul_mat_bitnet" /data/local/tmp/bench_mul_mat_bitnet
adb shell chmod +x /data/local/tmp/bench_mem_bw /data/local/tmp/bench_mul_mat_bitnet

echo ""
echo "=== 1. Running Memory Read-Bandwidth Benchmark ==="
adb shell "/data/local/tmp/bench_mem_bw"

echo ""
echo "=== 2. Running GGML mul_mat Microbenchmark (I2_S) ==="
adb shell "/data/local/tmp/bench_mul_mat_bitnet --type i2_s"
