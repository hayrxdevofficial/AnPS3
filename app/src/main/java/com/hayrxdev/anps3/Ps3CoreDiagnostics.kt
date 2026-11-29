package com.hayrxdev.anps3

/**
 * Diagnostics for the experimental PS3 PowerPC/PPU interpreter.
 * This only verifies a basic CPU instruction; it is not a game compatibility test.
 */
object Ps3CoreDiagnostics {
    init { System.loadLibrary("ps3core") }

    @JvmStatic external fun nativeRunPpuSmokeTest(): Boolean
    @JvmStatic external fun nativeGetCoreVersion(): String

    fun runPpuSmokeTestSafely(): Boolean =
        runCatching { nativeRunPpuSmokeTest() }.getOrDefault(false)
}
