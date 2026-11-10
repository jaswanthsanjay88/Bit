package com.bit.engine

import com.bit.BuildConfig

object BitNetModelRouter {

    private val BITNET_ARCHS = setOf("bitnet", "bitnet_b1_58", "bitnet-b1.58", "bitnet-2b")
    private val BITNET_QUANTS = setOf("I2_S", "TL1", "TL2")

    fun shouldRouteToBitNet(
        arch: String?,
        tensorType: Int? = null,
        quantName: String? = null,
        modelPath: String? = null
    ): Boolean {
        if (!BuildConfig.FEATURE_BITNET_ENGINE) return false

        val cleanArch = arch?.trim()?.lowercase() ?: ""
        val cleanQuant = quantName?.trim()?.uppercase() ?: ""
        val cleanPath = modelPath?.trim()?.lowercase() ?: ""

        val isBitNetArch = cleanArch in BITNET_ARCHS
        val isBitNetQuant = tensorType == 36 || cleanQuant in BITNET_QUANTS
        val isBitNetFile = cleanPath.contains("bitnet") ||
                cleanPath.contains("1.58bit") ||
                cleanPath.contains("falcon3") ||
                cleanPath.contains("i2_s") ||
                cleanPath.contains("tl1") ||
                cleanPath.endsWith("i2_s.gguf") ||
                cleanPath.endsWith("tl1.gguf")

        return isBitNetArch || isBitNetQuant || isBitNetFile
    }
}
