package com.pofsensor.app.camera

/**
 * Locked scientific acquisition parameters per v2.1 §2.5 / §4.4.
 * These are applied on EVERY capture request (preview AND still) so that
 * the frozen reference frame has IDENTICAL imaging settings to the frames
 * captured later by BurstCaptureService — a requirement for scientific
 * comparability across sessions.
 */
object CameraScientificDefaults {
    /** ISO 800 — sensitivity. */
    const val ISO: Int = 800

    /** 20,000 µs = 20 ms exposure time. */
    const val EXPOSURE_NS: Long = 20_000L * 1_000L // µs → ns for CaptureRequest

    /** Torch warm-up time before a capture burst (v2.1 §4.3 step 2). */
    const val TORCH_WARMUP_MS: Long = 350L
}
