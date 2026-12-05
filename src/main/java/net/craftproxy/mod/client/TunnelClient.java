package net.craftproxy.mod.client;

import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.config.Endpoints;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.LineBasedFrameDecoder;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;
import io.netty.handler.timeout.IdleStateEvent;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.AttributeKey;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.UUID;
import java.util.Map;
import java.util.HashMap;
import net.craftproxy.mod.client.utils.HttpUtils;
import net.craftproxy.mod.client.utils.MojangSession;

public class TunnelClient {
    private static final String TRANSLATION_PREFIX = "message.craftproxy.tunnel.";

    public static final AttributeKey<String> PLAYER_IP = AttributeKey.valueOf("playerIp");
    private static final String SERVER_HOST = Endpoints.tunnelHost();
    private static final int CONTROL_PORT = 8000;
    private static final int BRIDGE_PORT = 8001;

    private Channel controlChannel;
    private NioEventLoopGroup group;
    private volatile String assignedHostname;
    private volatile boolean connected = false;
    private volatile boolean intentionalDisconnect = false;
    private Consumer<String> onReadyCallback;
    /** One-shot callbacks for the next hostname; called with {@code null} when the tunnel fails or stops first. */
    private final List<Consumer<String>> pendingReady = new CopyOnWriteArrayList<>();
    /** How long to wait for the challenge; tunnel servers before the update send none. */
    private static final long CHALLENGE_WAIT_SECONDS = 3;
    /** Failed logins (Mojang join or server check) in a row before the tunnel gives up. */
    private static final int MAX_LOGIN_FAILURES = 3;
    private volatile int loginFailures = 0;
    private static final String prefix = "§7(§6CraftProxy§7) ";

    public void connect(Consumer<String> onReady) {
        // A previous tunnel (or its pending reconnect) must be gone first, otherwise two control
        // connections of the same host replace each other on the server in a loop.
        if (group != null) {
            disconnect();
        }
        this.onReadyCallback = onReady;
        this.intentionalDisconnect = false;
        this.loginFailures = 0;
        NioEventLoopGroup newGroup = new NioEventLoopGroup(2);
        this.group = newGroup;
        doConnect(newGroup);
    }

