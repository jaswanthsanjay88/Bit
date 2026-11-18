---
name: native-cpp-jni
description: C++ native development, Android NDK/JNI bindings, CMake configuration, memory safety, and high-performance native libraries.
category: native
---

# Native C++ and JNI Development Guide

## When to Use
- Writing, debugging, or optimizing C++ code in Android NDK projects (e.g. `llama.cpp`, BitNet, OpenCV, whisper.cpp).
- Designing JNI wrapper functions connecting Kotlin/Java with native C++ shared libraries (`.so`).
- Configuring `CMakeLists.txt` or NDK build scripts for multiple ABI targets (`arm64-v8a`, `x86_64`).
- Diagnosing memory leaks, segmentation faults, SIGSEGV crashes, or JNI local reference table overflows.

## When NOT to Use
- Pure Kotlin or Compose UI code without native compilation needs.
- Python or Node.js scripting in PRoot where no C++ shared object is produced.

## Step-by-Step Procedure
1. **CMake & Toolchain Configuration**:
   - Check `CMakeLists.txt` for target ABI, C++ standard (`c++17` or `c++20`), and optimization flags (`-O3`, `-flto`, `-fvisibility=hidden`).
   - Link required Android system libraries: `log`, `android`, `jnigraphics`.
2. **JNI Interface Design**:
   - Declare native external functions in Kotlin: `external fun nativeExecute(pointer: Long, input: String): ByteArray`.
   - Export corresponding C symbols with `JNIEXPORT` and `JNICALL` using exact package and method naming, or register dynamically via `JNI_OnLoad` with `env->RegisterNatives()`.
3. **Memory Management & JNI Lifecycles**:
   - Always release string UTF chars: `env->ReleaseStringUTFChars(jStr, nativeStr)`.
   - Always release array elements or critical pins: `env->ReleaseByteArrayElements(jArray, bytes, JNI_ABORT)`.
   - Never hold raw `jobject` pointers across calls; create global references via `env->NewGlobalRef(obj)` if persistence is required, and delete with `env->DeleteGlobalRef(ref)`.
   - Clear JNI exceptions immediately: `if (env->ExceptionCheck()) { env->ExceptionDescribe(); env->ExceptionClear(); }`.
4. **Build & Linking**:
   - Build native libraries through Gradle: `./gradlew :module:assembleRelease` or standalone CMake.
   - Verify symbols with `nm -D libname.so` or `readelf -s libname.so`.

## Common Pitfalls
- **JNI Local Reference Table Overflow**: Creating thousands of local references inside a loop exceeds the 512-slot JNI table. Use `env->PushLocalFrame` / `PopLocalFrame` or delete explicitly with `env->DeleteLocalRef`.
- **Calling JNI from Detached Threads**: Calling JNI methods from a native thread without attaching to the JVM causes an immediate crash. Use `JavaVM->AttachCurrentThread` and `DetachCurrentThread`.
- **ABI Incompatibility**: Bundling a 32-bit library or wrong architecture causes `UnsatisfiedLinkError`. Ensure ARM64 (`arm64-v8a`) is prioritized.

## Verification Step
Run the native test suite or execute the JNI boundary test:
```bash
./gradlew :llama-kt:testDebugUnitTest
```
Inspect logcat for any JNI warnings: `adb logcat -s JNI:W DEBUG:E`.
