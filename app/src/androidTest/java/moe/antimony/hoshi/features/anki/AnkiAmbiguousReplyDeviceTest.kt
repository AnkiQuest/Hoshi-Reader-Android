// SPDX-License-Identifier: AGPL-3.0-or-later

package moe.antimony.hoshi.features.anki

import android.content.ContextWrapper
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import moe.antimony.hoshi.features.audio.LocalAudioRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnkiAmbiguousReplyDeviceTest {
    @Test
    fun lostReplyIsNotReplayedAcrossAndroidProcessRestart() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("ankiQueuePhase")
        val fixture = args.getString("ankiQueueFixture")
        val scratch = if (phase == null) {
            Files.createTempDirectory(context.noBackupFilesDir.toPath(), "anki-ambiguous-test").toFile()
        } else {
            require(phase in setOf("enqueue", "resume"))
            require(fixture != null && fixture.matches(Regex("[0-9a-fA-F-]{36}")))
            context.noBackupFilesDir.resolve("anki-ambiguous-test-$fixture").also {
                if (phase == "enqueue") check(it.mkdir()) else check(it.isDirectory)
            }
        }
        val storage = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir() = scratch
        }
        val deck = AnkiDeck(1, "Mining")
        val model = AnkiNoteType(2, "Basic", listOf("Front"))
        val settings = object : AnkiSettingsRepository {
            override val settings = MutableStateFlow(AnkiSettings(
                backendKind = AnkiBackendKind.AnkiConnect,
                ankiConnectUrl = "https://anki.example.com",
                allowDupes = true,
                availableDecks = listOf(deck),
                availableNoteTypes = listOf(model),
                cardFormats = listOf(AnkiCardFormat("word", "Word", selectedDeckId = deck.id, selectedNoteTypeId = model.id,
                    fieldMappings = mapOf("Front" to "{expression}"))),
            ))
            override suspend fun update(transform: (AnkiSettings) -> AnkiSettings) {
                settings.value = transform(settings.value)
            }
        }

        // Test-only durable ledger models the remote note having committed before the reply was lost.
        // No real provider calls are made. The queue uses separate private Android storage.
        val ledger = scratch.resolve("fake-remote-commits.txt")
        fun committed() = if (ledger.exists()) ledger.readLines() else emptyList()
        val transport = AnkiConnectTransport { _, body, _ ->
            val request = Json.parseToJsonElement(body).jsonObject
            when (val action = request.getValue("action").jsonPrimitive.content) {
                "version" -> """{"result":6,"error":null}"""
                "addNote" -> {
                    val note = request.getValue("params").jsonObject.getValue("note").jsonObject
                    val word = note.getValue("fields").jsonObject.getValue("Front").jsonPrimitive.content
                    assertEquals("true", note.getValue("options").jsonObject.getValue("allowDuplicate").jsonPrimitive.content)
                    val previouslyCommitted = committed()
                    ledger.appendText("$word\n")
                    if (word == "unknown" && word !in previouslyCommitted) {
                        throw IOException("test note committed; reply lost")
                    }
                    """{"result":123,"error":null}"""
                }
                else -> error("Unexpected request $action")
            }
        }
        fun repository() = AnkiRepository(
            context = storage,
            backend = AnkiDroidBackendAdapter(AndroidAnkiContentApi(storage)),
            settingsRepository = settings,
            localAudioRepository = LocalAudioRepository(scratch),
            ankiConnectBackendFactory = { endpoint, apiKey -> AnkiConnectBackend(endpoint, transport, apiKey = apiKey) },
        )

        val processMarker = scratch.resolve("fixture-pid")
        val heldIdMarker = scratch.resolve("fixture-held-id")
        var keepFixture = false
        try {
            if (phase != "resume") {
                val first = repository()
                for (word in listOf("unknown", "unsent")) {
                    assertTrue(first.mineEntry("""{"expression":"$word"}""", AnkiMiningContext(""),
                        emptyList(), emptyList(), "word"))
                }
                assertEquals(emptyList<String>(), committed())
                first.sendQueuedNotes()
                assertEquals(listOf("unknown"), committed())
                assertEquals(listOf("unknown", "unsent"), first.queuedNotes.value.map { it.word })
                assertTrue(first.queuedNotes.value.first().addStarted)
                assertFalse(first.queuedNotes.value.last().addStarted)
                heldIdMarker.writeText(first.queuedNotes.value.first().id)
            }
            if (phase == "enqueue") {
                processMarker.writeText(Process.myPid().toString())
                keepFixture = true
                return@runBlocking
            }
            if (phase == "resume") {
                assertFalse(processMarker.readText().toInt() == Process.myPid())
            }
            assertEquals(listOf("unknown"), committed())

            val restored = repository()
            restored.loadQueue()
            assertEquals(listOf("unknown", "unsent"), restored.queuedNotes.value.map { it.word })
            assertEquals(heldIdMarker.readText(), restored.queuedNotes.value.first().id)
            restored.sendQueuedNotes()
            assertEquals(listOf("unknown", "unsent"), committed())
            val held = restored.queuedNotes.value.single()
            assertTrue(held.isHeld(allowDupes = true))
            assertEquals("unknown", held.word)
            assertEquals(heldIdMarker.readText(), held.id)

            assertFalse(restored.sendQueuedNotes())
            assertEquals(listOf("unknown", "unsent"), committed())
            assertEquals(held.id, restored.queuedNotes.value.single().id)
        } finally {
            if (!keepFixture) scratch.deleteRecursively()
        }
    }
}

