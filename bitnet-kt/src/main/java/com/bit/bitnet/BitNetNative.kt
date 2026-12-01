package com.bit.bitnet

object BitNetNative {
    init {
        System.loadLibrary("bitnet_engine")
    }

    fun interface TokenCallback {
        fun onPiece(piece: String)
    }

    @JvmStatic
    external fun nativeBnLoad(path: String, nCtx: Int, nThreads: Int): Long

    @JvmStatic
    external fun nativeBnLoadFd(fd: Int, nCtx: Int, nThreads: Int): Long

    @JvmStatic
    external fun nativeBnGenerate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        callback: TokenCallback?
    ): Int

    @JvmStatic
    external fun nativeBnReset(handle: Long)

    @JvmStatic
    external fun nativeBnStop(handle: Long)

    @JvmStatic
    external fun nativeBnFree(handle: Long)
}
