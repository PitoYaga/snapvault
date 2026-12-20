package com.ironcoreapps.snapvault.data

import android.content.Context
import android.content.SharedPreferences
import com.ironcoreapps.snapvault.core.RepoConfig
import com.ironcoreapps.snapvault.core.RepoSpec
import com.ironcoreapps.snapvault.core.SizeMath

/**
 * User settings. Repository, branch and size limit are plain preferences; the token goes through
 * [TokenVault] and is never written to SharedPreferences in clear text.
 */
class Settings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("snapvault_settings", Context.MODE_PRIVATE)
    private val vault = TokenVault(SharedPrefsStore(prefs), KeystoreCipher())

    /** `owner/repo` as typed by the user (normalized on save). */
    var repository: String
        get() = prefs.getString("repository", "").orEmpty()
        set(value) = prefs.edit().putString("repository", value.trim()).apply()

    var branch: String
        get() = prefs.getString("branch", DEFAULT_BRANCH)?.takeIf { it.isNotBlank() } ?: DEFAULT_BRANCH
        set(value) = prefs.edit().putString("branch", value.trim().ifEmpty { DEFAULT_BRANCH }).apply()

    /** Per-file size ceiling in MB (SPEC default 25; must match the Action's `max_file_mb`). */
    var maxFileMb: Int
        get() = prefs.getInt("max_file_mb", SizeMath.DEFAULT_MAX_FILE_MB).coerceAtLeast(1)
        set(value) = prefs.edit().putInt("max_file_mb", value.coerceAtLeast(1)).apply()

    val maxFileBytes: Long get() = SizeMath.limitBytes(maxFileMb)

    var token: String
        get() = vault.load().orEmpty()
        set(value) = vault.save(value)

    /** Complete configuration, or null while repository or token is missing/invalid. */
    fun config(): RepoConfig? {
        val (owner, repo) = RepoSpec.parse(repository) ?: return null
        val token = vault.load() ?: return null
        if (!RepoSpec.isValidBranch(branch)) return null
        return RepoConfig(owner, repo, branch, token)
    }

    val isConfigured: Boolean get() = config() != null

    companion object {
        const val DEFAULT_BRANCH = "main"
    }
}
