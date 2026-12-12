package com.rankquest.taixiu;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class WebhookConfig {

    private static final Set<String> ALLOWED_EVENTS = Set.of("opened", "settled", "voided",
            "predetermined");

    public boolean enabled = false;
    public String url = "";
    public String secret = "";
    public String format = "discord";
    public String username = "Tai Xiu";
    public boolean includePools = true;
    public boolean includeWinners = false;
    /** Chi tiet tung nguoi dat cua (ai, ben nao, lai/lo bao nhieu) trong payload ket thuc. */
    public boolean includeBetDetails = true;
    public List<String> events = new ArrayList<>(List.of("opened", "settled", "voided"));
    public boolean allowPrivateNetwork = false;
    public int timeoutSeconds = 10;
    public int maxAttempts = 8;
    public int retentionDays = 7;
    public int maxPending = 1_000;

    transient String validationError;

    public WebhookConfig copy() {
        WebhookConfig copy = new WebhookConfig();
        copy.enabled = enabled;
        copy.url = url;
        copy.secret = secret;
        copy.format = format;
        copy.username = username;
        copy.includePools = includePools;
        copy.includeWinners = includeWinners;
        copy.includeBetDetails = includeBetDetails;
        copy.events = events == null ? null : new ArrayList<>(events);
        copy.allowPrivateNetwork = allowPrivateNetwork;
        copy.timeoutSeconds = timeoutSeconds;
        copy.maxAttempts = maxAttempts;
        copy.retentionDays = retentionDays;
        copy.maxPending = maxPending;
        copy.validationError = validationError;
        return copy;
    }

    public String validate() {
        validationError = null;
        if (url == null) {
            url = "";
        }
        if (secret == null) {
            secret = "";
        }
        if (!"discord".equals(format) && !"json".equals(format)) {
            return disable("Webhook format khong hop le");
        }
        if (username == null || username.isBlank() || username.length() > 80) {
            return disable("Webhook username khong hop le");
        }
        if (events == null || events.isEmpty()
                || events.stream().anyMatch(event -> event == null || !ALLOWED_EVENTS.contains(event))) {
            return disable("Webhook events khong hop le");
        }
        events = new ArrayList<>(new LinkedHashSet<>(events));
        if (secret.length() > 4096) {
            return disable("Webhook secret vuot qua gioi han");
        }
        if (timeoutSeconds < 1 || timeoutSeconds > 60
                || maxAttempts < 1 || maxAttempts > 20
                || retentionDays < 1 || retentionDays > 30
                || maxPending < 1 || maxPending > 100_000) {
            return disable("Webhook retry/retention settings khong hop le");
        }
        if (url.isBlank()) {
            if (enabled) {
                return disable("Webhook URL trong");
            }
            return null;
        }
        if (url.length() > 2048) {
            return disable("Webhook URL khong hop le ([invalid-url])");
        }
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (host == null || uri.getUserInfo() != null
                    || uri.getFragment() != null
                    || !("https".equalsIgnoreCase(scheme)
                    || "http".equalsIgnoreCase(scheme))) {
                return invalidUrl();
            }
            if ("http".equalsIgnoreCase(scheme)
                    && (!allowPrivateNetwork || !isPrivateOrLoopbackLiteral(host))) {
                return invalidUrl();
            }
        } catch (IllegalArgumentException e) {
            return invalidUrl();
        }
        return null;
    }

    private String invalidUrl() {
        return disable("Webhook URL khong hop le (" + WebhookRedactor.maskUrl(url) + ")");
    }

    private String disable(String message) {
        enabled = false;
        validationError = message;
        return message;
    }

    private static boolean isPrivateOrLoopbackLiteral(String rawHost) {
        String host = rawHost;
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        if (normalized.equals("localhost") || normalized.endsWith(".localhost")) {
            return true;
        }
        if (host.matches("[0-9.]+")) {
            String[] parts = host.split("\\.", -1);
            if (parts.length != 4) {
                return false;
            }
            int[] octets = new int[4];
            try {
                for (int i = 0; i < parts.length; i++) {
                    octets[i] = Integer.parseInt(parts[i]);
                    if (octets[i] < 0 || octets[i] > 255) {
                        return false;
                    }
                }
            } catch (NumberFormatException e) {
                return false;
            }
            return octets[0] == 10
                    || octets[0] == 127
                    || (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31)
                    || (octets[0] == 192 && octets[1] == 168)
                    || (octets[0] == 169 && octets[1] == 254)
                    || octets[0] == 0;
        }
        if (!host.contains(":")) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(host);
            byte[] bytes = address.getAddress();
            boolean uniqueLocalIpv6 = bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
            return address.isAnyLocalAddress()
                    || address.isLoopbackAddress()
                    || address.isLinkLocalAddress()
                    || address.isSiteLocalAddress()
                    || uniqueLocalIpv6;
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
