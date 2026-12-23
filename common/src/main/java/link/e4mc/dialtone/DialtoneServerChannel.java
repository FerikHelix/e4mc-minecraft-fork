package link.e4mc.dialtone;

import io.netty.channel.*;
import link.e4mc.E4mcClient;
import link.e4mc.iroh.Endpoint;
import link.e4mc.iroh.Resolvable;

import java.net.SocketAddress;

public class DialtoneServerChannel extends AbstractServerChannel {
    private final ChannelConfig config = new DefaultChannelConfig(this);
    private volatile Endpoint endpoint;
    private volatile DialtoneDispatcher dispatcher;
    private volatile boolean closed = false;

    /** Takes ownership of the endpoint. */
    public DialtoneServerChannel(Endpoint endpoint) {
        this.endpoint = endpoint;
    }

    @Override
    protected boolean isCompatible(EventLoop loop) {
        return true;
    }

    @Override
    protected SocketAddress localAddress0() {
        var endpoint = this.endpoint;
        return endpoint == null ? null : new DialtoneAddress(endpoint.address());
    }

    @Override
    protected void doBind(SocketAddress localAddress) {
        this.dispatcher = new DialtoneDispatcher(endpoint, "Dialtone Server Dispatcher");
        this.dispatcher.start();
        endpoint.watchAddress(new Resolvable<>() {
            @Override
            public void resolve(String addr) {
                if (addr != null) {
                    E4mcClient.LOGGER.info("got new session ticket");
                    pipeline().fireUserEventTriggered(new DialtoneAddress(addr));
                }
            }

            @Override
            public void reject(Throwable throwable) {
            }
        });
    }

    @Override
    protected void doClose() {
        closed = true;
        var endpoint = this.endpoint;
        this.endpoint = null;
        if (endpoint == null) {
            return;
        }
        if (dispatcher != null) {
            dispatcher.shutdown(endpoint::closeAsync, endpoint::close);
        } else {
            // Never bound, so nothing would deliver the result of closing it asynchronously
            var thread = new Thread(endpoint::close, "Dialtone Server Close");
            thread.setDaemon(true);
            thread.start();
        }
    }

    @Override
    protected void doBeginRead() {
        var endpoint = this.endpoint;
        if (endpoint == null) {
            return;
        }
        endpoint.accept().whenComplete((pending, t) -> eventLoop().execute(() -> {
            if (t != null) {
                if (!closed) {
                    pipeline().fireExceptionCaught(t);
                }
                return;
            }
            if (closed) {
                pending.thenAccept(conn -> {
                    if (conn != null) {
                        conn.close(0, new byte[0]);
                    }
                });
                return;
            }
            E4mcClient.LOGGER.info("preconn accepted, dialtone child registered");
            var channel = new DialtoneChannel(this);
            // On the event loop this registers the child before returning, which it needs for the callbacks below
            pipeline().fireChannelRead(channel);
            pipeline().fireChannelReadComplete();
            channel.establish(pending.thenApply(conn -> conn == null ? null : DialtoneConnection.of(conn)), DialtoneConnection::acceptStream)
                    .exceptionally(e -> {
                        if (!closed) {
                            E4mcClient.LOGGER.warn("Failed to accept a Dialtone connection", e);
                        }
                        channel.close();
                        return null;
                    });
        }));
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
        return dispatcher != null && !closed;
    }
}
