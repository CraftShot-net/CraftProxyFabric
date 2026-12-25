package net.craftproxy.mod.legacy.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class HttpResponse<T> {
    /** Turns the body into the wanted type. Closing the stream ends the response. */
    @FunctionalInterface
    public interface BodyHandler<T> {
        T read(InputStream in) throws IOException;
    }

    public static final class BodyHandlers {
        private BodyHandlers() {
        }

        public static BodyHandler<byte[]> ofByteArray() {
            return stream -> {
                try (InputStream in = stream) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buffer = new byte[8192];
                    for (int read; (read = in.read(buffer)) != -1; ) out.write(buffer, 0, read);
                    return out.toByteArray();
                }
            };
        }

        public static BodyHandler<String> ofString() {
            return in -> new String(ofByteArray().read(in), StandardCharsets.UTF_8);
        }

        public static BodyHandler<InputStream> ofInputStream() {
            return in -> in;
        }

        public static BodyHandler<Path> ofFile(Path file) {
            return stream -> {
                try (InputStream in = stream) {
                    Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
                    return file;
                }
            };
        }
    }

    private final int status;
    private final HttpHeaders headers;
    private final T body;

    HttpResponse(int status, HttpHeaders headers, T body) {
        this.status = status;
        this.headers = headers;
        this.body = body;
    }

    public int statusCode() {
        return status;
    }

    public HttpHeaders headers() {
        return headers;
    }

    public T body() {
        return body;
    }
}
