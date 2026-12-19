package com.rankquest.auctionhouse;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Luat nghiep vu thuan tuy (khong dependency Minecraft/DB) - de test. */
public final class AhEngine {

    private static final Pattern PRICE_SHORT = Pattern.compile("^([0-9]+(?:[.,][0-9]+)?)\\s*([kKmM]?)$");

    public enum SellError { NONE, EMPTY_HELD, BAD_PRICE, BELOW_MIN, ABOVE_MAX, LIMIT, BLOCKED, ERROR }

    public final long expirationMillis;
    public final BigDecimal minPrice;
    public final BigDecimal maxPrice;
    public final double feePercent;

    public AhConfig cfg;

    public AhEngine(AhConfig cfg) {
        this.cfg = cfg;
        this.expirationMillis = cfg.default_expiration_hours * 3_600_000L;
        this.minPrice = cfg.minPrice();
        this.maxPrice = cfg.maxPrice();
        this.feePercent = cfg.listing_fee_percent;
    }

    /** "/ah sell 4.2k" -> 4200. Nhan K/M, dau phay Viet Nam. */
    public static BigDecimal parsePrice(String raw) {
        if (raw == null || raw.isBlank()) return null;
        Matcher m = PRICE_SHORT.matcher(raw.trim());
        if (!m.matches()) return null;
        String num = m.group(1).replace(',', '.');
        BigDecimal value;
        try {
            value = new BigDecimal(num);
        } catch (NumberFormatException e) {
            return null;
        }
        String suffix = m.group(2).toUpperCase(Locale.ROOT);
        return switch (suffix) {
            case "K" -> normalizeScale(value.multiply(BigDecimal.valueOf(1_000)));
            case "M" -> normalizeScale(value.multiply(BigDecimal.valueOf(1_000_000)));
            default -> normalizeScale(value);
        };
    }

    /** 4.2k -> 4200 (scale 0, khong đuôi .0 xấu trong GUI); 0.5 giu nguyên 0.5. */
    private static BigDecimal normalizeScale(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    public boolean priceInRange(BigDecimal price) {
        return price != null && price.signum() > 0
                && price.compareTo(minPrice) >= 0 && price.compareTo(maxPrice) <= 0;
    }

    public SellError validateSell(BigDecimal price, int activeListings, int maxListings) {
        if (price == null) return SellError.BAD_PRICE;
        if (price.signum() <= 0) return SellError.BAD_PRICE;
        if (price.compareTo(minPrice) < 0) return SellError.BELOW_MIN;
        if (price.compareTo(maxPrice) > 0) return SellError.ABOVE_MAX;
        if (activeListings >= maxListings) return SellError.LIMIT;
        return SellError.NONE;
    }

    /** Phi dang ban = phi co dinh + phan tram gia (feePercent 2.0 = 2%). */
    public BigDecimal listingFee(BigDecimal price) {
        BigDecimal fee = cfg.listingFee();
        if (feePercent > 0 && price != null) {
            fee = fee.add(price.multiply(BigDecimal.valueOf(feePercent)
                            .divide(BigDecimal.valueOf(100), 6, RoundingMode.DOWN))
                    .setScale(2, RoundingMode.DOWN));
        }
        return fee.max(BigDecimal.ZERO);
    }

    public boolean expired(long expiresAtMillis, long nowMillis) {
        return nowMillis >= expiresAtMillis;
    }

    public static String newListingId() {
        return "ah-" + UUID.randomUUID();
    }

    /** Khoa idempotency: cung listing + cung nguoi mua chi thanh cong 1 lan. */
    public static String purchaseKey(String listingId, String buyerUuid) {
        return "ah-buy:" + listingId + ":" + buyerUuid;
    }

    public static String feeKey(String listingId) {
        return "ah-fee:" + listingId;
    }
}
