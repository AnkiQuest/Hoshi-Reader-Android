// SPDX-License-Identifier: AGPL-3.0-or-later

package moe.antimony.hoshi.features.anki

/** How Hoshi knows an AnkiDroid client's signing key. */
sealed interface SigningKey {
    /** Release keys built into Hoshi. */
    data class BuiltIn(val sha256: Set<String>) : SigningKey

    /** Not known here: pinned when the user chooses the client. */
    data object PinnedOnChoice : SigningKey
}

/** AnkiDroid's keys are known; every other client is pinned when chosen. */
val AnkiDroidClient.signingKey: SigningKey
    get() = when (this) {
        AnkiDroidClient.AnkiDroid -> SigningKey.BuiltIn(ANKIDROID_KEYS)
        AnkiDroidClient.Kuma3, AnkiDroidClient.AnkiQuest -> SigningKey.PinnedOnChoice
    }

/** The action of the client's sync Intent; AnkiQuest has its own instead of AnkiDroid's. */
internal fun ankiSyncAction(packageName: String): String {
    if (packageName == AnkiDroidClient.AnkiQuest.packageName) {
        return ANKIQUEST_SYNC_ACTION
    }
    return ANKIDROID_SYNC_ACTION
}

internal const val ANKIDROID_SYNC_ACTION = "com.ichi2.anki.DO_SYNC"
internal const val ANKIQUEST_SYNC_ACTION = "org.ankiquest.ankidroid.DO_SYNC"

/** Persistence seam for the pinned certificates, one per client. */
interface PinStore {
    /** SHA-256 digest pinned for [client], or null before it is chosen. */
    fun load(client: AnkiDroidClient): String?

    fun save(client: AnkiDroidClient, digest: String?)
}

/**
 * Decides whether the selected client may be called.
 *
 *   AnkiDroid: holds its authority and is signed with a release key
 *   (any key in a debuggable Hoshi).
 *   Other clients: holds its authority and is signed with the key pinned
 *   when the user chose it. Without a pin, the certificate it has now is
 *   pinned: the user chose it in the settings before this check existed.
 *
 * A changed certificate is refused until the user chooses the client again.
 */
class AnkiClientVerifier(
    private val installed: InstalledApps,
    private val pins: PinStore,
    build: AppBuild,
) {

    private val check = ProviderCheck(installed, build)

    fun verify(client: AnkiDroidClient): ProviderTrust = when (val key = client.signingKey) {
        is SigningKey.BuiltIn -> check.check(client.packageName, client.authority, key.sha256)
        SigningKey.PinnedOnChoice -> verifyPinned(client)
    }

    /** The user picked [client] in the settings: pins its current certificate unless the key is built in. */
    fun choose(client: AnkiDroidClient): ProviderTrust {
        if (client.signingKey is SigningKey.PinnedOnChoice) {
            pins.save(client, null)
        }
        return verify(client)
    }

    private fun verifyPinned(client: AnkiDroidClient): ProviderTrust {
        val pin = pins.load(client)
        if (pin != null) {
            return check.pinned(client.packageName, client.authority, pin)
        }

        // Not pinned yet: only an installed client holding its own authority gets a pin.
        val held = check.holder(client.packageName, client.authority)
        if (held != ProviderTrust.TRUSTED) {
            return held
        }
        val digest = installed.signerDigests(client.packageName).minOrNull() ?: return ProviderTrust.NOT_INSTALLED
        pins.save(client, digest)
        return ProviderTrust.TRUSTED
    }
}
