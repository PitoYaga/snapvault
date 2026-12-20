package com.ironcoreapps.snapvault.data

import java.util.Base64

/** Encrypts and decrypts small secrets. The production implementation uses the Android Keystore. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray

    /** Throws if [blob] is corrupt, was tampered with, or the key is gone. */
    fun decrypt(blob: ByteArray): ByteArray
}

/** Minimal key-value storage; backed by SharedPreferences in the app, a map in tests. */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

/**
 * Keeps the GitHub token encrypted at rest. Only ciphertext (Base64) reaches the store; the
 * plaintext token exists in memory only while a request is being built.
 */
class TokenVault(private val store: KeyValueStore, private val cipher: SecretCipher) {

    fun save(token: String) {
        val clean = token.trim()
        if (clean.isEmpty()) {
            clear()
            return
        }
        val sealed = cipher.encrypt(clean.toByteArray(Charsets.UTF_8))
        store.putString(KEY, Base64.getEncoder().encodeToString(sealed))
    }

    /** The token, or null when none is stored or it cannot be decrypted any more. */
    fun load(): String? {
        val stored = store.getString(KEY) ?: return null
        return runCatching {
            String(cipher.decrypt(Base64.getDecoder().decode(stored)), Charsets.UTF_8)
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun hasToken(): Boolean = load() != null

    fun clear() = store.remove(KEY)

    private companion object {
        const val KEY = "token_v1"
    }
}
