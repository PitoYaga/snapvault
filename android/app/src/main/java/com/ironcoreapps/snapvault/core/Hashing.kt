package com.ironcoreapps.snapvault.core

import java.io.File
import java.security.MessageDigest

object Hashing {

    /** Lowercase hexadecimal SHA-256 of the exact bytes of [file], read as a stream. */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        feed(file, digest)
        return hex(digest.digest())
    }

    /** Git blob id (`sha1("blob <len>\0" + bytes)`), the `sha` GitHub reports for a file. */
    fun gitBlobSha1(file: File): String {
        val digest = gitDigest(file.length())
        feed(file, digest)
        return hex(digest.digest())
    }

    fun gitBlobSha1(bytes: ByteArray): String {
        val digest = gitDigest(bytes.size.toLong())
        digest.update(bytes)
        return hex(digest.digest())
    }

    private fun gitDigest(length: Long): MessageDigest =
        MessageDigest.getInstance("SHA-1").apply { update("blob $length\u0000".toByteArray(Charsets.US_ASCII)) }

    private fun feed(file: File, digest: MessageDigest) {
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { String.format("%02x", it) }
}
