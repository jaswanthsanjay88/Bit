# Build Script for Memory Bandwidth and GGML mul_mat Microbenchmarks
param(
    [string]$NdkPath = "C:/Users/jaswa/AppData/Local/Android/Sdk/ndk/28.2.13676358",
    [string]$TargetAbi = "arm64-v8a",
    [string]$ApiLevel = "29"
)

$ErrorActionPreference = "Stop"

$Clang = "$NdkPath/toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe"
$Strip = "$NdkPath/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe"

if (-not (Test-Path $Clang)) {
    Write-Error "Clang not found at: $Clang"
}

$OutputDir = "$PSScriptRoot/bin/$TargetAbi"
New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null

$TargetTriple = "aarch64-none-linux-android$ApiLevel"
$Sysroot = "$NdkPath/toolchains/llvm/prebuilt/windows-x86_64/sysroot"

Write-Host "=== 1. Building Memory Read-Bandwidth Benchmark ===" -ForegroundColor Cyan
$MemBwSrc = "$PSScriptRoot/bench_mem_bw.cpp"
$MemBwOut = "$OutputDir/bench_mem_bw"

$CompileArgs = @(
    "--target=$TargetTriple",
    "--sysroot=$Sysroot",
    "-march=armv8.2-a+dotprod+fp16",
    "-O3",
    "-DNDEBUG",
    "-pthread",
    "-std=c++17",
    $MemBwSrc,
    "-o", $MemBwOut
)

& $Clang @CompileArgs
& $Strip --strip-all $MemBwOut
Write-Host "Built and stripped: $MemBwOut" -ForegroundColor Green

Write-Host "`n=== 2. Building GGML mul_mat Microbenchmark (llama-kt tree) ===" -ForegroundColor Cyan
$LlamaKtGgmlInc = "$PSScriptRoot/../llama-kt/src/main/cpp/llama.cpp/ggml/include"
$LlamaKtGgmlBuild = "$PSScriptRoot/../llama-kt/.cxx/tools/release/arm64-v8a"
$MulMatSrc = "$PSScriptRoot/bench_mul_mat.cpp"
$MulMatOut = "$OutputDir/bench_mul_mat_llamakt"

if (Test-Path "$LlamaKtGgmlBuild/ggml/src/libggml.so") {
    $GgmlArgs = @(
        "--target=$TargetTriple",
        "--sysroot=$Sysroot",
        "-march=armv8.2-a+dotprod+fp16",
        "-O3",
        "-DNDEBUG",
        "-std=c++17",
        "-I$LlamaKtGgmlInc",
        "-I$PSScriptRoot/../llama-kt/src/main/cpp/llama.cpp/include",
        $MulMatSrc,
        "-L$LlamaKtGgmlBuild/ggml/src",
        "-L$LlamaKtGgmlBuild/ggml/src/ggml-cpu",
        "-lggml",
        "-lggml-cpu",
        "-lggml-base",
        "-fopenmp=libomp",
        "-o", $MulMatOut
    )
    & $Clang @GgmlArgs
    & $Strip --strip-all $MulMatOut
    Write-Host "Built and stripped: $MulMatOut" -ForegroundColor Green
} else {
    Write-Host "Note: libggml in llama-kt not pre-linked as shared lib. Microbenchmark source ready for direct link." -ForegroundColor Yellow
}

Write-Host "`n=== 3. Building GGML mul_mat Microbenchmark (bitnet.cpp tree) ===" -ForegroundColor Cyan
$BitNetInc = "$PSScriptRoot/../scratch/BitNet/3rdparty/llama.cpp/ggml/include"
$BitNetBuild = "$PSScriptRoot/../scratch/BitNet/build-android-arm64"
$MulMatBitNetOut = "$OutputDir/bench_mul_mat_bitnet"

if (Test-Path "$BitNetBuild/3rdparty/llama.cpp/ggml/src/libggml-cpu.a") {
    $BitNetArgs = @(
        "--target=$TargetTriple",
        "--sysroot=$Sysroot",
        "-march=armv8.2-a+dotprod+fp16",
        "-O3",
        "-DNDEBUG",
        "-std=c++17",
        "-I$BitNetInc",
        $MulMatSrc,
        "$BitNetBuild/3rdparty/llama.cpp/ggml/src/libggml-cpu.a",
        "$BitNetBuild/3rdparty/llama.cpp/ggml/src/libggml.a",
        "$BitNetBuild/3rdparty/llama.cpp/ggml/src/libggml-base.a",
        "-fopenmp=libomp",
        "-o", $MulMatBitNetOut
    )
    & $Clang @BitNetArgs -Wno-error
    & $Strip --strip-all $MulMatBitNetOut
    Write-Host "Built and stripped: $MulMatBitNetOut" -ForegroundColor Green
}

Write-Host "`nArtifacts in ${OutputDir}:"
Get-ChildItem $OutputDir | Select-Object Name, Length
