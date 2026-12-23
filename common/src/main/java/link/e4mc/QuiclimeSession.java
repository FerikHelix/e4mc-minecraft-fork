package link.e4mc;

import com.google.gson.Gson;
import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.*;
import io.netty.channel.epoll.EpollDatagramChannel;
import io.netty.channel.epoll.EpollEventLoopGroup;
import io.netty.channel.epoll.EpollIoHandler;
import io.netty.channel.kqueue.KQueueDatagramChannel;
import io.netty.channel.kqueue.KQueueEventLoopGroup;
import io.netty.channel.kqueue.KQueueIoHandler;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.DatagramChannel;
import io.netty.channel.socket.nio.NioDatagramChannel;
import io.netty.incubator.codec.quic.*;
import link.e4mc.dialtone.DialtoneAddress;
import link.e4mc.dialtone.DialtoneAmbientSession;
import link.e4mc.dialtone.DialtoneServerChannel;
import link.e4mc.iroh.Endpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class QuiclimeSession implements SessionSlot.Session<QuiclimeSession> {
    private static final Gson gson = new Gson();
    private static final Logger LOGGER = LoggerFactory.getLogger(E4mcClient.MOD_ID);
    final ChannelHandler handler;

    private final SessionLifecycle lifecycle = new SessionLifecycle();
    private final HostNotifier notifier;

    static class BrokerResponse {
        String id;
        String host;
        int port;
    }

    final EventLoopGroup group;

    public QuiclimeSession(ChannelHandler handler, EventLoopGroup group) {
        this(handler, group, new ChatHostNotifier());
    }

    QuiclimeSession(ChannelHandler handler, EventLoopGroup group, HostNotifier notifier) {
        this.handler = handler;
        this.group = group;
        this.notifier = notifier;
    }

    @Override
    public QuiclimeSession fresh() {
        return new QuiclimeSession(handler, group, notifier);
    }

    SessionLifecycle.State state() {
        return lifecycle.state();
    }

    Throwable failureCause() {
        return lifecycle.failureCause();
    }

    @Override
    public boolean isStopping() {
        return lifecycle.isStopping();
    }

    @Override
    public void startAsync() {
        var thread = new Thread(this::start, "e4mc_minecraft-init");
        thread.setDaemon(true);
        thread.start();
    }

    private static BrokerResponse getRelay() throws Exception {
        if (Config.INSTANCE.useBroker.value()) {
            var uri = new URI(Config.INSTANCE.brokerUrl.value());
            LOGGER.info("broker req: {}", uri);
            var response = Http.get(uri, "Accept", "application/json");
            LOGGER.info("broker resp: {}", response);
            if (response.statusCode() != 200) {
                throw new RuntimeException();
            }
            return gson.fromJson(response.body(), BrokerResponse.class);
        } else {
            var resp = new BrokerResponse();
            resp.id = "custom";
            resp.host = Config.INSTANCE.relayHost.value();
            resp.port = Config.INSTANCE.relayPort.value();
            return resp;
        }
    }

    public static String[] getRelayMap() throws Exception {
        var uri = new URI(Config.INSTANCE.dialtoneRelayMap.value());
        LOGGER.info("relaymap req: {}", uri);
        var response = Http.get(uri, "Accept", "application/json");
        LOGGER.info("relaymap resp: {}", response);
        if (response.statusCode() != 200) {
            throw new RuntimeException();
        }
        return gson.fromJson(response.body(), String[].class);
    }

    public void start() {
        try {
            var relayInfo = getRelay();
            if (lifecycle.isStopping()) {
                return;
            }
            LOGGER.info("using relay {}", relayInfo.id);
            // Resolved here as this blocks, and the callbacks below run on the event loop
            var relayAddress = new InetSocketAddress(InetAddress.getByName(relayInfo.host), relayInfo.port);
            QuicSslContext context = QuicSslContextBuilder
                    .forClient()
                    .applicationProtocols("quiclime")
                    .build();
            var codec = new QuicClientCodecBuilder()
                    .sslContext(context)
                    .sslEngineProvider(it -> context.newEngine(it.alloc(), relayInfo.host, relayInfo.port))
                    .initialMaxStreamsBidirectional(512)
                    .maxIdleTimeout(10, TimeUnit.SECONDS)
                    .initialMaxData(4611686018427387903L)
                    .initialMaxStreamDataBidirectionalRemote(1250000)
                    .initialMaxStreamDataBidirectionalLocal(1250000)
                    .initialMaxStreamDataUnidirectional(1250000)
                    .build();
            Class<? extends DatagramChannel> channelClass = null;
            if (group instanceof EpollEventLoopGroup) {
                channelClass = EpollDatagramChannel.class;
            } else if (group instanceof NioEventLoopGroup) {
                channelClass = NioDatagramChannel.class;
            } else if (group instanceof KQueueEventLoopGroup) {
                channelClass = KQueueDatagramChannel.class;
            } else if (group instanceof MultiThreadIoEventLoopGroup mig) {
                if (mig.isIoType(EpollIoHandler.class)) {
                    channelClass = EpollDatagramChannel.class;
                } else if (mig.isIoType(NioIoHandler.class)) {
                    channelClass = NioDatagramChannel.class;
                } else if (mig.isIoType(KQueueIoHandler.class)) {
                    channelClass = KQueueDatagramChannel.class;
                }
            } else {
                throw new RuntimeException("Unknown EventLoopGroup " + group.getClass().getName());
            }
            new Bootstrap()
                    .group(group)
                    .channel(channelClass)
                    .handler(codec)
                    .bind(0)
                    .addListener(datagramChannelFuture -> {
                if (!datagramChannelFuture.isSuccess()) {
                    fail(datagramChannelFuture.cause());
                    return;
                }
                var datagramChannel = ((ChannelFuture) datagramChannelFuture).channel();
                if (!adopt(datagramChannel)) {
                    return;
                }
                QuicChannel.newBootstrap(datagramChannel)
                        .streamHandler(handler)
                        .handler(new ChannelInboundHandlerAdapter() {
                            @Override
                            public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
                                super.exceptionCaught(ctx, cause);
                                fail(cause);
                            }

                            @Override
                            public void channelInactive(ChannelHandlerContext ctx) throws Exception {
                                super.channelInactive(ctx);
                                onRelayInactive();
                            }
                        })
                        .remoteAddress(relayAddress)
                        .connect()
                        .addListener(quicChannelFuture -> {
                    if (!quicChannelFuture.isSuccess()) {
                        fail(quicChannelFuture.cause());
                        return;
                    }
                    var quicChannel = (QuicChannel) quicChannelFuture.get();
                    quicChannel.closeFuture().addListener(ignored -> datagramChannel.close());
                    if (!adopt(quicChannel)) {
                        return;
                    }
                    quicChannel.createStream(QuicStreamType.BIDIRECTIONAL,
                            new ChannelInitializer<QuicStreamChannel>() {
                                @Override
                                protected void initChannel(QuicStreamChannel ch) {
                            ch.pipeline().addLast(new ControlMessageCodec(), new SimpleChannelInboundHandler<ControlMessageCodec.ControlMessage>() {
                                @Override
                                protected void channelRead0(ChannelHandlerContext ctx, ControlMessageCodec.ControlMessage msg) {
                                    handleControlMessage(ctx.channel(), msg);
                                }
                            });
                        }
                    }).addListener(it -> {
                        if (!it.isSuccess()) {
                            fail(it.cause());
                            return;
                        }
                        QuicStreamChannel streamChannel = (QuicStreamChannel) it.getNow();
                        LOGGER.info("control channel open: {}", streamChannel);
                        streamChannel
                                .writeAndFlush(new ControlMessageCodec.ProbeCapabilitiesMessageServerbound())
                                .addListener(ignored -> LOGGER.info("probing capabilities"));
                        streamChannel
                                .writeAndFlush(new ControlMessageCodec.RequestDomainAssignmentMessageServerbound())
                                .addListener(ignored -> LOGGER.info("control channel write complete"));
                    });
                });
            });
        } catch (Throwable e) {
            fail(e);
        }
    }

    void handleControlMessage(Channel controlChannel, ControlMessageCodec.ControlMessage msg) {
        if (msg instanceof ControlMessageCodec.DomainAssignmentCompleteMessageClientbound assignment) {
            if (lifecycle.markStarted()) {
                LOGGER.info("Domain assigned: {}", assignment.domain);
                notifier.domainAssigned(assignment.domain);
            }
        } else if (msg instanceof ControlMessageCodec.RequestMessageBroadcastMessageClientbound broadcast) {
            notifier.broadcast(broadcast.message);
        } else if (msg instanceof ControlMessageCodec.HasCapabilitiesMessageClientbound capabilities) {
            if (Arrays.asList(capabilities.caps).contains("dialtone_sidecar") && Config.INSTANCE.dialtoneHostEnabled.value()) {
                startDialtone(controlChannel);
            }
        }
    }

    private void startDialtone(Channel controlChannel) {
        // Creating the endpoint may download the relay list and natives, which can't be done on the event loop
        var thread = new Thread(() -> {
            try {
                if (lifecycle.isStopping()) {
                    return;
                }
                var endpoint = DialtoneAmbientSession.createEndpoint();
                if (lifecycle.isStopping()) {
                    endpoint.close();
                    return;
                }
                bindDialtone(controlChannel, endpoint);
            } catch (Throwable e) {
                onDialtoneFailed(e);
            }
        }, "e4mc_minecraft-dialtone-init");
        thread.setDaemon(true);
        thread.start();
    }

    private void bindDialtone(Channel controlChannel, Endpoint endpoint) {
        new ServerBootstrap()
                .channelFactory(() -> new DialtoneServerChannel(endpoint))
                .handler(new ChannelInboundHandlerAdapter() {
                    @Override
                    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
                        super.userEventTriggered(ctx, evt);
                        if (evt instanceof DialtoneAddress addr) {
                            var ticket = addr.actualAddress;
                            if (Config.INSTANCE.dialtoneSanitizeTicket.value()) {
                                ticket = Endpoint.sanitizeTicket(ticket);
                            }
                            controlChannel
                                    .writeAndFlush(new ControlMessageCodec.DialtoneRegisterTicketMessageServerbound("v1_" + ticket))
                                    .addListener(ignored -> LOGGER.info("notified server of our ticket"));
                        }
                    }
                })
                .childHandler(handler)
                .group(group)
                .localAddress(new DialtoneAddress(""))
                .bind()
                .addListener(future -> {
                    if (future.isSuccess()) {
                        adopt(((ChannelFuture) future).channel());
                    } else {
                        onDialtoneFailed(future.cause());
                    }
                });
    }

    /** Players can still join through the relay, so this isn't a failure of the session. */
    void onDialtoneFailed(Throwable cause) {
        LOGGER.warn("Failed to start Dialtone, continuing with only the relay", cause);
    }

    void onRelayInactive() {
        // UNHEALTHY rather than STOPPED, as Dialtone may still be running and has to be cleaned up
        if (lifecycle.markUnhealthy(new IOException("Relay connection closed unexpectedly"))) {
            LOGGER.warn("Lost connection to the relay");
            notifier.relayLost();
        }
    }

    private void fail(Throwable e) {
        if (lifecycle.markUnhealthy(e)) {
            LOGGER.error("error in e4mc", e);
            notifier.error();
        } else {
            LOGGER.debug("error in e4mc after it already failed or was stopped", e);
        }
    }

    private boolean adopt(Channel channel) {
        return lifecycle.adopt(() -> {
            var closed = new CompletableFuture<Void>();
            channel.close().addListener(ignored -> closed.complete(null));
            return closed;
        });
    }

    @Override
    public CompletableFuture<Void> stop() {
        return lifecycle.stop();
    }
}
