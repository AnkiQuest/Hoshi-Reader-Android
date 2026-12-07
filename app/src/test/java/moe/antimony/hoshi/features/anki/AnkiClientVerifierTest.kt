// SPDX-License-Identifier: AGPL-3.0-or-later

package moe.antimony.hoshi.features.anki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnkiClientVerifierTest {

    private val ankiDroid = AnkiDroidClient.AnkiDroid
    private val ankiQuest = AnkiDroidClient.AnkiQuest

    /** package → signer digests; authority → holding package. */
    private class FakeInstalled : InstalledApps {
        val signers = mutableMapOf<String, Set<String>>()
        val authorities = mutableMapOf<String, String>()

        fun install(client: AnkiDroidClient, digest: String) {
            signers[client.packageName] = setOf(digest)
            authorities[client.authority] = client.packageName
        }

        fun uninstall(client: AnkiDroidClient) {
            signers.remove(client.packageName)
            authorities.remove(client.authority)
        }

        override fun signerDigests(packageName: String) = signers[packageName].orEmpty()
        override fun authorityHolder(authority: String) = authorities[authority]
    }

    private class FakePins : PinStore {
        val pins = mutableMapOf<AnkiDroidClient, String>()
        override fun load(client: AnkiDroidClient) = pins[client]
        override fun save(client: AnkiDroidClient, digest: String?) {
            if (digest == null) {
                pins.remove(client)
            } else {
                pins[client] = digest
            }
        }
    }

    private val installed = FakeInstalled()
    private val pins = FakePins()
    private val verifier = AnkiClientVerifier(installed, pins, AppBuild.RELEASE)

    @Test
    fun `AnkiDroid with its release key is trusted without a pin`() {
        // PackageManager digests are lower-case hex.
        installed.install(ankiDroid, ANKIDROID_RELEASE_KEY.lowercase())

        assertEquals(ProviderTrust.TRUSTED, verifier.verify(ankiDroid))
        assertNull(pins.load(ankiDroid))
    }

    @Test
    fun `AnkiDroid with an unknown key is refused, even after choosing it`() {
        installed.install(ankiDroid, "evil")

        assertEquals(ProviderTrust.UNKNOWN_KEY, verifier.verify(ankiDroid))
        assertEquals(ProviderTrust.UNKNOWN_KEY, verifier.choose(ankiDroid))
    }

    @Test
    fun `debuggable Hoshi uses a self-built AnkiDroid`() {
        installed.install(ankiDroid, "self-built")
        val debug = AnkiClientVerifier(installed, pins, AppBuild.DEBUGGABLE)

        assertEquals(ProviderTrust.TRUSTED, debug.verify(ankiDroid))
    }

    @Test
    fun `choosing AnkiQuest pins its certificate`() {
        installed.install(ankiQuest, "aq")

        assertEquals(ProviderTrust.TRUSTED, verifier.choose(ankiQuest))
        assertEquals("aq", pins.load(ankiQuest))
        assertEquals(ProviderTrust.TRUSTED, verifier.verify(ankiQuest))
    }

    @Test
    fun `AnkiQuest chosen before the check existed is pinned on first use`() {
        installed.install(ankiQuest, "aq")

        assertEquals(ProviderTrust.TRUSTED, verifier.verify(ankiQuest))
        assertEquals("aq", pins.load(ankiQuest))
    }

    @Test
    fun `changed certificate is refused until AnkiQuest is chosen again`() {
        installed.install(ankiQuest, "aq")
        verifier.choose(ankiQuest)

        installed.install(ankiQuest, "other")

        assertEquals(ProviderTrust.UNKNOWN_KEY, verifier.verify(ankiQuest))
        assertEquals(ProviderTrust.UNKNOWN_KEY, verifier.verify(ankiQuest))

        assertEquals(ProviderTrust.TRUSTED, verifier.choose(ankiQuest))
        assertEquals("other", pins.load(ankiQuest))
    }

    @Test
    fun `uninstalled AnkiQuest keeps its pin`() {
        installed.install(ankiQuest, "aq")
        verifier.choose(ankiQuest)

        installed.uninstall(ankiQuest)

        assertEquals(ProviderTrust.NOT_INSTALLED, verifier.verify(ankiQuest))
        assertEquals("aq", pins.load(ankiQuest))

        // A reinstall with another key is not trusted silently.
        installed.install(ankiQuest, "other")
        assertEquals(ProviderTrust.UNKNOWN_KEY, verifier.verify(ankiQuest))
    }

    @Test
    fun `squatted AnkiQuest authority is refused and never pinned`() {
        installed.signers[ankiQuest.packageName] = setOf("aq")
        installed.authorities[ankiQuest.authority] = "com.example.squatter"

        assertEquals(ProviderTrust.WRONG_HOLDER, verifier.choose(ankiQuest))
        assertNull(pins.load(ankiQuest))
    }

    @Test
    fun `squatted authority refuses a pinned AnkiQuest`() {
        installed.install(ankiQuest, "aq")
        verifier.choose(ankiQuest)

        installed.authorities[ankiQuest.authority] = "com.example.squatter"

        assertEquals(ProviderTrust.WRONG_HOLDER, verifier.verify(ankiQuest))
    }

    @Test
    fun `not installed`() {
        for (client in AnkiDroidClient.entries) {
            assertEquals(ProviderTrust.NOT_INSTALLED, verifier.verify(client))
        }
        assertEquals(emptyMap<AnkiDroidClient, String>(), pins.pins)
    }
}
