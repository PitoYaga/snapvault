package com.ironcoreapps.snapvault.core

import java.io.File
import java.security.MessageDigest

object Hashing {

    /** Lowercase hexadecimal SHA-256 of the exact bytes of [file], read as a stream. */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { String.format("%02x", it) }
    }
}
