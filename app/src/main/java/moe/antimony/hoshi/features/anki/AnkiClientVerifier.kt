package moe.antimony.hoshi.features.anki

import android.content.Context

/**
 * Decides whether the selected client may be called. AnkiDroid must hold its
 * authority and be signed with a release key (any key in a debuggable build).
 * kuma3 Anki has no known key, so only its authority holder is checked.
 */
class AnkiClientVerifier(installed: InstalledApps, build: AppBuild) {
    private val check = ProviderCheck(installed, build)

    fun verify(client: AnkiDroidClient): ProviderTrust = when (client) {
        AnkiDroidClient.AnkiDroid -> check.check(client.packageName, client.authority, ANKIDROID_KEYS)
        AnkiDroidClient.Kuma3 -> check.holder(client.packageName, client.authority)
    }
}

fun ankiClientVerifier(context: Context): AnkiClientVerifier {
    val app = context.applicationContext
    return AnkiClientVerifier(AndroidInstalledApps(app), appBuild(app))
}
