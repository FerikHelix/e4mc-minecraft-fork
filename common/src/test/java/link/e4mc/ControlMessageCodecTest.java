package link.e4mc;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ControlMessageCodecTest {
    private static final String PREFIX = "{\"kind\":\"request_message_broadcast\",\"message\":\"";

    private static String text(int payloadSize) {
        return "x".repeat(payloadSize - PREFIX.length() - 2);
    }

    /** Encoded the way the relay does: a single unsigned length byte. */
    private static ByteBuf frame(int payloadSize) {
        byte[] json = (PREFIX + text(payloadSize) + "\"}").getBytes(StandardCharsets.UTF_8);
        assertEquals(payloadSize, json.length);
        return Unpooled.buffer().writeByte(json.length).writeBytes(json);
    }

    private static void assertBroadcast(EmbeddedChannel channel, int payloadSize) {
        Object message = channel.readInbound();
        var broadcast = assertInstanceOf(ControlMessageCodec.RequestMessageBroadcastMessageClientbound.class, message);
        assertEquals(text(payloadSize), broadcast.message);
    }

    @ParameterizedTest
    @ValueSource(ints = {60, 127, 128, 200, 255})
    void decodesEveryLength(int size) {
        var channel = new EmbeddedChannel(new ControlMessageCodec());
        channel.writeInbound(frame(size));
        assertBroadcast(channel, size);
        assertNull(channel.readInbound());
        assertTrue(channel.isOpen());
    }

    @Test
    void ignoresEmptyMessages() {
        var channel = new EmbeddedChannel(new ControlMessageCodec());
        channel.writeInbound(Unpooled.buffer().writeByte(0), frame(60));
        assertBroadcast(channel, 60);
        assertNull(channel.readInbound());
    }

    @Test
    void waitsForSplitMessages() {
        var channel = new EmbeddedChannel(new ControlMessageCodec());
        ByteBuf frame = frame(200);
        while (frame.readableBytes() > 1) {
            channel.writeInbound(frame.readBytes(1));
            assertNull(channel.readInbound());
        }
        channel.writeInbound(frame);
        assertBroadcast(channel, 200);
        assertNull(channel.readInbound());
    }

    @Test
    void decodesSeveralMessagesFromOneRead() {
        var channel = new EmbeddedChannel(new ControlMessageCodec());
        channel.writeInbound(Unpooled.wrappedBuffer(frame(200), frame(70)));
        assertBroadcast(channel, 200);
        assertBroadcast(channel, 70);
        assertNull(channel.readInbound());
    }

    @Test
    void encodesLengthsAsVarInts() {
        var channel = new EmbeddedChannel(new ControlMessageCodec());
        channel.writeOutbound(new ControlMessageCodec.DialtoneRegisterTicketMessageServerbound("t".repeat(300)));
        ByteBuf out = channel.readOutbound();
        int size = (out.readByte() & 0x7F) | (out.readByte() << 7);
        assertEquals(size, out.readableBytes());
        out.release();
    }
}
