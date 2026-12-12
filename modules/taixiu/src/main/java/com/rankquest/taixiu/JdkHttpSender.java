package com.rankquest.taixiu;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

public final class JdkHttpSender implements HttpSender {

    private final HttpClient client;

    public JdkHttpSender() {
        this(HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
    }

    JdkHttpSender(HttpClient client) {
        this.client = client;
    }

    @Override
    public Response post(URI uri, byte[] body, Map<String, String> headers,
                         Duration timeout) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        headers.forEach(request::header);
        HttpResponse<Void> response = client.send(
                request.build(), HttpResponse.BodyHandlers.discarding());
        return new Response(response.statusCode(), response.headers().map());
    }
}
