package com.dark.gguf_lib

/**
 * Kotlin JNI facade for `edge0::edge0` sparse MoE expert-streaming runtime.
 */
object Edge0Bridge {

    @JvmStatic
    fun isAvailable(): Boolean = runCatching {
        GGUFNativeLib
        nativeIsAvailable()
    }.getOrDefault(false)

    @JvmStatic
    fun probeMmapPread(): Boolean = runCatching {
        nativeProbeMmapPread()
    }.getOrDefault(false)

    @JvmStatic
    fun loadBundle(
        modelPath: String,
        preRouterPath: String,
        recoverLoraPath: String,
        arenaBudgetBytes: Long
    ): Boolean = false

    @JvmStatic
    fun stop() {}

    @JvmStatic
    fun unload() {}

    @JvmStatic
    private external fun nativeIsAvailable(): Boolean

    @JvmStatic
    private external fun nativeProbeMmapPread(): Boolean
}
