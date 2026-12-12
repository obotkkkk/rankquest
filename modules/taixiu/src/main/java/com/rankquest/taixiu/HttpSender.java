package com.rankquest.taixiu;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@FunctionalInterface
public interface HttpSender {

    record Response(int statusCode, Map<String, List<String>> headers) {
        public String header(String name) {
            return headers.entrySet().stream()
                    .filter(entry -> entry.getKey().equalsIgnoreCase(name))
                    .flatMap(entry -> entry.getValue().stream())
                    .findFirst()
                    .orElse(null);
        }
    }

    Response post(URI uri, byte[] body, Map<String, String> headers,
                  Duration timeout) throws IOException, InterruptedException;
}
