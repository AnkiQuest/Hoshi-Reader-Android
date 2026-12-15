// SPDX-License-Identifier: AGPL-3.0-or-later

package moe.antimony.hoshi.features.anki

import android.content.Context
import androidx.core.content.edit

/** [PinStore] in SharedPreferences: synchronous, read before every provider call. */
class PrefsPinStore(context: Context) : PinStore {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(client: AnkiDroidClient): String? = prefs.getString(client.name, null)

    override fun save(client: AnkiDroidClient, digest: String?) {
        prefs.edit { putString(client.name, digest) }
    }

    private companion object {
        const val PREFS = "anki_client_pins"
    }
}

/** The verifier for this device's installed apps and Hoshi's own build. */
fun ankiClientVerifier(context: Context): AnkiClientVerifier {
    val app = context.applicationContext
    return AnkiClientVerifier(AndroidInstalledApps(app), PrefsPinStore(app), appBuild(app))
}
