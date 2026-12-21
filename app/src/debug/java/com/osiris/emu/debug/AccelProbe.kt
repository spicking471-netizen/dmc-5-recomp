package com.osiris.emu.debug

/** The native side of the accelerator probe: libraries, neural networks devices and Vulkan facts, as text. */
object AccelProbe {
    init { System.loadLibrary("osiris") }

    @JvmStatic external fun run(): String

    /** Runs the frame generation engine on this GPU and scores its picture. */
    @JvmStatic external fun selfTest(): String
}
