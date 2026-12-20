package com.ironcoreapps.snapvault.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * Image shrinking to fit the per-file ceiling.
 *
 * Method: **resolution first, quality second.** Most large photos fit once the long edge is down
 * to 2560 px, so quality is only lowered when that is not enough (JPEG 90 → 40).
 *
 * The result is lossy (converted to JPEG, EXIF orientation applied); [Result.note] says so and is
 * shown in the queue. Files already under the ceiling are never touched.
 */
object ImageShrinker {

    const val TARGET_LONG_EDGE = 2560
    val QUALITY_LADDER = listOf(90, 80, 70, 60, 50, 40)

    private val IMAGE_MIMES = setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "image/bmp")

    data class Result(
        val file: File,
        val finalBytes: Long,
        val shrunk: Boolean,
        /** Human-readable summary of what happened; empty when nothing was done. */
        val note: String,
    )

    fun isImage(mime: String): Boolean = mime.lowercase() in IMAGE_MIMES

    /**
     * If [source] is not larger than [limitBytes] it is returned untouched. Otherwise it is rescaled
     * and re-encoded to about 90 % of the ceiling; if even the lowest quality does not fit, the
     * original is returned unchanged (the caller reports the file as too large).
     */
    fun shrink(source: File, mime: String, limitBytes: Long): Result {
        val bytes = source.length()
        if (bytes <= limitBytes) return Result(source, bytes, false, "")
        if (!isImage(mime)) return Result(source, bytes, false, "")

        val target = SizeMath.targetBytes(limitBytes)
        val bounds = readBounds(source)
        val sample = sampleSize(bounds.first, bounds.second, TARGET_LONG_EDGE)
        val decoded = decode(source, sample) ?: return Result(source, bytes, false, "")
        val bitmap = rotate(decoded, orientationDegrees(source))
        val out = File(source.parentFile, source.nameWithoutExtension + ".small.jpg")

        var finalBytes = 0L
        var quality = 0
        for (candidate in QUALITY_LADDER) {
            finalBytes = writeJpeg(bitmap, out, candidate)
            if (finalBytes <= target) {
                quality = candidate
                break
            }
        }
        val width = bitmap.width
        val height = bitmap.height
        bitmap.recycle()

        if (quality == 0) {
            out.delete()
            Log.w(LOG_TAG, "image could not be shrunk: ${source.name}")
            return Result(source, bytes, false, "")
        }
        val note = "${SizeMath.mb(bytes)} → ${SizeMath.mb(finalBytes)} · ${width}×$height · JPEG q$quality"
        return Result(out, finalBytes, true, note)
    }

    /** `inSampleSize` must be a power of two; double it until the decoded long edge is within the target. */
    internal fun sampleSize(width: Int, height: Int, targetLongEdge: Int): Int {
        val long = maxOf(width, height)
        if (long <= 0) return 1
        var sample = 1
        while (long / sample > targetLongEdge) sample *= 2
        return sample
    }

    private fun readBounds(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        return options.outWidth to options.outHeight
    }

    private fun decode(file: File, sample: Int): Bitmap? {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching { BitmapFactory.decodeFile(file.path, options) }.getOrNull()
    }

    /** Phone photos are usually stored rotated via EXIF; without applying it the result would lie on its side. */
    private fun orientationDegrees(file: File): Int = runCatching {
        when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    private fun rotate(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        return runCatching {
            val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated != bitmap) bitmap.recycle()
            rotated
        }.getOrDefault(bitmap)
    }

    private fun writeJpeg(bitmap: Bitmap, target: File, quality: Int): Long = FileOutputStream(target).use { out ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        target.length()
    }
}
