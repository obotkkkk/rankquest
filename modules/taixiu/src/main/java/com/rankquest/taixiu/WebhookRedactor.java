package com.rankquest.taixiu;

import java.net.URI;

public final class WebhookRedactor {

    private WebhookRedactor() {
    }

    public static String maskUrl(String url) {
        if (url == null || url.isBlank()) {
            return "[empty-url]";
        }
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) {
                return "[invalid-url]";
            }
            if (host.startsWith("[") && host.endsWith("]")) {
                host = host.substring(1, host.length() - 1);
            }
            String authority = host.contains(":") ? "[" + host + "]" : host;
            if (uri.getPort() >= 0) {
                authority += ":" + uri.getPort();
            }
            return scheme.toLowerCase(java.util.Locale.ROOT) + "://" + authority + "/***";
        } catch (IllegalArgumentException e) {
            return "[invalid-url]";
        }
    }

    public static String sanitize(String message, String url, String secret) {
        String sanitized = message == null ? "" : message;
        if (url != null && !url.isEmpty()) {
            sanitized = sanitized.replace(url, maskUrl(url));
        }
        if (secret != null && !secret.isEmpty()) {
            sanitized = sanitized.replace(secret, "[redacted]");
        }
        return sanitized;
    }
}
