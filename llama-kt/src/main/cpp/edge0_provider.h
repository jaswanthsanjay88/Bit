#pragma once

#include <cstdint>
#include <string>

namespace edge0 {

struct Edge0HardwareCaps {
    bool mmap_supported = false;
    bool pread_supported = false;
    bool sparse_moe_arena_ready = false;
    uint64_t recommended_slot_arena_bytes = 0;
};

/**
 * Registers BIT's edge0::edge0 C++/JNI hook beside llama.cpp.
 * Provides hardware capability & pread/mmap probing until libedge0.so
 * expert-streaming runtime pack is attached.
 */
class edge0 {
public:
    static Edge0HardwareCaps probe_capabilities();
    static bool is_runtime_attached();
};

} // namespace edge0
