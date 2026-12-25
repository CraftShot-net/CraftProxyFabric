package net.craftproxy.mod.legacy.http;

import org.apache.http.HttpEntity;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpEntityEnclosingRequestBase;
import org.apache.http.config.RegistryBuilder;
import org.apache.http.conn.socket.ConnectionSocketFactory;
import org.apache.http.conn.socket.PlainConnectionSocketFactory;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The part of Java 11's HTTP client the mod uses, on the Apache client that comes with Minecraft. */
public final class HttpClient {
    public enum Redirect {
        NEVER, NORMAL
    }

    private static final CloseableHttpClient HTTP = create();
    private static final ExecutorService ASYNC = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "CraftProxy-Http");
        thread.setDaemon(true);
        return thread;
    });

    private final Duration connectTimeout;
    private final Redirect redirect;

    private HttpClient(Builder builder) {
        this.connectTimeout = builder.connectTimeout;
        this.redirect = builder.redirect;
    }

    private static CloseableHttpClient create() {
        PoolingHttpClientConnectionManager connections = new PoolingHttpClientConnectionManager(
                RegistryBuilder.<ConnectionSocketFactory>create()
                        .register("http", PlainConnectionSocketFactory.getSocketFactory())
                        .register("https", new SSLConnectionSocketFactory(Tls.CONTEXT, new String[]{"TLSv1.2"}, null,
                                SSLConnectionSocketFactory.BROWSER_COMPATIBLE_HOSTNAME_VERIFIER))
                        .build());
        connections.setMaxTotal(32);
        connections.setDefaultMaxPerRoute(8);
        return HttpClients.custom()
                .setConnectionManager(connections)
                .setUserAgent("CraftProxy (Minecraft 1.8.9)")
                .disableCookieManagement()
                .disableContentCompression()
                .build();
    }

    public static Builder newBuilder() {
        return new Builder();
    }

    public static final class Builder {
        private Duration connectTimeout = Duration.ofSeconds(10);
        private Redirect redirect = Redirect.NEVER;

        public Builder connectTimeout(Duration timeout) {
            this.connectTimeout = timeout;
            return this;
        }

        public Builder followRedirects(Redirect redirect) {
            this.redirect = redirect;
            return this;
        }

        public HttpClient build() {
            return new HttpClient(this);
        }
    }

    /** Any method, with or without a body. */
    private static final class Request extends HttpEntityEnclosingRequestBase {
        private final String method;

        Request(String method, URI uri) {
            this.method = method;
            setURI(uri);
        }

        @Override
        public String getMethod() {
            return method;
        }
    }

    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) throws IOException, InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException();
        Request http = new Request(request.method, request.uri);
        request.headers.forEach(http::setHeader);
        if (request.body != null) http.setEntity(new ByteArrayEntity(request.body));
        int timeout = request.timeout == null ? 60_000 : (int) request.timeout.toMillis();
        http.setConfig(RequestConfig.custom()
                .setConnectTimeout((int) connectTimeout.toMillis())
                .setConnectionRequestTimeout(timeout)
                .setSocketTimeout(timeout)
                .setRedirectsEnabled(redirect == Redirect.NORMAL)
                .build());

        CloseableHttpResponse response = HTTP.execute(http);
        try {
            HttpEntity entity = response.getEntity();
            InputStream content = entity == null ? new ByteArrayInputStream(new byte[0]) : entity.getContent();
            InputStream body = new FilterInputStream(content) {
                @Override
                public void close() throws IOException {
                    // After a complete read this returns the connection to the pool, otherwise it is dropped
                    if (read() == -1) super.close();
                    response.close();
                }
            };
            return new HttpResponse<>(response.getStatusLine().getStatusCode(), new HttpHeaders(response.getAllHeaders()), handler.read(body));
        } catch (IOException | RuntimeException e) {
            response.close();
            throw e;
        }
    }

    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return send(request, handler);
            } catch (IOException | InterruptedException e) {
                throw new CompletionException(e);
            }
        }, ASYNC);
    }

    public WebSocket.Builder newWebSocketBuilder() {
        return new WebSocket.Builder();
    }
}
