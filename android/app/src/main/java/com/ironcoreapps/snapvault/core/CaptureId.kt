package com.ironcoreapps.snapvault.core

import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Random

/** Capture identifiers and timestamps in the formats SPEC.md requires. */
object CaptureId {

    private val ID_PATTERN = Regex("^[0-9a-f]{8}$")
    private val DIR_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val ISO_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)
    private val secureRandom = SecureRandom()

    /** Random eight-digit lowercase hexadecimal ID. */
    fun newHex(random: Random = secureRandom): String = String.format("%08x", random.nextInt())

    fun isValid(id: String): Boolean = ID_PATTERN.matches(id)

    /** `YYYYMMDDTHHMMSSZ` (UTC) for the directory name. */
    fun dirTimestamp(epochSeconds: Long): String = DIR_TIME.format(Instant.ofEpochSecond(epochSeconds))

    /** `YYYY-MM-DDTHH:MM:SSZ` (UTC) for `created_at`; same second as [dirTimestamp]. */
    fun isoTimestamp(epochSeconds: Long): String = ISO_TIME.format(Instant.ofEpochSecond(epochSeconds))

    /** Directory name below `inbox/`: `<YYYYMMDDTHHMMSSZ>-<8 hex>`. */
    fun dirName(epochSeconds: Long, hexId: String): String = "${dirTimestamp(epochSeconds)}-$hexId"
}
