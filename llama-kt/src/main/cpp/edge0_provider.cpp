#include "edge0_provider.h"
#include <jni.h>
#include <unistd.h>
#include <sys/mman.h>

namespace edge0 {

Edge0HardwareCaps edge0::probe_capabilities() {
    Edge0HardwareCaps caps{};
#if defined(__aarch64__) || defined(__x86_64__)
    caps.mmap_supported = true;
    caps.pread_supported = true;
    // Default 512 MiB fixed expert-slot arena budget when Edge0 runtime pack is attached.
    caps.recommended_slot_arena_bytes = 512ULL * 1024ULL * 1024ULL;
#endif
    caps.sparse_moe_arena_ready = false;
    return caps;
}

bool edge0::is_runtime_attached() {
    return false;
}

} // namespace edge0

extern "C" JNIEXPORT jboolean JNICALL
Java_com_dark_gguf_1lib_Edge0Bridge_nativeIsAvailable(JNIEnv *, jclass) {
    return static_cast<jboolean>(edge0::edge0::is_runtime_attached());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_dark_gguf_1lib_Edge0Bridge_nativeProbeMmapPread(JNIEnv *, jclass) {
    auto caps = edge0::edge0::probe_capabilities();
    return static_cast<jboolean>(caps.mmap_supported && caps.pread_supported);
}
