package link.e4mc.dialtone;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.DefaultEventLoop;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class DialtoneChannelTest {
    private final DefaultEventLoop loop = new DefaultEventLoop();
    private final List<String> events = new CopyOnWriteArrayList<>();
    private final CompletableFuture<DialtoneConnection> connecting = new CompletableFuture<>();
    private final FakeTransport transport = new FakeTransport();
    private final DialtoneChannel channel = new DialtoneChannel();
    private CompletableFuture<Void> established;

    @BeforeEach
    void register() {
        channel.pipeline().addLast(new ChannelInboundHandlerAdapter() {
            @Override
            public void channelActive(ChannelHandlerContext ctx) throws Exception {
                events.add("active");
                super.channelActive(ctx);
            }

            @Override
            public void channelInactive(ChannelHandlerContext ctx) {
                events.add("inactive");
            }

            @Override
            public void channelRead(ChannelHandlerContext ctx, Object msg) {
                events.add("read " + ((ByteBuf) msg).readableBytes());
            }

            @Override
            public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
                events.add("exception " + cause.getMessage());
            }
        });
        loop.register(channel).syncUninterruptibly();
        established = channel.establish(connecting, DialtoneConnection::openStream);
    }

    @AfterEach
    void shutdown() {
        loop.shutdownGracefully(0, 1, TimeUnit.SECONDS);
    }

    /** Waits for everything queued on the event loop so far, and what that queued in turn. */
    private void settle() {
        for (int i = 0; i < 5; i++) {
            loop.submit(() -> {}).syncUninterruptibly();
        }
    }

    private void activate() {
        connecting.complete(transport);
        transport.opening.complete(transport.stream);
        established.join();
        settle();
    }

    private void assertClosed(int connections, int streams) {
        assertTrue(channel.closeFuture().awaitUninterruptibly(5000));
        settle();
        assertFalse(channel.isOpen());
        assertEquals(connections, transport.connectionCloses);
        assertEquals(streams, transport.streamCloses);
    }

    @Test
    void readsUntilThePeerLeaves() {
        activate();
        transport.reading.complete(new byte[3]);
        settle();
        transport.reading.complete(null);
        assertClosed(1, 1);
        assertEquals(List.of("active", "read 3", "inactive"), events);
    }

    @Test
    void closesLocally() {
        activate();
        channel.close().syncUninterruptibly();
        channel.close().syncUninterruptibly();
        transport.reading.completeExceptionally(new RuntimeException("closed"));
        assertClosed(1, 1);
        assertEquals(List.of("active", "inactive"), events);
    }

    @Test
    void reportsReadFailures() {
        activate();
        transport.reading.completeExceptionally(new RuntimeException("broken"));
        settle();
        assertEquals(List.of("active", "exception broken"), events);
    }

    @Test
    void failsWhenTheEndpointClosesWhileAccepting() {
        connecting.complete(null);
        assertThrows(Exception.class, established::join);
        channel.close();
        assertClosed(0, 0);
        assertEquals(List.of(), events);
    }

    @Test
    void closesBeforeConnecting() {
        assertTrue(channel.close().awaitUninterruptibly().isSuccess());
        connecting.complete(transport);
        assertThrows(Exception.class, established::join);
        assertClosed(1, 0);
        assertEquals(List.of(), events);
    }

    @Test
    void closesBeforeTheStreamIsOpen() {
        connecting.complete(transport);
        settle();
        assertTrue(channel.close().awaitUninterruptibly().isSuccess());
        transport.opening.complete(transport.stream);
        assertThrows(Exception.class, established::join);
        assertClosed(1, 1);
        assertEquals(List.of(), events);
    }

    private ChannelFuture send(byte[] data) {
        return channel.writeAndFlush(Unpooled.wrappedBuffer(data));
    }

    private static byte[] random(int size, Random random) {
        var data = new byte[size];
        random.nextBytes(data);
        return data;
    }

    @Test
    void writesEverythingInOrder() throws Exception {
        activate();
        var random = new Random(1);
        var expected = new ByteArrayOutputStream();
        var sent = new ArrayList<ChannelFuture>();
        for (int size : new int[]{1, 0, 200, 65536, 70000, 0, 200000, 3, 0}) {
            var data = random(size, random);
            expected.write(data);
            sent.add(send(data));
        }
        settle();
        var received = new ByteArrayOutputStream();
        for (int i = 0; i < transport.writes.size(); i++) {
            assertEquals(i + 1, transport.writes.size(), "only one write at a time");
            var write = transport.writes.get(i);
            assertTrue(write.data().length > 0 && write.data().length <= 65536);
            received.write(write.data());
            write.done().complete(null);
            settle();
        }
        assertArrayEquals(expected.toByteArray(), received.toByteArray());
        for (var future : sent) {
            assertTrue(future.isSuccess());
        }
    }

    @Test
    void combinesPacketsWaitingForAWrite() {
        activate();
        send(new byte[10]);
        settle();
        for (int i = 0; i < 100; i++) {
            send(new byte[10]);
        }
        settle();
        transport.writes.get(0).done().complete(null);
        settle();
        assertEquals(2, transport.writes.size());
        assertEquals(1000, transport.writes.get(1).data().length);
    }

    /** Minecraft enables compression from a write listener, and that has to happen before it sends the next packet. */
    @Test
    void acceptsDataDuringTheFlushWhileThereIsRoom() {
        activate();
        var doneDuringFlush = loop.submit(() -> {
            var first = send(new byte[10]).isSuccess();
            return first && send(new byte[1000]).isSuccess();
        }).syncUninterruptibly().getNow();
        assertTrue(doneDuringFlush);
    }

    @Test
    void reportsSuccessOnlyOnceAccepted() {
        activate();
        send(new byte[DialtoneSender.CAPACITY]);
        var sent = send(new byte[10]);
        settle();
        assertFalse(sent.isDone());
        transport.writes.get(0).done().complete(null);
        settle();
        assertTrue(sent.isSuccess());
    }


    @Test
    void failsUnacceptedWritesWhenClosed() {
        activate();
        send(new byte[DialtoneSender.CAPACITY]);
        var buffers = List.of(Unpooled.buffer().writeZero(10), Unpooled.buffer().writeZero(10));
        var sent = buffers.stream().map(channel::writeAndFlush).toList();
        settle();
        channel.close().syncUninterruptibly();
        settle();
        for (int i = 0; i < 2; i++) {
            assertNotNull(sent.get(i).cause());
            assertEquals(0, buffers.get(i).refCnt());
        }
        assertEquals(List.of("active", "inactive"), events);
    }

    @Test
    void deliversAcceptedDataBeforeClosing() {
        activate();
        send(new byte[10]);
        send(new byte[20]).addListener(ChannelFutureListener.CLOSE);
        assertTrue(channel.closeFuture().awaitUninterruptibly(5000));
        settle();
        assertEquals(0, transport.connectionCloses);
        transport.writes.get(0).done().complete(null);
        settle();
        assertEquals(20, transport.writes.get(1).data().length);
        assertEquals(0, transport.connectionCloses);
        transport.writes.get(1).done().complete(null);
        assertClosed(1, 1);
        assertEquals(List.of("active", "inactive"), events);
    }

    @Test
    void doesNotWaitForeverToDeliverData() throws Exception {
        activate();
        send(new byte[10]);
        send(new byte[10]);
        channel.close().syncUninterruptibly();
        assertEquals(0, transport.connectionCloses);
        Thread.sleep(5500);
        assertClosed(1, 1);
        transport.writes.get(0).done().complete(null);
        assertClosed(1, 1);
        assertEquals(1, transport.writes.size());
    }

    @Test
    void doesNotWaitForPeersThatLeft() {
        activate();
        send(new byte[10]);
        settle();
        transport.reading.complete(null);
        assertClosed(1, 1);
    }


    @Test
    void closesWhenAWriteFails() {
        activate();
        send(new byte[DialtoneSender.CAPACITY]);
        var unaccepted = send(new byte[10]);
        settle();
        transport.writes.get(0).done().completeExceptionally(new RuntimeException("broken"));
        assertClosed(1, 1);
        assertNotNull(unaccepted.cause());
        assertEquals(1, transport.writes.size());
    }



    @Test
    void mayWriteFromAWriteListener() {
        activate();
        send(new byte[10]).addListener(ignored -> send(new byte[20]));
        settle();
        transport.writes.get(0).done().complete(null);
        settle();
        assertEquals(2, transport.writes.size());
        assertEquals(20, transport.writes.get(1).data().length);
    }

    @Test
    void rejectsOtherMessages() {
        activate();
        var sent = channel.writeAndFlush("text").awaitUninterruptibly();
        assertInstanceOf(UnsupportedOperationException.class, sent.cause());
        assertTrue(channel.isOpen());
    }

    @Test
    void aStalledPeerDoesNotDelayOthersOnTheSameEventLoop() {
        activate();
        send(new byte[10]);
        settle();
        var otherTransport = new FakeTransport();
        var other = new DialtoneChannel();
        loop.register(other).syncUninterruptibly();
        otherTransport.opening.complete(otherTransport.stream);
        other.establish(CompletableFuture.completedFuture(otherTransport), DialtoneConnection::openStream).join();
        var sent = other.writeAndFlush(Unpooled.wrappedBuffer(new byte[5]));
        settle();
        otherTransport.writes.get(0).done().complete(null);
        assertTrue(sent.awaitUninterruptibly(5000) && sent.isSuccess());
        assertFalse(transport.writes.get(0).done().isDone());
    }

    @Test
    void stopsBeingWritableUntilThePeerCatchesUp() {
        activate();
        assertTrue(channel.isWritable());
        send(new byte[DialtoneSender.CAPACITY]);
        settle();
        assertTrue(channel.isWritable());
        send(new byte[channel.config().getWriteBufferHighWaterMark() + 1]);
        settle();
        assertFalse(channel.isWritable());
        for (int i = 0; i < transport.writes.size(); i++) {
            transport.writes.get(i).done().complete(null);
            settle();
        }
        assertTrue(channel.isWritable());
    }
}
