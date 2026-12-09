// SPDX-License-Identifier: AGPL-3.0-or-later

package moe.antimony.hoshi.features.anki

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnkiClientManifestTest {

    /** Without these, Android hides the client (package visibility) or never shows its permission dialog. */
    @Test
    fun `manifest declares every client`() {
        // Gradle runs unit tests from the module directory.
        val manifest = File("src/main/AndroidManifest.xml").readText()

        for (client in AnkiDroidClient.entries) {
            assertTrue(client.readWritePermission, manifest.contains("<uses-permission android:name=\"${client.readWritePermission}\""))
            assertTrue(client.packageName, manifest.contains("<package android:name=\"${client.packageName}\""))
            assertTrue(client.authority, manifest.contains("<provider android:authorities=\"${client.authority}\""))
        }
    }

    /** Every AnkiQuest build installs as org.ankiquest.ankidroid. */
    @Test
    fun `AnkiQuest is org dot ankiquest`() {
        val client = AnkiDroidClient.AnkiQuest

        assertEquals("org.ankiquest.ankidroid", client.packageName)
        assertEquals("org.ankiquest.ankidroid.flashcards", client.authority)
        assertEquals("org.ankiquest.ankidroid.permission.READ_WRITE_DATABASE", client.readWritePermission)
        assertEquals(SigningKey.PinnedOnChoice, client.signingKey)
        assertEquals(SigningKey.BuiltIn(ANKIDROID_KEYS), AnkiDroidClient.AnkiDroid.signingKey)
    }
}
