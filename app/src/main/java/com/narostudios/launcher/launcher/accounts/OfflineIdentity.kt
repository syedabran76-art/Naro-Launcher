package com.narostudios.launcher.launcher.accounts

import java.util.UUID

object OfflineIdentity {
    private val NAME = Regex("^[A-Za-z0-9_]{3,16}$")

    fun isValidName(name: String) = NAME.matches(name)

    /** Same derivation vanilla servers use for offline players, written without dashes like Mojang UUIDs. */
    fun uuidFor(name: String): String =
        UUID.nameUUIDFromBytes("OfflinePlayer:$name".toByteArray(Charsets.UTF_8)).toString().replace("-", "")
}
