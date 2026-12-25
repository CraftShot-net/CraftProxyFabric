package net.craftproxy.mod.legacy.http;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

public final class HttpRequest {
    public static final class BodyPublisher {
        final byte[] data;

        BodyPublisher(byte[] data) {
            this.data = data;
        }
    }

    public static final class BodyPublishers {
        private BodyPublishers() {
        }

        public static BodyPublisher ofString(String text) {
            return new BodyPublisher(text.getBytes(StandardCharsets.UTF_8));
        }

        public static BodyPublisher ofByteArray(byte[] data) {
            return new BodyPublisher(data);
        }

        public static BodyPublisher noBody() {
            return new BodyPublisher(new byte[0]);
        }
    }

    final URI uri;
    final String method;
    final byte[] body;
    final Duration timeout;
    final Map<String, String> headers;

    private HttpRequest(Builder builder) {
        this.uri = builder.uri;
        this.method = builder.method;
        this.body = builder.body;
        this.timeout = builder.timeout;
        this.headers = new LinkedHashMap<>(builder.headers);
    }

    public URI uri() {
        return uri;
    }

    public static Builder newBuilder() {
        return new Builder();
    }

    public static Builder newBuilder(URI uri) {
        return new Builder().uri(uri);
    }

    public static final class Builder {
        private URI uri;
        private String method = "GET";
        private byte[] body;
        private Duration timeout;
        private final Map<String, String> headers = new LinkedHashMap<>();

        public Builder uri(URI uri) {
            this.uri = uri;
            return this;
        }

        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        public Builder header(String name, String value) {
            headers.put(name, value);
            return this;
        }

        public Builder method(String method, BodyPublisher body) {
            this.method = method;
            this.body = body.data;
            return this;
        }

        public Builder GET() {
            this.method = "GET";
            this.body = null;
            return this;
        }

        public Builder DELETE() {
            this.method = "DELETE";
            this.body = null;
            return this;
        }

        public Builder POST(BodyPublisher body) {
            return method("POST", body);
        }

        public Builder PUT(BodyPublisher body) {
            return method("PUT", body);
        }

        public HttpRequest build() {
            return new HttpRequest(this);
        }
    }
}
