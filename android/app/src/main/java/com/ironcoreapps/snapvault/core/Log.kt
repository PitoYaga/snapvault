package com.ironcoreapps.snapvault.core

/** Logcat tag: `adb logcat -s snapvault`. Secrets (tokens) must never be logged. */
const val LOG_TAG = "snapvault"

/**
 * What may be logged about a failure: the kind only. Exception messages of content providers can
 * carry URIs and file names, so neither the message nor the stack trace (which prints it) is logged.
 */
fun errorKind(t: Throwable?): String = t?.javaClass?.simpleName?.takeIf { it.isNotEmpty() } ?: "unknown"
