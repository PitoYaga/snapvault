package com.ironcoreapps.snapvault.core

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.net.toUri
import com.ironcoreapps.snapvault.R
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Video shrinking to fit the per-file ceiling.
 *
 * Method: **math first, encoding second.** [SizeMath.pickTier] returns the highest resolution step
 * whose bitrate floor fits the remaining budget; when none fits, no encoding is attempted at all
 * (re-encoding a 20-minute video for hours just to fail would be pointless) and the file is
 * reported as too large.
 *
 * Encoding uses Media3 Transformer and asks for 85 % of the budget so the encoder cannot overshoot.
 * If the output is still too big, one lower tier is tried (at most two attempts).
 */
object VideoShrinker {

    private const val BUDGET_RATIO = 0.85
    private const val MAX_ATTEMPTS = 2

    /** Smaller outputs are not valid (an interrupted encode can leave an empty file). */
    private const val MIN_VALID_BYTES = 8L * 1024

    data class Result(
        val file: File,
        val finalBytes: Long,
        val shrunk: Boolean,
        /** What happened: the summary on success, the reason on failure. */
        val note: String,
    )

    fun isVideo(mime: String): Boolean = mime.lowercase().startsWith("video/")

    suspend fun shrink(
        context: Context,
        source: File,
        mime: String,
        limitBytes: Long,
        onProgress: ((Int) -> Unit)? = null,
    ): Result {
        val bytes = source.length()
        if (bytes <= limitBytes || !isVideo(mime)) return Result(source, bytes, false, "")

        val target = SizeMath.targetBytes(limitBytes)
        val (durationMs, sourceHeight) = readDuration(source)
        Log.d(LOG_TAG, "video shrink: ${source.name} ${SizeMath.mb(bytes)} duration=${durationMs}ms height=$sourceHeight")

        val tier = if (durationMs > 0) SizeMath.pickTier(durationMs, limitBytes) else null
        if (durationMs > 0 && tier == null) {
            val left = SizeMath.videoKbps(durationMs, limitBytes) ?: 0
            return Result(
                source, bytes, false,
                context.getString(
                    R.string.video_too_long,
                    (durationMs / 1000).toInt(),
                    SizeMath.mb(limitBytes),
                    left,
                    SizeMath.TIERS.last().floorKbps,
                ),
            )
        }

        // Unknown duration: one attempt at 720p.
        var current = tier ?: SizeMath.TIERS[1]
        var kbps = if (durationMs > 0) {
            ((SizeMath.videoKbps(durationMs, limitBytes) ?: 0) * BUDGET_RATIO).toInt().coerceAtLeast(current.floorKbps)
        } else {
            current.floorKbps
        }

        repeat(MAX_ATTEMPTS) {
            val height = if (sourceHeight > 0) minOf(current.height, sourceHeight / 2 * 2) else current.height
            val out = File(source.parentFile, source.nameWithoutExtension + ".small.mp4")
            val encoded = runCatching { encode(context, source, out, height, kbps) { onProgress?.invoke(it) } }
            if (encoded.isFailure) {
                val error = encoded.exceptionOrNull()
                Log.w(LOG_TAG, "encoding failed: ${error?.javaClass?.simpleName}")
                out.delete()
                return Result(source, bytes, false, context.getString(R.string.video_encode_failed, error?.message?.take(100).orEmpty()))
            }
            val finalBytes = out.length()
            if (finalBytes < MIN_VALID_BYTES) {
                out.delete()
                return Result(source, bytes, false, context.getString(R.string.video_empty_output))
            }
            if (finalBytes <= target) {
                return Result(out, finalBytes, true, "${SizeMath.mb(bytes)} → ${SizeMath.mb(finalBytes)} · ${height}p · $kbps kbps")
            }
            out.delete()
            val next = SizeMath.TIERS.firstOrNull { it.height < current.height }
                ?: return Result(source, bytes, false, context.getString(R.string.video_lowest_res))
            current = next
            kbps = maxOf(next.floorKbps, kbps * 3 / 4)
        }
        return Result(source, bytes, false, context.getString(R.string.video_not_shrunk))
    }

    /** Duration (ms) and pixel height; `(0, 0)` if unreadable (then only one attempt is made). */
    private fun readDuration(file: File): Pair<Long, Int> = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            duration to height
        } finally {
            retriever.release()
        }
    }.getOrDefault(0L to 0)

    /**
     * Media3 requires `build()`/`start()` on the thread of the Transformer's looper; the main looper
     * is the reliable choice (measured on 1.5.1: a custom looper still tripped the thread check).
     * Encoding itself runs on MediaCodec threads, so the main thread is only used for setup and callbacks.
     */
    private suspend fun encode(
        context: Context,
        source: File,
        target: File,
        height: Int,
        kbps: Int,
        progress: (Int) -> Unit,
    ): Unit = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            try {
                val effects = mutableListOf<Effect>()
                if (height > 0) effects.add(Presentation.createForHeight(height)) // downscale only
                val item = EditedMediaItem.Builder(MediaItem.fromUri(source.toUri()))
                    .setEffects(Effects(emptyList(), effects))
                    .build()
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(kbps * 1000).build())
                    .setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(SizeMath.AUDIO_KBPS * 1000).build())
                    .build()
                val handler = Handler(Looper.getMainLooper())
                val holder = ProgressHolder()
                lateinit var transformer: Transformer
                val poll = object : Runnable {
                    override fun run() {
                        if (!cont.isActive) return
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress)
                        handler.postDelayed(this, 500)
                    }
                }
                transformer = Transformer.Builder(context)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            handler.removeCallbacks(poll)
                            progress(100)
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            handler.removeCallbacks(poll)
                            if (cont.isActive) cont.resumeWithException(exportException)
                        }
                    })
                    .build()
                transformer.start(item, target.path)
                handler.post(poll)
                cont.invokeOnCancellation {
                    handler.removeCallbacks(poll)
                    transformer.cancel()
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }
    }
}