    private void doConnect(NioEventLoopGroup owner) {
        if (owner != group || intentionalDisconnect) {
            return;
        }
        // The server id the tunnel server hands out for this connection's login (CHALLENGE line).
        CompletableFuture<String> challenge = new CompletableFuture<>();
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(owner).channel(NioSocketChannel.class).handler(new ChannelInitializer<SocketChannel>() {
            @Override
            protected void initChannel(SocketChannel ch) {
                ch.pipeline().addLast(new IdleStateHandler(0, 0, 40), new LineBasedFrameDecoder(8192), new StringDecoder(StandardCharsets.UTF_8), new StringEncoder(StandardCharsets.UTF_8), new ControlHandler(owner, challenge));
            }
        });

        bootstrap.connect(SERVER_HOST, CONTROL_PORT).addListener((ChannelFuture f) -> {
            if (owner != group || intentionalDisconnect) {
                if (f.isSuccess()) f.channel().close();
                return;
            }
            if (f.isSuccess()) {
                controlChannel = f.channel();

                new Thread(() -> {
                    try {
                        String username = Minecraft.getInstance().getUser().getName();
                        String serverId;
                        try {
                            serverId = challenge.get(CHALLENGE_WAIT_SECONDS, TimeUnit.SECONDS);
                        } catch (TimeoutException e) {
                            // Tunnel server before the update: it still accepts the old login once.
                            serverId = MojangSession.legacyServerId();
                        }

                        if (!MojangSession.join(serverId)) {
                            // The server would reject this login; a new connection brings a new challenge.
                            onLoginFailed(owner, f.channel(), "Mojang join failed");
                            return;
                        }

                        f.channel().writeAndFlush("LOGIN " + username + " " + serverId + "\n");
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }).start();
                
                connected = true;
            } else {
                scheduleReconnect(owner);
            }
        });
    }

    /**
     * A login that failed (our Mojang join, or the server's check of it) is tried again on a new
     * connection a few times, since such failures are mostly short hiccups. After that the tunnel stops
     * and tells the player.
     */
    private void onLoginFailed(NioEventLoopGroup owner, Channel channel, String reason) {
        if (owner != group || intentionalDisconnect) {
            channel.close();
            return;
        }
        int failures = ++loginFailures;
        System.err.println("[CraftProxy] Tunnel login failed (" + reason + "), attempt " + failures + " of " + MAX_LOGIN_FAILURES);
        if (failures >= MAX_LOGIN_FAILURES) {
            intentionalDisconnect = true;
            connected = false;
            failPending();
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.player != null) {
                    ClientCompat.chat(Component.literal(prefix + "§c" + tr("login_failed").getString()));
                }
            });
        }
        // Not intentional yet: channelInactive schedules the reconnect.
        channel.close();
    }

    /** Reconnects only the tunnel that is still current; a replaced or stopped one stays down. */
    private void scheduleReconnect(NioEventLoopGroup owner) {
        if (!intentionalDisconnect && owner == group && !owner.isShuttingDown()) {
            owner.schedule(() -> doConnect(owner), 5, TimeUnit.SECONDS);
        }
    }

    public void disconnect() {
        failPending();
        intentionalDisconnect = true;
        connected = false;
        assignedHostname = null;
        Channel channel = controlChannel;
        controlChannel = null;
        if (channel != null) channel.close();
        if (group != null) group.shutdownGracefully();
        group = null;
    }

    public String getHostname() {
        return assignedHostname;
    }

    public boolean isConnected() {
        return connected;
    }

    /** Logged in at the tunnel server and a hostname to share is known. */
    public boolean isReady() {
        return connected && assignedHostname != null;
    }

    /** A tunnel was started and is still connecting or logging in (or ready). */
    public boolean isStarting() {
        return group != null && !intentionalDisconnect;
    }

    /**
     * Runs {@code callback} once with the hostname: right away when the tunnel is ready, otherwise as soon
     * as the running login finishes. It gets {@code null} if the tunnel fails or is stopped before that.
     */
    public void whenReady(Consumer<String> callback) {
        String hostname = assignedHostname;
        if (connected && hostname != null) {
            callback.accept(hostname);
            return;
        }
        pendingReady.add(callback);
        // The hostname may have arrived between the check above and adding the callback.
        String arrived = assignedHostname;
        if (connected && arrived != null && pendingReady.remove(callback)) {
            callback.accept(arrived);
        }
    }

    private void completePending(String hostname) {
        for (Consumer<String> callback : pendingReady) {
            pendingReady.remove(callback);
            try {
                callback.accept(hostname);
            } catch (Exception e) {
                System.err.println("[CraftProxy] Tunnel ready callback failed: " + e);
            }
        }
    }

    private void failPending() {
        completePending(null);
    }

    private class ControlHandler extends SimpleChannelInboundHandler<String> {

        private final NioEventLoopGroup owner;

        private final CompletableFuture<String> challenge;

        ControlHandler(NioEventLoopGroup owner, CompletableFuture<String> challenge) {
            this.owner = owner;
            this.challenge = challenge;
        }

        @Override
        public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
            if (evt instanceof IdleStateEvent) {
                System.out.println("[CraftProxy] Connection dead, forcing reconnect...");
                ctx.close();
            }
            super.userEventTriggered(ctx, evt);
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            System.err.println("[CraftProxy] Control Channel Error: " + cause.getMessage());
            ctx.close();
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, String msg) {
            msg = msg.trim();

            if (msg.startsWith("CHALLENGE ")) {
                challenge.complete(msg.substring(10).trim());

            } else if (msg.startsWith("OK ")) {
                assignedHostname = msg.substring(3);
                loginFailures = 0;
                if (onReadyCallback != null) onReadyCallback.accept(assignedHostname);
                completePending(assignedHostname);

            } else if (msg.startsWith("INCOMING ")) {
                String[] parts = msg.split(" ");
                String sessionId = parts[1];
                String playerIp = parts.length > 2 ? parts[2] : "127.0.0.1";
                openBridge(sessionId, playerIp);
            } else if (msg.startsWith("BROADCAST ")) {
                String text = msg.substring(10);
                Minecraft mc = Minecraft.getInstance();
                if (mc.getSingleplayerServer() != null) {
                    mc.execute(() -> {
                        assert mc.getSingleplayerServer() != null;
                        mc.getSingleplayerServer().getPlayerList().broadcastSystemMessage(Component.literal(text), false);
                    });
                }

            } else if (msg.equals("SHUTDOWN")) {
                intentionalDisconnect = true;
                ctx.close();
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> {
                    if (mc.player != null) {
                        ClientCompat.chat(Component.literal(prefix + "§c" + tr("server_closed").getString()));
                    }
                });
            } else if (msg.equals("PING")) {
                ctx.writeAndFlush("PONG\n");
            } else if (msg.equals("ERROR Auth failed") || msg.equals("ERROR Invalid server id")) {
                onLoginFailed(owner, ctx.channel(), msg.substring(6));

            } else if (msg.startsWith("ERROR ")) {
                intentionalDisconnect = true;
                connected = false;
                failPending();
                String errorMsg = msg.substring(6);
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> {
                    if (mc.player != null) {
                        ClientCompat.chat(Component.literal(prefix + "§c" + tr("error", errorMsg).getString()));
                    }
                });
            }
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) {
            // An old connection that was already replaced must not touch the state of the current one
            if (ctx.channel() != controlChannel || owner != group) {
                return;
            }
            connected = false;
            assignedHostname = null;
            if (!intentionalDisconnect) {
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> {
                    if (mc.player != null) {
                        ClientCompat.chat(Component.literal(prefix + "§c" + tr("reconnecting").getString()));
                    }
                });
                scheduleReconnect(owner);
            }
        }
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable(TRANSLATION_PREFIX + key, args);
    }

    /**
     * Port of the world that is open to LAN. Normally the mod opened it on {@link ClientCompat#LAN_PORT},
     * but a world the player already opened to LAN themselves keeps its own (random) port.
     */
    private static int localServerPort() {
        IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server != null && server.isPublished() && server.getPort() > 0) {
            return server.getPort();
        }
        return ClientCompat.LAN_PORT;
    }

    private void openBridge(String sessionId, String playerIp) {
        Bootstrap bridge = new Bootstrap();
        bridge.group(group).channel(NioSocketChannel.class).handler(new ChannelInitializer<SocketChannel>() {
            @Override
            protected void initChannel(SocketChannel ch) {
                ch.attr(PLAYER_IP).set(playerIp);
                ch.pipeline().addLast(new BridgeInitHandler(sessionId));
            }
        });

        bridge.connect(SERVER_HOST, BRIDGE_PORT).addListener((ChannelFuture f) -> {
            if (!f.isSuccess()) {
                System.out.println("[CraftProxy] Bridge connect failed for session " + sessionId);
            }
        });
    }

    private class BridgeInitHandler extends ChannelInboundHandlerAdapter {

        private final String sessionId;
        private boolean identified = false;
        private final List<ByteBuf> queue = new ArrayList<>();

        BridgeInitHandler(String sessionId) {
            this.sessionId = sessionId;
        }

        @Override
        public void channelActive(ChannelHandlerContext ctx) {
            ByteBuf id = Unpooled.copiedBuffer(sessionId + "\n", StandardCharsets.UTF_8);
            ctx.writeAndFlush(id);
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (!(msg instanceof ByteBuf buf)) return;

            if (!identified) {
                identified = true;

                ctx.channel().config().setAutoRead(false);

                queue.add(buf.retain());

                Bootstrap local = new Bootstrap();
                local.group(group)
                        .channel(NioSocketChannel.class)
                        .handler(new ChannelInitializer<SocketChannel>() {
                            @Override
                            protected void initChannel(SocketChannel ch) {
                                ch.attr(PLAYER_IP).set(ctx.channel().attr(PLAYER_IP).get());
                                ch.pipeline().addLast(new RelayHandler(ctx.channel()));
                            }
                        });

                int localPort = localServerPort();
                local.connect("127.0.0.1", localPort).addListener((ChannelFuture f) -> {
                    ctx.executor().execute(() -> {
                        if (f.isSuccess()) {
                            Channel localChannel = f.channel();
                            Channel control = controlChannel;
                            if (control != null) control.writeAndFlush("READY " + sessionId + "\n");
                            ctx.pipeline().addLast(new RelayHandler(localChannel));

                            for (ByteBuf queuedMsg : queue) {
                                localChannel.writeAndFlush(queuedMsg);
                            }
                            queue.clear();

                            ctx.pipeline().remove(BridgeInitHandler.this);

                            ctx.channel().config().setAutoRead(true);
                        } else {
                            System.err.println("[CraftProxy] FATAL: Failed to connect to local Minecraft server on 127.0.0.1:" + localPort + "! Cause: " + f.cause());
                            if (f.cause() != null) {
                                f.cause().printStackTrace();
                            }
                            for (ByteBuf queuedMsg : queue) {
                                queuedMsg.release();
                            }
                            queue.clear();
                            ctx.close();
                        }
                    });
                });
            } else {
                queue.add(buf.retain());
            }

            buf.release();
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            System.err.println("[CraftProxy] BridgeInitHandler Exception: " + cause);
            cause.printStackTrace();
            for (ByteBuf queuedMsg : queue) {
                queuedMsg.release();
            }
            queue.clear();
            ctx.close();
        }
    }

    private static class RelayHandler extends ChannelInboundHandlerAdapter {

        private final Channel target;

        RelayHandler(Channel target) {
            this.target = target;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (target.isActive()) {
                target.writeAndFlush(msg);
            } else {
                ((ByteBuf) msg).release();
                ctx.close();
            }
        }

        @Override
        public void channelWritabilityChanged(ChannelHandlerContext ctx) throws Exception {
            if (target.isActive()) {
                target.config().setAutoRead(ctx.channel().isWritable());
            }
            super.channelWritabilityChanged(ctx);
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) {
            if (target.isActive()) target.close();
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            System.err.println("[CraftProxy] RelayHandler Exception: " + cause);
            cause.printStackTrace();
            ctx.close();
        }
    }
}