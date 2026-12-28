/*
 * MIT License — vendored minimal JNI bridge from suyash192/ExoplayerHdrUtils v0.4.1
 * (Copyright Suyash Belekar) wrapping quietvoid/dolby_vision 3.3 (quietvoid/dovi_tool, MIT).
 * Vendored alongside core/src/main/jniLibs/<abi>/libdovi_android.so so CineArk keeps
 * compileSdk = 35 compatibility (upstream AAR metadata declares minCompileSdk = 37).
 */
package com.suyashbelekar.exoplayerhdrutils.libdovi

import java.nio.ByteBuffer

enum class ElType {
    MEL,
    FEL,
    NONE,
}

data class FrameInfo(
    val doviProfile: Int,
    val doviElType: ElType,
    val hasHdr10Plus: Boolean,
)

class LibDovi {
    init {
        System.loadLibrary("dovi_android")
    }

    private external fun getRpuFrameInfo(frameBuffer: ByteBuffer, size: Int): IntArray?

    fun getFrameInfo(frameBuffer: ByteBuffer, size: Int): FrameInfo? {
        val info = getRpuFrameInfo(frameBuffer, size) ?: return null
        if (info.size < 3) return null
        val elType = when (info[1]) {
            1 -> ElType.MEL
            2 -> ElType.FEL
            else -> ElType.NONE
        }
        return FrameInfo(
            doviProfile = info[0],
            doviElType = elType,
            hasHdr10Plus = info[2] == 1,
        )
    }

    external fun processHevcFrame(
        frameBuffer: ByteBuffer,
        size: Int,
        doviTransform: Int,
        needsHdr10PlusStrip: Boolean,
    ): Int
}
