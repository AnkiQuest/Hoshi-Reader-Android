package moe.antimony.hoshi.features.anki

import org.junit.Assert.assertEquals
import org.junit.Test

class AnkiClientVerifierTest {
    /** package → signer digests; authority → holding package. */
    private class FakeInstalled : InstalledApps {
        val signers = mutableMapOf<String, Set<String>>()
        val authorities = mutableMapOf<String, String>()

        fun install(client: AnkiDroidClient, digest: String) {
            signers[client.packageName] = setOf(digest)
            authorities[client.authority] = client.packageName
        }

        override fun signerDigests(packageName: String) = signers[packageName].orEmpty()
        override fun authorityHolder(authority: String) = authorities[authority]
    }

    private val installed = FakeInstalled()
    private val verifier = AnkiClientVerifier(installed, AppBuild.RELEASE)

    @Test fun ankiDroidNeedsItsReleaseKey() {
        installed.install(AnkiDroidClient.AnkiDroid, ANKIDROID_RELEASE_KEY.lowercase())
        assertEquals(ProviderTrust.TRUSTED, verifier.verify(AnkiDroidClient.AnkiDroid))

        installed.install(AnkiDroidClient.AnkiDroid, "self-built")
        assertEquals(ProviderTrust.UNKNOWN_KEY, verifier.verify(AnkiDroidClient.AnkiDroid))
        assertEquals(ProviderTrust.TRUSTED, AnkiClientVerifier(installed, AppBuild.DEBUGGABLE).verify(AnkiDroidClient.AnkiDroid))
    }

    @Test fun kumaOnlyNeedsToHoldItsAuthority() {
        installed.install(AnkiDroidClient.Kuma3, "any")
        assertEquals(ProviderTrust.TRUSTED, verifier.verify(AnkiDroidClient.Kuma3))

        installed.authorities[AnkiDroidClient.Kuma3.authority] = "com.example.squatter"
        assertEquals(ProviderTrust.WRONG_HOLDER, verifier.verify(AnkiDroidClient.Kuma3))
    }

    @Test fun notInstalled() {
        for (client in AnkiDroidClient.entries) {
            assertEquals(ProviderTrust.NOT_INSTALLED, verifier.verify(client))
        }
    }
}
