package labs.cerberus.plugins.bridge

import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.*

// The optional public contract, tested independently from the pinned older compile API.
interface SpeakerApi {
    fun getSupportsSpeakerNames(): Boolean
    fun participantNames(): Map<Int, String>
    fun setNickname(nickname: String)
}
class SpeakerTest {
    @Test fun `decoded speech refreshes activity while silence muted invalid stale and self audio do not`() {
        var now = 0L
        val activity = SpeakerActivity { now }
        val mix = AudioMixer(7, heard = activity::heard, clock = { now })
        val speech = BridgeEncoder().encode(tone())
        val silence = BridgeEncoder().encode(ShortArray(SAMPLES))
        mix.offer(7, speech); mix.offer(8, silence); mix.offer(9, byteArrayOf(3)); mix.mix(100)
        assertTrue(activity.active().isEmpty())
        mix.offer(10, speech); mix.mix(0); assertTrue(activity.active().isEmpty())
        mix.offer(11, speech); now += 200_000_000L; mix.mix(100); assertTrue(activity.active().isEmpty())
        mix.offer(12, speech); mix.offer(13, speech); mix.mix(100); assertEquals(listOf(12L, 13L), activity.active())
        now += 1_500_000_000L; assertTrue(activity.active().isEmpty())
        repeat(100) { activity.heard(it.toLong()) }; assertEquals(64, activity.active().size)
        activity.clear(); assertTrue(activity.active().isEmpty())
    }
    @Test fun `relay reports only the audible remote speakers for each direction and clears on disconnect`() {
        val ts = FakeTs(); val discord = FakeDiscord()
        AudioRelay(ts, discord, { BridgeSettings() }).use { relay ->
            val speech = BridgeEncoder().encode(tone())
            ts.listener!!(7, speech); ts.listener!!(10, speech)
            discord.listener(8, speech, 1); discord.listener(11, speech, 1)
            relay.tick()
            assertEquals(listOf(10L), relay.tsActivity.active()); assertEquals(listOf(11L), relay.discordActivity.active())
            discord.connected = false; relay.tick()
            assertTrue(relay.tsActivity.active().isEmpty()); assertTrue(relay.discordActivity.active().isEmpty())
        }
    }
    @Test fun `labels preserve Unicode limit length remove controls and account for simultaneous speakers`() {
        assertNull(speakerLabel("TS: ", emptyList(), 32))
        assertEquals("Discord: Alex", speakerLabel("Discord: ", listOf("Alex"), 30))
        assertEquals("TS: Alex / Kelvin +1", speakerLabel("TS: ", listOf("Alex", "Kelvin", "Third"), 32))
        val label = speakerLabel("Discord: ", listOf("😀".repeat(40), "B".repeat(40), "Third"), 30)!!
        assertTrue(label.codePointCount(0, label.length) <= 30)
        assertFalse(label.any { it == '\uFFFD' }); assertTrue(label.endsWith(" +1"))
        assertEquals("TS: Alex", speakerLabel("TS: ", listOf("\u202eAl\nex\u0000"), 32))
        assertEquals("TS: ?", speakerLabel("TS: ", listOf("\n"), 32))
    }
    @Test fun `slow nickname requests are bounded coalesced and restored in order on close`() {
        var now = 0L
        val calls = mutableListOf<String?>(); val responses = mutableListOf<CompletableFuture<Unit>>()
        val display = NicknameDisplay(5_000_000_000L, { calls += it; CompletableFuture<Unit>().also(responses::add) }, { now })
        display.refresh("TS: Alex")
        repeat(10000) { display.refresh("TS: Other $it") }
        assertEquals(listOf<String?>("TS: Alex"), calls)
        responses[0].complete(Unit)
        display.refresh("TS: Kelvin"); assertEquals(1, calls.size)
        now = 5_000_000_000L; display.refresh("TS: Latest")
        assertEquals(listOf<String?>("TS: Alex", "TS: Latest"), calls)
        val restored = display.restore(); assertFalse(restored.isDone)
        display.refresh("TS: Stale"); responses[1].complete(Unit)
        assertEquals(listOf("TS: Alex", "TS: Latest", null), calls)
        responses[2].complete(Unit); restored.get(1, TimeUnit.SECONDS)
        display.close(); assertEquals(3, calls.size)
    }
    @Test fun `nickname errors back off without blocking audio and idle restores the name`() {
        var now = 0L; val calls = mutableListOf<String?>()
        val display = NicknameDisplay(2_000_000_000L, {
            calls += it
            if (calls.size == 1) CompletableFuture.failedFuture<Unit>(IllegalStateException("refused"))
            else CompletableFuture.completedFuture(Unit)
        }, { now })
        display.refresh("Discord: Alex"); assertTrue(display.failed)
        now = 29_000_000_000L; display.refresh("Discord: Alex"); assertEquals(1, calls.size)
        now = 30_000_000_000L; display.refresh("Discord: Alex"); assertFalse(display.failed)
        now += 2_000_000_000L; display.refresh(null)
        assertEquals(listOf("Discord: Alex", "Discord: Alex", null), calls)
        var untouched = 0
        NicknameDisplay(1, { untouched++; CompletableFuture.completedFuture(Unit) }).close()
        assertEquals(0, untouched)
    }
    @Test fun `optional framework API resolves public methods and executes updates outside caller thread`() {
        val onThread = AtomicReference<String>(); val observedNickname = AtomicReference<String>()
        val ts = object : labs.cerberus.ts.voice.VoiceConnection by FakeTs(), SpeakerApi {
            override fun getSupportsSpeakerNames() = true
            override fun participantNames() = mapOf(12 to "Kelvin")
            override fun setNickname(nickname: String) { observedNickname.set(nickname); onThread.set(Thread.currentThread().name) }
        }
        TeamSpeakSpeakerTarget(ts, SpeakerApi::class.java).use { target ->
            assertTrue(target.available); assertEquals("Kelvin", target.name(12)); assertEquals("#13", target.name(13))
            target.update("Discord: Alex", "Bridge").toCompletableFuture().get(2, TimeUnit.SECONDS)
            assertEquals("Discord: Alex", observedNickname.get()); assertEquals("discord-bridge-ts-name", onThread.get())
            target.update(null, "Bridge").toCompletableFuture().get(2, TimeUnit.SECONDS); assertEquals("Bridge", observedNickname.get())
        }
        TeamSpeakSpeakerTarget(FakeTs()).use { assertFalse(it.available); assertEquals("#12", it.name(12)) }
    }
    @Test fun `both channel labels use remote names with the actual updated Framework interface`() {
        val api = labs.cerberus.ts.voice.VoiceConnection::class.java
        if (api.methods.none { it.name == "getSupportsSpeakerNames" }) {
            assertNotEquals("true", System.getProperty("speaker.api.required"), "Updated Framework speaker API required for integration run")
            return
        }
        val tsLabel = AtomicReference<String>(); val discordLabel = AtomicReference<String?>()
        val updated = CountDownLatch(1)
        val ts = java.lang.reflect.Proxy.newProxyInstance(api.classLoader, arrayOf(api)) { _, method, args ->
            when (method.name) {
                "isConnected", "getSupportsSpeakerNames" -> true
                "participantNames" -> mapOf(12 to "Kelvin")
                "setNickname" -> { tsLabel.set(args[0] as String); updated.countDown(); null }
                else -> error("Unexpected call ${method.name}")
            }
        } as labs.cerberus.ts.voice.VoiceConnection
        val discord = object : DiscordPort by FakeDiscord() {
            override val canDisplaySpeakers = true
            override fun speakerName(id: Long) = if (id == 13L) "Alex" else "Unknown"
            override fun displaySpeakers(label: String?): CompletionStage<*> {
                discordLabel.set(label); return CompletableFuture.completedFuture(Unit)
            }
        }
        val a = SpeakerActivity().apply { heard(12) }; val b = SpeakerActivity().apply { heard(13) }
        SpeakerDisplay(ts, discord, { BridgeSettings() }, a, b).use { display ->
            display.tick(); assertTrue(updated.await(2, TimeUnit.SECONDS))
            assertEquals("Discord: Alex", tsLabel.get()); assertEquals("TS: Kelvin", discordLabel.get())
            assertTrue(display.warnings().isEmpty())
        }
        assertEquals("Discord Bridge", tsLabel.get()); assertNull(discordLabel.get())
    }
    @Test fun `older framework and missing Discord nickname permission produce explicit warnings`() {
        var settings = BridgeSettings()
        SpeakerDisplay(FakeTs(), FakeDiscord(), { settings }, SpeakerActivity(), SpeakerActivity()).use { display ->
            assertEquals(listOf("FRAMEWORK_SPEAKER_NAMES_UNAVAILABLE", "DISCORD_NICKNAME_PERMISSION_MISSING"), display.warnings())
            settings = settings.copy(speakerNames = false); assertTrue(display.warnings().isEmpty()); display.tick()
        }
    }
}
