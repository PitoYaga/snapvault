package com.ironcoreapps.snapvault.core

import java.util.Locale

/**
 * Size ceiling and video bitrate ladder.
 *
 * Deliberately independent of Android so it is verified in plain JVM unit tests.
 * SPEC.md: the default ceiling is 25 MB = 25,000,000 bytes per file (decimal MB), configurable
 * on the Action side through `max_file_mb`.
 */
object SizeMath {

    const val DEFAULT_MAX_FILE_MB = 25
    private const val BYTES_PER_MB = 1_000_000L

    /** Audio stream and MP4 container overhead reserved in the bitrate budget (kbps). */
    const val AUDIO_KBPS = 96
    const val CONTAINER_KBPS = 20

    /** A resolution step and the bitrate floor below which it is not used. */
    data class Tier(val height: Int, val floorKbps: Int)

    val TIERS = listOf(
        Tier(1080, 2500),
        Tier(720, 900),
        Tier(480, 500),
        Tier(360, 300),
    )

    fun limitBytes(maxFileMb: Int): Long = maxFileMb * BYTES_PER_MB

    /** Shrinking aims at 90 % of the ceiling: room for container overhead and encoder error. Integer math. */
    fun targetBytes(limitBytes: Long): Long = limitBytes / 10 * 9

    /** Total bitrate (kbps) that fits the target for [durationMs]. */
    fun totalKbps(durationMs: Long, limitBytes: Long): Int {
        if (durationMs <= 0) return 0
        val bits = targetBytes(limitBytes) * 8
        return (bits / 1000.0 / (durationMs / 1000.0)).toInt()
    }

    /** Bitrate left for the video stream; null for an invalid duration. */
    fun videoKbps(durationMs: Long, limitBytes: Long): Int? {
        if (durationMs <= 0) return null
        return totalKbps(durationMs, limitBytes) - AUDIO_KBPS - CONTAINER_KBPS
    }

    /** Highest tier that fits; null means the video cannot be shrunk to the ceiling. */
    fun pickTier(durationMs: Long, limitBytes: Long): Tier? {
        val video = videoKbps(durationMs, limitBytes) ?: return null
        return TIERS.firstOrNull { video >= it.floorKbps }
    }

    /** Human-readable "12.3 MB" (decimal megabytes, matching the SPEC ceiling). */
    fun mb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
}
