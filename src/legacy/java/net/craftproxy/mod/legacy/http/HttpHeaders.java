package net.craftproxy.mod.legacy.http;

import org.apache.http.Header;

import java.util.Optional;

public final class HttpHeaders {
    private final Header[] headers;

    HttpHeaders(Header[] headers) {
        this.headers = headers;
    }

    public Optional<String> firstValue(String name) {
        for (Header header : headers) if (header.getName().equalsIgnoreCase(name)) return Optional.of(header.getValue());
        return Optional.empty();
    }
}
