package labs.cerberus.plugins.bridge

import moe.kyokobot.libdave.NativeDaveFactory
import moe.kyokobot.libdave.Codec
import moe.kyokobot.libdave.MediaType
import kotlin.test.*

class DaveNativeTest {
    @Test fun `native DAVE library loads on this platform creates MLS session and frees native handles`() {
        NativeDaveFactory.ensureAvailable()
        val factory = NativeDaveFactory()
        assertTrue(factory.maxSupportedProtocolVersion() >= 1)
        factory.createSession("offline-fixture", "", { _, _ -> }).use { session ->
            session.init(1, 12345678901234567L, "12345678901234568")
            assertEquals(1, session.protocolVersion)
            assertTrue(session.marshalledKeyPackage.isNotEmpty())
            session.reset()
        }
        // This checks the JNI media calls only, not a Discord MLS handshake.
        factory.createEncryptor().use { encoder ->
            encoder.setPassthroughMode(true); encoder.assignSsrcToCodec(1, Codec.OPUS)
            val frame = BridgeEncoder().encode(tone()); val out = ByteArray(frame.size + 256)
            val size = encoder.encrypt(MediaType.AUDIO, 1, frame, out)
            assertEquals(frame.size, size); assertContentEquals(frame, out.copyOf(size))
        }
        factory.createDecryptor().use { }
    }
}
