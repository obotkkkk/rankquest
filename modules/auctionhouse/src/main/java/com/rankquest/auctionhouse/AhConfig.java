package com.rankquest.auctionhouse;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** config/auctionhouse/{config.json,blacklist.json} - dung Gson, validate, khong mat listing khi reload. */
public final class AhConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    // ----- config.json -----
    public boolean enabled = true;
    public String currency = "POINT";
    public int max_listings_default = 10;
    public int max_listings_op = 20;
    public int default_expiration_hours = 48;
    public String min_price = "100";
    public String max_price = "100000000";
    public String listing_fee = "0";
    public double listing_fee_percent = 0.0;
    /** Danh muc thue tren giao dich mua - REUSE TaxService cua Core, khong thue 2 lan. */
    public String transaction_tax_category = "auction_fee";
    public boolean allow_self_purchase = false;
    public boolean offline_payout = true;
    public boolean pending_item_storage = true;
    public int pending_payment_timeout_seconds = 90;
    public boolean announce_new_listing = true;
    public int page_size = 28;

    // ----- blacklist.json -----
    public List<String> blocked_item_ids = new ArrayList<>();
    public List<String> blocked_components = new ArrayList<>(List.of("gp:item_type"));
    public List<String> blocked_name_keywords = new ArrayList<>();
    public boolean blocked_uuid_locked = true;
    public boolean block_admin_items = true;

    public BigDecimal minPrice() { return dec(min_price, "100"); }
    public BigDecimal maxPrice() { return dec(max_price, "100000000"); }
    public BigDecimal listingFee() { return dec(listing_fee, "0"); }

    public int maxListings(boolean op) {
        return op ? Math.max(max_listings_default, max_listings_op) : max_listings_default;
    }

    public void normalize() {
        max_listings_default = Math.max(1, Math.min(45, max_listings_default));
        max_listings_op = Math.max(max_listings_default, Math.min(45, max_listings_op));
        default_expiration_hours = Math.max(1, Math.min(24 * 30, default_expiration_hours));
        if (minPrice().signum() < 0) min_price = "0";
        if (maxPrice().signum() <= 0 || maxPrice().compareTo(minPrice()) < 0) max_price = "100000000";
        if (listingFee().signum() < 0) listing_fee = "0";
        listing_fee_percent = Math.max(0.0, Math.min(100.0, listing_fee_percent));
        pending_payment_timeout_seconds = Math.max(15, Math.min(3600, pending_payment_timeout_seconds));
        page_size = Math.max(7, Math.min(28, page_size));
        if (transaction_tax_category == null || transaction_tax_category.isBlank()) {
            transaction_tax_category = "auction_fee";
        }
        if (blocked_components == null) blocked_components = new ArrayList<>();
        if (blocked_item_ids == null) blocked_item_ids = new ArrayList<>();
        if (blocked_name_keywords == null) blocked_name_keywords = new ArrayList<>();
    }

    private static BigDecimal dec(String raw, String fallback) {
        try {
            return raw == null || raw.isBlank() ? new BigDecimal(fallback) : new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            return new BigDecimal(fallback);
        }
    }

    private Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("auctionhouse");
    }

    /** Nạp config + blacklist; file không hợp lệ -> giữ giá trị mặc định, không crash. */
    public static AhConfig load() {
        AhConfig cfg = new AhConfig();
        try {
            Path dir = cfg.dir();
            Files.createDirectories(dir);
            copyDefault(dir.resolve("config.json"), "/rankquest/auctionhouse/config.json");
            copyDefault(dir.resolve("blacklist.json"), "/rankquest/auctionhouse/blacklist.json");
            readInto(dir.resolve("config.json"), cfg, false);
            readInto(dir.resolve("blacklist.json"), cfg, true);
        } catch (Throwable t) {
            LOGGER.warn("[AuctionHouse] khong doc duoc config, dung mac dinh: {}", t.toString());
        }
        cfg.normalize();
        return cfg;
    }

    public static AhConfig reload() {
        return load();
    }

    private static void copyDefault(Path target, String resource) throws Exception {
        if (Files.notExists(target)) {
            try (InputStream in = AhConfig.class.getResourceAsStream(resource)) {
                if (in != null) Files.write(target, in.readAllBytes());
            }
        }
    }

    private static void readInto(Path file, AhConfig cfg, boolean blacklistOnly) {
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            AhConfig parsed = GSON.fromJson(json, AhConfig.class);
            if (parsed == null) return;
            if (!blacklistOnly) {
                cfg.enabled = parsed.enabled;
                cfg.max_listings_default = parsed.max_listings_default;
                cfg.max_listings_op = parsed.max_listings_op;
                cfg.default_expiration_hours = parsed.default_expiration_hours;
                cfg.min_price = parsed.min_price;
                cfg.max_price = parsed.max_price;
                cfg.listing_fee = parsed.listing_fee;
                cfg.listing_fee_percent = parsed.listing_fee_percent;
                cfg.transaction_tax_category = parsed.transaction_tax_category;
                cfg.allow_self_purchase = parsed.allow_self_purchase;
                cfg.offline_payout = parsed.offline_payout;
                cfg.pending_item_storage = parsed.pending_item_storage;
                cfg.pending_payment_timeout_seconds = parsed.pending_payment_timeout_seconds;
                cfg.announce_new_listing = parsed.announce_new_listing;
                cfg.page_size = parsed.page_size;
            } else {
                if (parsed.blocked_item_ids != null) cfg.blocked_item_ids = parsed.blocked_item_ids;
                if (parsed.blocked_components != null) cfg.blocked_components = parsed.blocked_components;
                if (parsed.blocked_name_keywords != null) cfg.blocked_name_keywords = parsed.blocked_name_keywords;
                cfg.blocked_uuid_locked = parsed.blocked_uuid_locked;
                cfg.block_admin_items = parsed.block_admin_items;
            }
        } catch (Exception e) {
            LOGGER.error("[AuctionHouse] loi doc {}: {} - giu cau hinh hien tai", file.getFileName(), e.toString());
        }
    }
}
