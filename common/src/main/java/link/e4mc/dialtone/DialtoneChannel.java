package link.e4mc.dialtone;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.util.internal.StringUtil;
import link.e4mc.iroh.Endpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.net.SocketAddress;
import java.nio.channels.ClosedChannelException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

public class DialtoneChannel extends AbstractChannel {
    private static final Logger LOGGER = LoggerFactory.getLogger("e4mc");
    private static final int LINGER_SECONDS = 5;
    private static final ChannelMetadata METADATA = new ChannelMetadata(false);
    private final ChannelConfig config = new DefaultChannelConfig(this);
    private volatile Endpoint endpoint;
    private volatile DialtoneConnection connection;
    private volatile DialtoneStream stream;
    private volatile boolean closed = false;
    private final DialtoneSender.Listener senderListener = new DialtoneSender.Listener() {
        @Override
        public void onProgress() {
            ((DialtoneUnsafe) unsafe()).flush0();
        }

        @Override
        public void onFailure(Throwable cause) {
            LOGGER.debug("Failed to write to a Dialtone connection, closing it", cause);
            close();
        }
    };
    // Only used on the event loop
    private boolean readInFlight = false;
    private DialtoneSender sender;

    public DialtoneChannel() {
        super(null);
    }

    DialtoneChannel(DialtoneServerChannel parent) {
        super(parent);
    }

    public byte[] exportKeyingMaterial(byte[] label, byte[] context, int length) {
        return connection.exportKeyingMaterial(label, context, length);
    }

    public String debugInfo() {
        var connection = this.connection;
        return connection == null ? "not connected" : connection.debugInfo();
    }

    /**
     * Makes the channel active once both the connection and its stream are there. If the channel is closed before that,
     * whatever still arrives is closed too.
     */
    CompletableFuture<Void> establish(
            CompletableFuture<DialtoneConnection> connecting,
            Function<DialtoneConnection, CompletableFuture<DialtoneStream>> streamOpener
    ) {
        return connecting.thenComposeAsync(conn -> {
            if (conn == null) {
                // Iroh accepts nothing instead of failing when the endpoint closes
                return CompletableFuture.failedFuture(new ClosedChannelException());
            }
            if (closed) {
                conn.close();
                return CompletableFuture.failedFuture(new ClosedChannelException());
            }
            connection = conn;
            return streamOpener.apply(conn);
        }, eventLoop()).thenAcceptAsync(opened -> {
            if (closed) {
                opened.close();
                throw new CompletionException(new ClosedChannelException());
            }
            sender = new DialtoneSender(opened, eventLoop(), senderListener);
            stream = opened;
            pipeline().fireChannelActive();
        }, eventLoop());
    }

    @Override
    protected AbstractUnsafe newUnsafe() {
        return new DialtoneUnsafe();
    }

    @Override
    protected boolean isCompatible(EventLoop loop) {
        return true;
    }

    @Override
    protected SocketAddress localAddress0() {
        if (parent() != null) {
            return parent().localAddress();
        }
        return endpoint == null ? null : new DialtoneAddress(endpoint.address());
    }

    @Override
    protected SocketAddress remoteAddress0() {
        var connection = this.connection;
        return connection == null ? null : new DialtoneAddress(connection.peerAddress());
    }

    @Override
    protected void doBind(SocketAddress localAddress) {
        throw new UnsupportedOperationException();
    }

    @Override
    protected void doDisconnect() {
        doClose();
    }

    // Netty fires channelInactive and completes the close future, so always close through close() instead of calling this
    @Override
    protected void doClose() {
        closed = true;
        var stream = this.stream;
        var connection = this.connection;
        this.stream = null;
        this.connection = null;
        if (stream == null) {
            if (connection != null) {
                connection.close();
            }
            return;
        }
        // Accepted data still has to arrive, such as the reason for a disconnect. But don't wait forever for the peer
        sender.whenDrained(() -> {
            stream.close();
            connection.close();
        });
        try {
            eventLoop().schedule(sender::giveUp, LINGER_SECONDS, TimeUnit.SECONDS);
        } catch (RejectedExecutionException e) {
            // The event loop is shutting down, so completed writes wouldn't be noticed either
            sender.giveUp();
        }
    }

    @Override
    protected void doBeginRead() {
        var stream = this.stream;
        if (stream == null || readInFlight) {
            return;
        }
        readInFlight = true;
        stream.read(65536).whenComplete((arr, t) -> eventLoop().execute(() -> {
            readInFlight = false;
            if (closed) {
                return;
            }
            if (t != null) {
                pipeline().fireExceptionCaught(t);
            } else if (arr == null) {
                // The peer is gone, so there's no use in waiting for it to receive the rest
                sender.giveUp();
                close();
            } else {
                pipeline().fireChannelRead(Unpooled.wrappedBuffer(arr));
                pipeline().fireChannelReadComplete();
            }
        }));
    }

    @Override
    protected Object filterOutboundMessage(Object msg) {
        if (msg instanceof ByteBuf) {
            return msg;
        }
        throw new UnsupportedOperationException("unsupported message type: " + StringUtil.simpleClassName(msg));
    }

    @Override
    protected void doWrite(ChannelOutboundBuffer in) {
        // What doesn't fit stays in the outbound buffer, which makes the channel unwritable if it becomes too much
        while (in.current() instanceof ByteBuf buf) {
            int length = buf.readableBytes();
            int accepted = sender.offer(buf);
            if (accepted < length) {
                in.removeBytes(accepted);
                break;
            }
            sender.send();
            in.remove();
        }
        sender.send();
    }

    @Override
    public ChannelConfig config() {
        return config;
    }

    @Override
    public boolean isOpen() {
        return !closed;
    }

    @Override
    public boolean isActive() {
        return stream != null && !closed;
    }

    @Override
    public ChannelMetadata metadata() {
        return METADATA;
    }

    private class DialtoneUnsafe extends AbstractUnsafe {
        // Makes it accessible to the channel
        @Override
        protected void flush0() {
            super.flush0();
        }

        @Override
        public void connect(SocketAddress remoteAddress, SocketAddress localAddress, ChannelPromise promise) {
            if (!promise.setUncancellable() || !ensureOpen(promise)) {
                return;
            }

            try {
                if (remoteAddress instanceof DialtoneAddress dialtoneAddress) {
                    var connecting = DialtoneAmbientSession.INSTANCE
                            .endpoint()
                            .thenCompose(started -> {
                                endpoint = started;
                                return started.connect(dialtoneAddress.actualAddress, DialtoneAmbientSession.ALPN);
                            })
                            .thenApply(DialtoneConnection::of);
                    establish(connecting, DialtoneConnection::openStream).whenComplete((nothing, t) -> {
                        if (t == null) {
                            safeSetSuccess(promise);
                        } else {
                            var cause = t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
                            safeSetFailure(promise, annotateConnectException(cause, remoteAddress));
                        }
                    });
                } else {
                    throw new UnsupportedOperationException();
                }
            } catch (Throwable t) {
                safeSetFailure(promise, annotateConnectException(t, remoteAddress));
            }
        }
    }
}
