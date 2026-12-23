package link.e4mc.dialtone;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Sends data over a stream without ever waiting for it, playing the role that the kernel's send buffer has for TCP.
 * Minecraft depends on that: it only enables compression once the packet announcing it was written, and assumes that
 * to be the case before it sends the next one. So data has to be accepted right away, for as long as there's room.
 * <p>
 * Everything here must be called on the event loop.
 */
class DialtoneSender {
    static final int CAPACITY = 256 * 1024;
    static final int MAX_WRITE_SIZE = 64 * 1024;

    interface Listener {
        /** There is room again. */
        void onProgress();

        /** Part of the data may have been sent, so nothing else can be sent anymore. */
        void onFailure(Throwable cause);
    }

    private final DialtoneStream stream;
    private final Executor eventLoop;
    private final Listener listener;
    private final ByteBuf waiting = Unpooled.buffer();
    private int inFlight = 0;
    private boolean failed = false;
    private Runnable onDrained = null;

    DialtoneSender(DialtoneStream stream, Executor eventLoop, Listener listener) {
        this.stream = stream;
        this.eventLoop = eventLoop;
        this.listener = listener;
    }

    /** @return how many bytes were accepted, starting at the reader index, which isn't changed */
    int offer(ByteBuf data) {
        int length = Math.min(data.readableBytes(), CAPACITY - inFlight - waiting.readableBytes());
        waiting.writeBytes(data, data.readerIndex(), length);
        return length;
    }

    /** Starts sending what was offered, unless an earlier write is still in flight. In that case it'll be sent after it. */
    void send() {
        if (inFlight > 0 || failed || !waiting.isReadable()) {
            return;
        }
        byte[] data = new byte[Math.min(waiting.readableBytes(), MAX_WRITE_SIZE)];
        waiting.readBytes(data).discardReadBytes();
        inFlight = data.length;
        CompletableFuture<Void> writing;
        try {
            writing = stream.write(data);
        } catch (Throwable t) {
            writing = CompletableFuture.failedFuture(t);
        }
        writing.whenCompleteAsync((ignored, t) -> finish(t), eventLoop);
    }

    private void finish(Throwable failure) {
        inFlight = 0;
        failed |= failure != null;
        send();
        if (onDrained != null) {
            if (inFlight == 0) {
                runOnDrained();
            }
        } else if (failed) {
            listener.onFailure(failure);
        } else {
            listener.onProgress();
        }
    }

    /** Runs the action once all accepted data was sent or can't be sent anymore. The listener isn't called anymore. */
    void whenDrained(Runnable action) {
        onDrained = action;
        if (inFlight == 0 || failed) {
            runOnDrained();
        }
    }

    /** Stops sending. An action given to {@link #whenDrained} no longer waits for what was accepted. */
    void giveUp() {
        failed = true;
        if (onDrained != null) {
            runOnDrained();
        }
    }

    private void runOnDrained() {
        var action = onDrained;
        onDrained = () -> {};
        action.run();
    }
}
