package com.rankquest.taixiu;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;

public final class WebhookAddressPolicy {

    public record Check(boolean allowed, String errorCode, URI uri, List<InetAddress> addresses) {
        public Check {
            addresses = List.copyOf(addresses);
        }
    }

    private WebhookAddressPolicy() {
    }

    public static Check resolve(String rawUrl, boolean allowPrivateNetwork) {
        if (rawUrl == null || rawUrl.isBlank() || rawUrl.length() > 2_048) {
            return denied("invalid_url");
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (host == null || uri.getUserInfo() != null || uri.getFragment() != null
                    || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    || (uri.getPort() != -1 && (uri.getPort() < 1 || uri.getPort() > 65_535))) {
                return denied("invalid_url");
            }
            String resolveHost = host.startsWith("[") && host.endsWith("]")
                    ? host.substring(1, host.length() - 1) : host;
            InetAddress[] addresses = InetAddress.getAllByName(resolveHost);
            if (addresses.length == 0) {
                return denied("host_unresolved");
            }
            for (InetAddress address : addresses) {
                if (!allowPrivateNetwork && isPrivateOrReserved(address)) {
                    return denied("private_address_blocked");
                }
            }
            return new Check(true, null, uri, List.of(addresses));
        } catch (IllegalArgumentException e) {
            return denied("invalid_url");
        } catch (UnknownHostException e) {
            return denied("host_unresolved");
        } catch (SecurityException e) {
            return denied("host_resolution_denied");
        }
    }

    public static boolean isPrivateOrReserved(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            return blockedIpv4(bytes, 0);
        }
        if (bytes.length == 16) {
            if (isIpv4Mapped(bytes)) {
                return blockedIpv4(bytes, 12);
            }
            int first = Byte.toUnsignedInt(bytes[0]);
            int second = Byte.toUnsignedInt(bytes[1]);
            boolean uniqueLocal = (first & 0xFE) == 0xFC;
            boolean siteLocal = first == 0xFE && (second & 0xC0) == 0xC0;
            boolean linkLocal = first == 0xFE && (second & 0xC0) == 0x80;
            boolean unspecifiedOrLoopbackPrefix = first == 0 && allZero(bytes, 0, 15);
            return uniqueLocal || siteLocal || linkLocal || unspecifiedOrLoopbackPrefix;
        }
        return true;
    }

    private static Check denied(String reason) {
        return new Check(false, reason, null, List.of());
    }

    private static boolean blockedIpv4(byte[] bytes, int offset) {
        int first = Byte.toUnsignedInt(bytes[offset]);
        int second = Byte.toUnsignedInt(bytes[offset + 1]);
        int third = Byte.toUnsignedInt(bytes[offset + 2]);
        return first == 0 || first == 10 || first == 127
                || (first == 172 && second >= 16 && second <= 31)
                || (first == 192 && second == 168)
                || (first == 192 && second == 0 && (third == 0 || third == 2))
                || (first == 169 && second == 254)
                || (first == 100 && second >= 64 && second <= 127)
                || (first == 198 && (second == 18 || second == 19 || second == 51 && third == 100))
                || (first == 203 && second == 0 && third == 113)
                || first >= 224;
    }

    private static boolean isIpv4Mapped(byte[] bytes) {
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) {
                return false;
            }
        }
        return bytes[10] == (byte) 0xFF && bytes[11] == (byte) 0xFF;
    }

    private static boolean allZero(byte[] bytes, int from, int to) {
        for (int i = from; i <= to; i++) {
            if (bytes[i] != 0) {
                return false;
            }
        }
        return true;
    }
}
