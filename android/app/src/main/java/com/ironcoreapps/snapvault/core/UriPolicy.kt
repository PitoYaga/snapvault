package com.ironcoreapps.snapvault.core

import java.util.Locale

/** Which URIs a share may hand us: only `content://` of another app, never `file://` or our own providers. */
object UriPolicy {

    fun isAllowed(scheme: String?, authority: String?, ownPackage: String): Boolean {
        if (scheme?.lowercase(Locale.ROOT) != "content") return false
        val host = authority?.substringAfterLast('@')?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return false
        val own = ownPackage.lowercase(Locale.ROOT)
        return host != own && !host.startsWith("$own.")
    }
}
