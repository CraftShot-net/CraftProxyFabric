package net.craftproxy.mod.legacy.http;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.DefaultHttpHeaders;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame;
import io.netty.handler.codec.http.websocketx.ContinuationWebSocketFrame;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshakerFactory;
import io.netty.handler.codec.http.websocketx.WebSocketClientProtocolHandler;
import io.netty.handler.codec.http.websocketx.WebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketVersion;
import io.netty.handler.ssl.SslHandler;

import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/** The part of Java 11's websocket client the mod uses, on the Netty that comes with Minecraft. */
public final class WebSocket {
    public interface Listener {
        void onOpen(WebSocket webSocket);

        CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last);

        CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason);

        void onError(WebSocket webSocket, Throwable error);
    }

    private static final int MAX_FRAME = 4 * 1024 * 1024;
    private static final NioEventLoopGroup GROUP = new NioEventLoopGroup(1, task -> {
        Thread thread = new Thread(task, "CraftProxy-WebSocket");
        thread.setDaemon(true);
        return thread;
    });

    private final Channel channel;
    /** The listener may block (it sends and waits), so it never runs on the network thread. */
    private final ExecutorService callbacks = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "CraftProxy-WebSocket-Events");
        thread.setDaemon(true);
        return thread;
    });

    private WebSocket(Channel channel) {
        this.channel = channel;
    }

    public CompletableFuture<WebSocket> sendText(CharSequence text, boolean last) {
        CompletableFuture<WebSocket> result = new CompletableFuture<>();
        channel.writeAndFlush(new TextWebSocketFrame(last, 0, text.toString())).addListener((ChannelFuture sent) -> {
            if (sent.isSuccess()) result.complete(this);
            else result.completeExceptionally(sent.cause());
        });
        return result;
    }

    public void abort() {
        channel.close();
    }

    /** Messages are always delivered as they arrive. */
    public void request(long count) {
    }

    private void call(Runnable callback) {
        try {
            callbacks.execute(callback);
        } catch (RejectedExecutionException e) {
            // Already closed
        }
    }

    public static final class Builder {
        private Duration connectTimeout = Duration.ofSeconds(10);

        public Builder connectTimeout(Duration timeout) {
            this.connectTimeout = timeout;
            return this;
        }

        public CompletableFuture<WebSocket> buildAsync(URI uri, Listener listener) {
            CompletableFuture<WebSocket> result = new CompletableFuture<>();
            boolean secure = "wss".equalsIgnoreCase(uri.getScheme());
            int port = uri.getPort() > 0 ? uri.getPort() : secure ? 443 : 80;
            new Bootstrap().group(GROUP).channel(NioSocketChannel.class)
                    .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) connectTimeout.toMillis())
                    .handler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel ch) {
                            if (secure) ch.pipeline().addLast(new SslHandler(engine(uri.getHost(), port)));
                            ch.pipeline().addLast(new HttpClientCodec(), new HttpObjectAggregator(65536),
                                    new WebSocketClientProtocolHandler(WebSocketClientHandshakerFactory.newHandshaker(
                                            uri, WebSocketVersion.V13, null, false, new DefaultHttpHeaders(), MAX_FRAME), false),
                                    new Handler(new WebSocket(ch), listener, result));
                        }
                    })
                    .connect(uri.getHost(), port).addListener((ChannelFuture connected) -> {
                        if (!connected.isSuccess()) result.completeExceptionally(connected.cause());
                    });
            return result;
        }

        private static SSLEngine engine(String host, int port) {
            SSLEngine engine = Tls.CONTEXT.createSSLEngine(host, port);
            engine.setUseClientMode(true);
            engine.setEnabledProtocols(new String[]{"TLSv1.2"});
            SSLParameters parameters = engine.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            engine.setSSLParameters(parameters);
            return engine;
        }
    }

    private static final class Handler extends SimpleChannelInboundHandler<WebSocketFrame> {
        private final WebSocket socket;
        private final Listener listener;
        private final CompletableFuture<WebSocket> opened;
        private boolean ended;

        Handler(WebSocket socket, Listener listener, CompletableFuture<WebSocket> opened) {
            this.socket = socket;
            this.listener = listener;
            this.opened = opened;
        }

        @Override
        public void userEventTriggered(ChannelHandlerContext ctx, Object event) throws Exception {
            if (event == WebSocketClientProtocolHandler.ClientHandshakeStateEvent.HANDSHAKE_COMPLETE) {
                socket.call(() -> {
                    listener.onOpen(socket);
                    opened.complete(socket);
                });
            }
            super.userEventTriggered(ctx, event);
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, WebSocketFrame frame) {
            boolean last = frame.isFinalFragment();
            if (frame instanceof TextWebSocketFrame text) {
                String data = text.text();
                socket.call(() -> listener.onText(socket, data, last));
            } else if (frame instanceof ContinuationWebSocketFrame more) {
                String data = more.text();
                socket.call(() -> listener.onText(socket, data, last));
            } else if (frame instanceof CloseWebSocketFrame close) {
                end(close.statusCode(), close.reasonText());
                ctx.close();
            }
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            end(1006, "connection lost");
            socket.callbacks.shutdown();
            super.channelInactive(ctx);
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            if (!ended && opened.isDone()) {
                ended = true;
                socket.call(() -> listener.onError(socket, cause));
            }
            opened.completeExceptionally(cause);
            ctx.close();
        }

        private void end(int status, String reason) {
            if (ended) return;
            ended = true;
            if (opened.isDone()) socket.call(() -> listener.onClose(socket, status, reason));
            else opened.completeExceptionally(new IOException("Closed before the websocket was open: " + reason));
        }
    }
}
