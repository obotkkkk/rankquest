package com.rankquest.rank;

import com.rankquest.api.Perks;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.util.NameKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Mua rank, kho rank, rank dang dung, ve (ticket), rank tu tao.
 *
 * Mua rank = 1 transaction: kiem tra so du -> tru Point -> ghi player_ranks -> ghi lich su.
 * Khong mua trung; doi rank khong mat rank cu.
 */
public final class RankManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** rank so huu. */
    public record OwnedRank(String rankId, String name, String prefix, String source, long acquiredAt) {
    }

    private final DatabaseManager db;
    private final EconomyManager economy;
    private final RankStore store;
    private final TicketStore ticketStore;
    private final CustomRanks customRanks;

    /** Cache quyen loi + prefix theo nguoi choi (quest hoi rat nhieu lan/giay). */
    private final java.util.Map<String, Perks> perksCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, String> prefixCache = new java.util.concurrent.ConcurrentHashMap<>();
    /** Cache prefix cua rank tu tao (doc tren DB thread trong preload - khong cham server thread). */
    private final java.util.Map<String, String> customPrefixCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** Cache ability (AbilityTicker hoi moi giay/nguoi, khong cache se query DB lien tuc). */
    private final java.util.Map<String, java.util.List<String>> abilityCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, String> activeRankCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<String> loading =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Tran so muc cache de RAM khong phinh khi server chay lau / nhieu nick. */
    private static final int CACHE_MAX = 2048;

    public RankManager(DatabaseManager db, EconomyManager economy, RankStore store) {
        this(db, economy, store, null);
    }

    public RankManager(DatabaseManager db, EconomyManager economy, RankStore store, TicketStore ticketStore) {
        this.db = db;
        this.economy = economy;
        this.store = store;
        this.ticketStore = ticketStore;
        this.customRanks = new CustomRanks(db);
    }

    public TicketStore ticketStore() {
        return ticketStore;
    }

    public CustomRanks customRanks() {
        return customRanks;
    }

    public record RankSnapshot(String activeId, int balance, java.util.Set<String> owned) {}

    public void rankSnapshotAsync(String playerName, java.util.function.Consumer<RankSnapshot> callback) {
        String name = NameKey.of(playerName);
        db.async("rank.gui.snapshot." + name, () -> {
            String active = null;
            int balance = economy.balanceSyncOnDbThread(name);
            java.util.Set<String> owned = java.util.concurrent.ConcurrentHashMap.newKeySet();
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT rank_id FROM player_ranks WHERE player_name = ?")) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) owned.add(rs.getString(1));
                }
            } catch (SQLException e) {
                LOGGER.warn("[RankQuest] loi doc snapshot GUI rank cho {}: {}", name, e.toString());
            }
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT rank_id FROM player_active_rank WHERE player_name = ?")) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) active = rs.getString(1);
                }
            } catch (SQLException e) {
                LOGGER.warn("[RankQuest] loi doc rank dang dung cho {}: {}", name, e.toString());
            }
            RankSnapshot snapshot = new RankSnapshot(active, balance, java.util.Set.copyOf(owned));
            var server = com.rankquest.api.RankQuestAPI.server();
            if (server != null) server.execute(() -> callback.accept(snapshot));
        });
    }

    // ---------------- ve tao rank (/shopvip) ----------------

    /** Mua ve bang Point: tru Point, tra ve item o phia GUI. */
    public void buyTicket(String playerName, String ticketId, int amount, Consumer<String> reply) {
        String name = NameKey.of(playerName);
        db.async("rank.buyTicket", () -> {
            String message;
            TicketDef def = ticketStore == null ? null : ticketStore.byId(ticketId);
            try {
                if (def == null || !def.enabled()) {
                    message = "§c✘ Vé không tồn tại hoặc đã tắt.";
                } else if (isBot(name)) {
                    message = "§c✘ Bot không mua được vé.";
                } else {
                    int cost = def.price() * amount;
                    int balance = economy.balanceSyncOnDbThread(name);
                    if (balance < cost) {
                        message = "§c✘ Không đủ Point: cần §e" + cost + "§c, bạn có §e" + balance
                                + "§c (thiếu §e" + (cost - balance) + "§c).";
                    } else {
                        var paid = economy.subtractUpToDirect(name, cost,
                                "vip.ticket." + def.id(), "vip:" + def.id() + ":" + name + ":" + amount, name);
                        if (!paid.ok()) {
                            message = "§c✘ Không trừ được Point: " + paid.error();
                        } else {
                            try (PreparedStatement ps = db.connection().prepareStatement(
                                    "INSERT INTO player_tickets(player_name, ticket_id, amount) VALUES (?, ?, ?) "
                                            + "ON CONFLICT(player_name, ticket_id) DO UPDATE SET "
                                            + "amount = amount + excluded.amount")) {
                                ps.setString(1, name);
                                ps.setString(2, def.id());
                                ps.setInt(3, amount);
                                ps.executeUpdate();
                            }
                            message = "§a✔ Mua thành công §f" + amount + "x " + def.name()
                                    + "§a! Trả §e" + cost + " Point§a, còn §e" + (balance - cost) + " Point§a.";
                        }
                    }
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi mua ve: {}", e.toString());
                message = "§c✘ Mua vé thất bại: lỗi cơ sở dữ liệu.";
            }
            replyOnServerThread(reply, message);
        });
    }

    /** So ve theo loai (da mua, chua dung). */
    public int ticketsOwned(String playerName, String ticketId) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT amount FROM player_tickets WHERE player_name = ? AND ticket_id = ?")) {
                    ps.setString(1, name);
                    ps.setString(2, ticketId);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getInt(1) : 0;
                    }
                }
            });
        } catch (Exception e) {
            return 0;
        }
    }

    /** Tru 1 ve trong DB (khi da tao rank thanh cong). */
    private void consumeTicketDirect(String name, String ticketId) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE player_tickets SET amount = amount - 1 WHERE player_name = ? AND ticket_id = ? AND amount > 0")) {
            ps.setString(1, name);
            ps.setString(2, ticketId);
            ps.executeUpdate();
        }
    }

    /**
     * Tao rank rieng tu ve: kiem tra ve -> ghi custom_ranks + player_ranks -> dat lam rank dang dung.
     * Tra ve thong bao cho rieng nguoi choi.
     */
    /** Doi & -> § de nguoi choi tu dat mau cho ten rank. */
    private static String chuanHoaTenRank(String raw) {
        if (raw == null) {
            return "";
        }
        String out = raw.trim().replace('&', '§');
        // bo cac ma khong hop le ngoai danh sach cho phep
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.length(); i++) {
            char c = out.charAt(i);
            if (c == '§') {
                if (i + 1 >= out.length()) {
                    // § lở lửng cuối chuỗi -> bỏ (tránh ăn ký tự đầu của tên khi ghép)
                    continue;
                }
                char code = Character.toLowerCase(out.charAt(i + 1));
                if ("0123456789abcdefklmnorx".indexOf(code) >= 0) {
                    sb.append('§').append(code);
                    i++;
                    continue;
                }
                continue; // § lung -> bo
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String visiblePlain(String text) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '§' && i + 1 < text.length()) {
                i++;
                continue;
            }
            sb.append(text.charAt(i));
        }
        return sb.toString();
    }

    /** So ky tu nhin thay (bo ma mau). */
    private static int visibleLength(String text) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '§' && i + 1 < text.length()) {
                i++;
                continue;
            }
            n++;
        }
        return n;
    }

    /**
     * Tao rank tu ve - bat dong bo tren thread DB, khong block server thread (chat handler).
     * Ket qua (thong bao) tra ve qua callback tren server thread.
     */
    public void createCustomRankFromTicketAsync(String playerName, String ticketId, String customName,
                                                java.util.function.Consumer<String> reply) {
        String name = NameKey.of(playerName);
        String display = chuanHoaTenRank(customName);
        TicketDef def = ticketStore == null ? null : ticketStore.byId(ticketId);
        db.async("rank.createCustomTicket", () -> {
            String message = createCustomRankLocked(name, display, def);
            replyOnServerThread(reply, message);
        });
    }

    /**
     * Tao rank tu ve - dong bo (dung cho test / API cu). Trong game hay dung
     * {@link #createCustomRankFromTicketAsync} de khong block server thread.
     */
    public String createCustomRankFromTicket(String playerName, String ticketId, String customName) {
        String name = NameKey.of(playerName);
        String display = chuanHoaTenRank(customName);
        TicketDef def = ticketStore == null ? null : ticketStore.byId(ticketId);
        try {
            return db.sync(() -> createCustomRankLocked(name, display, def));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi tao rank tu ve: {}", e.toString());
            return "§c✘ Lỗi cơ sở dữ liệu, chưa tạo rank (vé giữ nguyên).";
        }
    }

    /** Logic tao rank tu ve - CHI chay tren thread DB. */
    private String createCustomRankLocked(String name, String display, TicketDef def) {
        if (isBot(name)) {
            return "§c✘ Bot không tạo được rank.";
        }
        if (def == null || !def.enabled()) {
            return "§c✘ Vé không hợp lệ hoặc đã tắt.";
        }
        if (visibleLength(display) < 2 || visibleLength(display) > def.maxNameLen()) {
            return "§c✘ Tên rank phải từ §e2§c đến §e" + def.maxNameLen() + "§c ký tự (không tính mã màu).";
        }
        if (display.length() > 60) {
            return "§c✘ Tên rank quá dài.";
        }
        String rankId = "custom:" + visiblePlain(display).toLowerCase(Locale.ROOT)
                .replace(' ', '_').replace("§", "");
        try {
            return db.sync(() -> {
                if (ticketsOwnedOnDbThread(name, def.id()) < 1) {
                    return "§c✘ Bạn không có " + def.name() + " trong kho vé.";
                }
                if (store.byId(rankId) != null || customRanks.direct(rankId) != null) {
                    return "§c✘ Đã có rank tên này, chọn tên khác.";
                }
                consumeTicketDirect(name, def.id());
                customRanks.insertDirect(name, rankId, display, def);
                invalidate(name);
                return "§a✔ Tạo thành công rank " + def.prefixFor(display) + "§a và đã dùng luôn."
                        + " Xem ở §e/khorank§a.";
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi tao rank tu ve: {}", e.toString());
            return "§c✘ Lỗi cơ sở dữ liệu, chưa tạo rank (vé giữ nguyên).";
        }
    }

    private int ticketsOwnedOnDbThread(String name, String ticketId) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT amount FROM player_tickets WHERE player_name = ? AND ticket_id = ?")) {
            ps.setString(1, name);
            ps.setString(2, ticketId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** Bot khong tinh vao he thong rank (rank hien thi la [bot]). */
    public boolean isBot(String playerName) {
        try {
            return RankQuestAPI.permissions().isBot(playerName);
        } catch (RuntimeException e) {
            return false; // core chua san sang (vd. trong test) -> coi nhu nguoi thuong
        }
    }

    /** Prefix hien thi: bot -> [BOT], nguoi thuong -> rank dang dung (co the rong). */
    public String displayPrefix(String playerName) {
        try {
            if (isBot(playerName)) {
                return "§8[§7BOT§8] §7";
            }
            String prefix = activePrefix(playerName);
            return prefix == null ? "" : prefix + " ";
        } catch (RuntimeException e) {
            LOGGER.warn("[RankQuest] khong lay duoc prefix cua {}: {}", playerName, e.toString());
            return "";
        }
    }

    public RankStore store() {
        return store;
    }

    // ---------------- mua / chon rank ----------------

    public void purchase(String playerName, String rankId, Consumer<String> reply) {
        String name = NameKey.of(playerName);
        db.async("rank.purchase", () -> {
            String message;
            try {
                message = purchaseLocked(name, rankId);
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi mua rank: {}", e.toString());
                message = "§c✘ Mua thất bại: lỗi cơ sở dữ liệu, giao dịch đã huỷ (không trừ Point).";
            }
            replyOnServerThread(reply, message);
        });
    }

    private String purchaseLocked(String name, String rankId) throws SQLException {
        if (isBot(name)) {
            return "§c✘ Mua thất bại: bot không được mua rank (rank của bot là [BOT]).";
        }
        RankDef rank = store.byId(rankId);
        if (rank == null) {
            return "§c✘ Mua thất bại: không có rank id §e" + rankId + "§c.";
        }
        if (!rank.enabled()) {
            return "§c✘ Mua thất bại: rank §f" + rank.displayName() + " §cđang bị tắt.";
        }
        if (ownsDirect(name, rank.id())) {
            return "§c✘ Bạn đã sở hữu rank §f" + rank.displayName() + "§c rồi. Dùng §e/rank use "
                    + rank.id() + " §cđể chọn.";
        }
        int balance = economy.balanceSyncOnDbThread(name);
        if (balance < rank.price()) {
            return "§c✘ Không đủ Point: cần §e" + rank.price() + "§c, bạn có §e" + balance
                    + "§c (thiếu §e" + (rank.price() - balance) + "§c).";
        }

        Connection conn = db.connection();
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            EconomyManager.Result paid = economy.subtractUpToDirect(name, rank.price(),
                    "rank.purchase." + rank.id(), "rank:" + rank.id() + ":" + name, name);
            if (!paid.ok()) {
                conn.rollback();
                return "§cKhông trừ được Point: " + paid.error();
            }
            try (PreparedStatement ins = conn.prepareStatement(
                    "INSERT OR IGNORE INTO player_ranks(player_name, rank_id, source, name_override, price_paid, acquired_at) "
                            + "VALUES (?, ?, 'PURCHASE', NULL, ?, ?)");
                 PreparedStatement hist = conn.prepareStatement(
                         "INSERT INTO rank_purchases(player_name, rank_id, price, created_at) VALUES (?, ?, ?, ?)");
                 PreparedStatement active = conn.prepareStatement(
                         "INSERT INTO player_active_rank(player_name, rank_id, updated_at) VALUES (?, ?, ?) "
                                 + "ON CONFLICT(player_name) DO UPDATE SET rank_id = excluded.rank_id, "
                                 + "updated_at = excluded.updated_at")) {
                long now = System.currentTimeMillis() / 1000L;
                ins.setString(1, name);
                ins.setString(2, rank.id());
                ins.setInt(3, rank.price());
                ins.setLong(4, now);
                ins.executeUpdate();

                hist.setString(1, name);
                hist.setString(2, rank.id());
                hist.setInt(3, rank.price());
                hist.setLong(4, now);
                hist.executeUpdate();

                active.setString(1, name);
                active.setString(2, rank.id());
                active.setLong(3, now);
                active.executeUpdate();
            }
            conn.commit();
            invalidate(name);
            return "§a✔ Mua thành công rank " + rank.displayName() + "§a! Trả §e" + rank.price()
                    + " Point§a, số dư còn §e" + (balance - rank.price()) + " Point§a.";
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }

    public void setActive(String playerName, String rankId, Consumer<String> reply) {
        String name = NameKey.of(playerName);
        db.async("rank.setActive", () -> {
            String message;
            try {
                RankDef rank = store.byId(rankId);
                CustomRanks.CustomRank custom = rank == null ? customRanks.direct(rankId) : null;
                if (isBot(name)) {
                    message = "§cBot không dùng rank được (rank của bot là [BOT]).";
                } else if (rank == null && custom == null) {
                    message = "§cKhông có rank này.";
                } else if (!ownsDirect(name, rankId)) {
                    message = "§cBạn chưa sở hữu rank này.";
                } else {
                    long now = System.currentTimeMillis() / 1000L;
                    try (PreparedStatement ps = db.connection().prepareStatement(
                            "INSERT INTO player_active_rank(player_name, rank_id, updated_at) VALUES (?, ?, ?) "
                                    + "ON CONFLICT(player_name) DO UPDATE SET rank_id = excluded.rank_id, "
                                    + "updated_at = excluded.updated_at")) {
                        ps.setString(1, name);
                        ps.setString(2, rankId);
                        ps.setLong(3, now);
                        ps.executeUpdate();
                    }
                    invalidate(name);
                    String label = rank != null ? rank.displayName() : custom.display();
                    message = "§aĐã chọn rank §f" + label + "§a.";
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi chon rank: {}", e.toString());
                message = "§cLỗi cơ sở dữ liệu.";
            }
            replyOnServerThread(reply, message);
        });
    }

    // ---------------- truy van ----------------

    /** Nhu owns() nhung goi duoc tu trong luong DB (khong xep hang lai -> khong deadlock). */
    private boolean ownsDirect(String name, String rankId) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT 1 FROM player_ranks WHERE player_name = ? AND rank_id = ?")) {
            ps.setString(1, name);
            ps.setString(2, rankId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public boolean owns(String playerName, String rankId) {
        String name = NameKey.of(playerName);
        if (name.isEmpty() || rankId == null) {
            return false;
        }
        try {
            return db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT 1 FROM player_ranks WHERE player_name = ? AND rank_id = ?")) {
                    ps.setString(1, name);
                    ps.setString(2, rankId);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next();
                    }
                }
            });
        } catch (Exception e) {
            return false;
        }
    }

    public List<OwnedRank> owned(String playerName) {
        String name = NameKey.of(playerName);
        if (name.isEmpty()) {
            return List.of();
        }
        try {
            return db.sync(() -> {
                List<OwnedRank> out = new ArrayList<>();
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT rank_id, source, acquired_at, name_override FROM player_ranks "
                                + "WHERE player_name = ? ORDER BY acquired_at DESC")) {
                    ps.setString(1, name);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String rankId = rs.getString(1);
                            RankDef def = store.byId(rankId);
                            CustomRanks.CustomRank custom = def == null ? customRanks.direct(rankId) : null;
                            String display = def != null ? def.displayName()
                                    : (custom != null ? custom.display()
                                    : (rs.getString(4) == null ? rankId : rs.getString(4)));
                            String prefix = def != null ? def.prefix()
                                    : (custom != null ? custom.prefix() : "§7" + display);
                            out.add(new OwnedRank(rankId, display, prefix, rs.getString(2), rs.getLong(3)));
                        }
                    }
                }
                return out;
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi doc kho rank: {}", e.toString());
            return List.of();
        }
    }

    public String activeRankId(String playerName) {
        String name = NameKey.of(playerName);
        String cached = activeRankCache.get(name);
        if (cached != null) {
            return cached.isEmpty() ? null : cached;
        }
        preload(name);
        return null;
    }

    public void preload(String playerName) {
        String name = NameKey.of(playerName);
        if (name.isEmpty() || !loading.add(name)) {
            return;
        }
        db.async("rank.preload." + name, () -> {
            try {
                String active = null;
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT rank_id FROM player_active_rank WHERE player_name = ?")) {
                    ps.setString(1, name);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            active = rs.getString(1);
                        }
                    }
                }
                activeRankCache.put(name, active == null ? "" : active);
                RankDef def = store.byId(active);
                CustomRanks.CustomRank custom = def == null ? customRanks.direct(active) : null;
                if (custom != null) {
                    customPrefixCache.put(name, custom.prefix());
                } else {
                    customPrefixCache.put(name, "");
                }
                if (def != null) {
                    prefixCache.put(name, def.prefix());
                    perksCache.put(name, def.perks() == null ? Perks.NONE : def.perks());
                    List<String> abilities = def.abilitiesSafe();
                    abilityCache.put(name, abilities.isEmpty() ? List.of() : List.copyOf(abilities));
                } else if (custom != null) {
                    prefixCache.put(name, custom.prefix());
                    perksCache.put(name, custom.perks() == null ? Perks.NONE : custom.perks());
                    abilityCache.put(name, List.of());
                } else {
                    prefixCache.put(name, "");
                    perksCache.put(name, Perks.NONE);
                    abilityCache.put(name, List.of());
                }
                trimCaches();
            } catch (SQLException e) {
                LOGGER.warn("[RankQuest] loi preload rank cho {}: {}", name, e.toString());
                activeRankCache.put(name, "");
                prefixCache.put(name, "");
                perksCache.put(name, Perks.NONE);
                abilityCache.put(name, List.of());
            } finally {
                loading.remove(name);
            }
        });
    }

    /**
     * Prefix hien thi cua rank dang dung (da co ma mau), null neu chua co / cache chua nap.
     * Chi doc cache - khong bao gio cham DB (an toan goi tu server thread).
     */
    public String activePrefix(String playerName) {
        String key = NameKey.of(playerName);
        if (prefixCache.containsKey(key)) {
            String cached = prefixCache.get(key);
            return cached.isEmpty() ? null : cached; // "" = da biet la khong co rank
        }
        // Cache lanh: nap nen bat dong bo, lan doc ke tiep se co gia tri
        String value = activePrefixUncached(playerName);
        if (value != null) {
            trimCaches();
            prefixCache.put(key, value);
        }
        return value;
    }

    /**
     * Prefix tu CACHE thoi - khong bao gio query DB (duoc goi tu server thread: chat, nametag).
     * Cache duoc nap bat dong bo boi {@link #preload} (join, doi rank, dinh ky).
     * Chua co du lieu -> tra ve null va kich hoat preload; lan doc sau se co gia tri.
     */
    private String activePrefixUncached(String playerName) {
        String active = activeRankCache.get(playerName);
        if (active == null) {
            preload(playerName);
            return null;
        }
        RankDef def = store.byId(active);
        if (def != null) {
            return def.prefix();
        }
        if (active.isEmpty()) {
            return null;
        }
        String prefix = customPrefixCache.get(playerName);
        if (prefix == null) {
            preload(playerName);
        }
        return prefix.isEmpty() ? null : prefix;
    }

    /** Quyen loi cua rank dang dung (quest slots, cancel, bonus thuong). */
    /** Xoa cache cua 1 nguoi (goi khi doi rank). */
    public void invalidate(String playerName) {
        String name = NameKey.of(playerName);
        perksCache.remove(name);
        prefixCache.remove(name);
        customPrefixCache.remove(name);
        abilityCache.remove(name);
        activeRankCache.remove(name);
        preload(name);
    }

    public void invalidateAll() {
        perksCache.clear();
        prefixCache.clear();
        customPrefixCache.clear();
        abilityCache.clear();
    }

    /** Don cache cua nguoi choi vua thoat (khong giu RAM vo ich). */
    public void forget(String playerName) {
        invalidate(playerName);
    }

    private void trimCaches() {
        if (perksCache.size() > CACHE_MAX) {
            trimOne(perksCache);
        }
        if (prefixCache.size() > CACHE_MAX) {
            trimOne(prefixCache);
        }
        if (abilityCache.size() > CACHE_MAX) {
            trimOne(abilityCache);
        }
        if (activeRankCache.size() > CACHE_MAX) {
            trimOne(activeRankCache);
        }
        if (customPrefixCache.size() > CACHE_MAX) {
            trimOne(customPrefixCache);
        }
    }

    private void trimOne(java.util.Map<String, ?> map) {
        int remove = map.size() - CACHE_MAX + 128;
        for (java.util.Iterator<String> it = map.keySet().iterator(); it.hasNext() && remove > 0; remove--) {
            it.next();
            it.remove();
        }
    }

    /** Ability cua rank dang dung (vd. sneak_invisibility). */
    public java.util.List<String> abilitiesFor(String playerName) {
        if (isBot(playerName)) {
            return java.util.List.of();
        }
        String key = NameKey.of(playerName);
        java.util.List<String> cached = abilityCache.get(key);
        if (cached != null) {
            return cached;
        }
        preload(key);
        return java.util.List.of();
    }

    public Perks perksFor(String playerName) {
        if (isBot(playerName)) {
            return Perks.NONE;
        }
        Perks cached = perksCache.get(NameKey.of(playerName));
        if (cached != null) {
            return cached;
        }
        preload(NameKey.of(playerName));
        return Perks.NONE;
    }

    private Perks perksForUncached(String playerName) {
        String active = activeRankId(playerName);
        RankDef def = store.byId(active);
        if (def != null) {
            return def.perks() == null ? Perks.NONE : def.perks();
        }
        CustomRanks.CustomRank custom = customRanks.get(active);
        return custom == null || custom.perks() == null ? Perks.NONE : custom.perks();
    }

    // ---------------- ve (ticket) ----------------

    public int tickets(String playerName) {
        if (isBot(playerName)) {
            return 0;
        }
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT amount FROM tickets WHERE player_name = ?")) {
                    ps.setString(1, name);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getInt(1) : 0;
                    }
                }
            });
        } catch (Exception e) {
            return 0;
        }
    }

    public void addTickets(String playerName, int amount, Consumer<String> reply) {
        String name = NameKey.of(playerName);
        db.async("rank.tickets", () -> {
            String message;
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "INSERT INTO tickets(player_name, amount) VALUES (?, ?) "
                            + "ON CONFLICT(player_name) DO UPDATE SET amount = amount + excluded.amount")) {
                ps.setString(1, name);
                ps.setInt(2, amount);
                ps.executeUpdate();
                message = "§aĐã thêm §e" + amount + " vé cho §f" + name + "§a.";
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi them ve: {}", e.toString());
                message = "§cLỗi cơ sở dữ liệu.";
            }
            replyOnServerThread(reply, message);
        });
    }

    // ---------------- rank tu tao (bang ve) ----------------

    public void createCustomRank(String playerName, String customName, Consumer<String> reply) {
        String name = NameKey.of(playerName);
        String display = customName == null ? "" : customName.trim();
        db.async("rank.createCustom", () -> {
            String message;
            try {
                if (isBot(name)) {
                    message = "§cBot không tạo được rank.";
                } else if (display.length() < 2 || display.length() > 20) {
                    message = "§cTên rank phải từ 2 đến 20 ký tự.";
                } else if (display.contains("§")) {
                    message = "§cTên rank không được chứa mã màu.";
                } else if (tickets(name) < 1) {
                    message = "§cBạn cần §e1 vé§c để tạo rank. Dùng §e/ticket§c để xem.";
                } else {
                    String rankId = "custom:" + visiblePlain(display).toLowerCase(Locale.ROOT)
                .replace(' ', '_').replace("§", "");
                    if (store.byId(rankId) != null || owns(name, rankId)) {
                        message = "§cBạn đã có rank với tên này.";
                    } else {
                        long now = System.currentTimeMillis() / 1000L;
                        try (PreparedStatement use = db.connection().prepareStatement(
                                "UPDATE tickets SET amount = amount - 1 WHERE player_name = ? AND amount > 0");
                             PreparedStatement ins = db.connection().prepareStatement(
                                     "INSERT INTO player_ranks(player_name, rank_id, source, name_override, price_paid, acquired_at) "
                                             + "VALUES (?, ?, 'CUSTOM', ?, 0, ?)")) {
                            use.setString(1, name);
                            int used = use.executeUpdate();
                            if (used == 0) {
                                message = "§cBạn không còn vé.";
                            } else {
                                ins.setString(1, name);
                                ins.setString(2, rankId);
                                ins.setString(3, display);
                                ins.setLong(4, now);
                                ins.executeUpdate();
                                message = "§aĐã tạo rank tự chọn: §f" + display + "§a (đã trừ 1 vé).";
                            }
                        }
                    }
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi tao rank tu chon: {}", e.toString());
                message = "§cLỗi cơ sở dữ liệu.";
            }
            replyOnServerThread(reply, message);
        });
    }

    /** Admin cap rank truc tiep (khong tru Point). */
    public void adminGive(String playerName, String rankId, Consumer<String> reply) {
        String name = NameKey.of(playerName);
        db.async("rank.adminGive", () -> {
            String message;
            try {
                RankDef rank = store.byId(rankId);
                if (isBot(name)) {
                    message = "§cBot không nhận rank (rank của bot là [BOT]).";
                } else if (rank == null) {
                    message = "§cKhông có rank id: " + rankId;
                } else {
                    long now = System.currentTimeMillis() / 1000L;
                    try (PreparedStatement ps = db.connection().prepareStatement(
                            "INSERT OR IGNORE INTO player_ranks(player_name, rank_id, source, name_override, price_paid, acquired_at) "
                                    + "VALUES (?, ?, 'ADMIN', NULL, 0, ?)")) {
                        ps.setString(1, name);
                        ps.setString(2, rank.id());
                        ps.setLong(3, now);
                        ps.executeUpdate();
                    }
                    invalidate(name);
                    message = "§aĐã cấp rank " + rank.displayName() + " cho " + name + ".";
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi cap rank: {}", e.toString());
                message = "§cLỗi cơ sở dữ liệu.";
            }
            replyOnServerThread(reply, message);
        });
    }

    /** Admin thu hoi rank. */
    public void adminRemove(String playerName, String rankId, Consumer<String> reply) {
        String name = NameKey.of(playerName);
        db.async("rank.adminRemove", () -> {
            String message;
            try {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "DELETE FROM player_ranks WHERE player_name = ? AND rank_id = ?")) {
                    ps.setString(1, name);
                    ps.setString(2, rankId);
                    int n = ps.executeUpdate();
                    invalidate(name);
                    message = n > 0 ? "§aĐã thu hồi rank " + rankId + " của " + name + "."
                            : "§cNgười chơi không sở hữu rank đó.";
                }
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "DELETE FROM player_active_rank WHERE player_name = ? AND rank_id = ?")) {
                    ps.setString(1, name);
                    ps.setString(2, rankId);
                    ps.executeUpdate();
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi thu hoi rank: {}", e.toString());
                message = "§cLỗi cơ sở dữ liệu.";
            }
            replyOnServerThread(reply, message);
        });
    }

    // ---------------- rank TOP (cap/thu tu dong) ----------------

    /** Cap rank top va dat lam rank dang dung luon. */
    public String grantTopRank(String playerName, String rankId, String display, String prefix, Perks perks) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> {
                customRanks.insertSpecialDirect(name, rankId, display, prefix, "TOP", perks);
                // chi tu dat lam rank dang dung khi nguoi choi chua chon rank nao khac
                String current = null;
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT rank_id FROM player_active_rank WHERE player_name = ?")) {
                    ps.setString(1, name);
                    try (ResultSet rs = ps.executeQuery()) {
                        current = rs.next() ? rs.getString(1) : null;
                    }
                }
                boolean shouldActivate = current == null || current.startsWith("top:");
                if (shouldActivate) {
                    try (PreparedStatement ps = db.connection().prepareStatement(
                            "INSERT INTO player_active_rank(player_name, rank_id, updated_at) VALUES (?, ?, ?) "
                                    + "ON CONFLICT(player_name) DO UPDATE SET rank_id = excluded.rank_id, "
                                    + "updated_at = excluded.updated_at")) {
                        ps.setString(1, name);
                        ps.setString(2, rankId);
                        ps.setLong(3, System.currentTimeMillis() / 1000L);
                        ps.executeUpdate();
                    }
                }
                invalidate(name);
                return "§aĐã cấp rank TOP " + prefix + " §acho " + name + "§a.";
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi cap rank top: {}", e.toString());
            return "§cLỗi cơ sở dữ liệu.";
        }
    }

    /** Thu rank top; neu dang dung thi tra ve rank mua tot nhat con lai (hoac bo trong). */
    public String revokeTopRank(String playerName, String rankId) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> {
                String active = null;
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT rank_id FROM player_active_rank WHERE player_name = ?")) {
                    ps.setString(1, name);
                    try (ResultSet rs = ps.executeQuery()) {
                        active = rs.next() ? rs.getString(1) : null;
                    }
                }
                customRanks.deleteSpecialDirect(name, rankId);

                if (rankId.equals(active)) {
                    String best = null;
                    try (PreparedStatement ps = db.connection().prepareStatement(
                            "SELECT r.rank_id FROM player_ranks r WHERE r.player_name = ? "
                                    + "AND r.rank_id NOT LIKE 'top:%' ORDER BY r.rank_id DESC LIMIT 1")) {
                        ps.setString(1, name);
                        try (ResultSet rs = ps.executeQuery()) {
                            best = rs.next() ? rs.getString(1) : null;
                        }
                    }
                    if (best == null) {
                        try (PreparedStatement ps = db.connection().prepareStatement(
                                "DELETE FROM player_active_rank WHERE player_name = ?")) {
                            ps.setString(1, name);
                            ps.executeUpdate();
                        }
                    } else {
                        try (PreparedStatement ps = db.connection().prepareStatement(
                                "UPDATE player_active_rank SET rank_id = ?, updated_at = ? WHERE player_name = ?")) {
                            ps.setString(1, best);
                            ps.setLong(2, System.currentTimeMillis() / 1000L);
                            ps.setString(3, name);
                            ps.executeUpdate();
                        }
                    }
                }
                invalidate(name);
                return "§7Đã thu rank TOP của " + name + ".";
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi thu rank top: {}", e.toString());
            return "§cLỗi cơ sở dữ liệu.";
        }
    }

    // ---- ban dong bo cho lenh admin (console/RCON can thay ket qua ngay) ----

    public String adminGiveSync(String playerName, String rankId) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> {
                if (isBot(name)) {
                    return "§cBot không nhận rank (rank của bot là [BOT]).";
                }
                RankDef rank = store.byId(rankId);
                if (rank == null) {
                    return "§cKhông có rank id: " + rankId;
                }
                long now = System.currentTimeMillis() / 1000L;
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "INSERT OR IGNORE INTO player_ranks(player_name, rank_id, source, name_override, price_paid, acquired_at) "
                                + "VALUES (?, ?, 'ADMIN', NULL, 0, ?)")) {
                    ps.setString(1, name);
                    ps.setString(2, rank.id());
                    ps.setLong(3, now);
                    ps.executeUpdate();
                }
                invalidate(name);
                return "§aĐã cấp rank " + rank.displayName() + " cho " + name + ".";
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi cap rank: {}", e.toString());
            return "§cLỗi cơ sở dữ liệu.";
        }
    }

    public String adminRemoveSync(String playerName, String rankId) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> {
                int n;
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "DELETE FROM player_ranks WHERE player_name = ? AND rank_id = ?")) {
                    ps.setString(1, name);
                    ps.setString(2, rankId);
                    n = ps.executeUpdate();
                }
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "DELETE FROM player_active_rank WHERE player_name = ? AND rank_id = ?")) {
                    ps.setString(1, name);
                    ps.setString(2, rankId);
                    ps.executeUpdate();
                }
                invalidate(name);
                return n > 0 ? "§aĐã thu hồi rank " + rankId + " của " + name + "."
                        : "§cNgười chơi không sở hữu rank đó.";
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi thu hoi rank: {}", e.toString());
            return "§cLỗi cơ sở dữ liệu.";
        }
    }

    public String addTicketsSync(String playerName, int amount) {
        String name = NameKey.of(playerName);
        try {
            db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "INSERT INTO tickets(player_name, amount) VALUES (?, ?) "
                                + "ON CONFLICT(player_name) DO UPDATE SET amount = amount + excluded.amount")) {
                    ps.setString(1, name);
                    ps.setInt(2, amount);
                    return ps.executeUpdate();
                }
            });
            return "§aĐã thêm " + amount + " vé cho " + name + ".";
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi them ve: {}", e.toString());
            return "§cLỗi cơ sở dữ liệu.";
        }
    }

    public int ticketsSync(String playerName) {
        return tickets(playerName);
    }

    private static void replyOnServerThread(Consumer<String> reply, String message) {
        var server = RankQuestAPI.server();
        if (server != null) {
            server.execute(() -> reply.accept(message));
        } else {
            reply.accept(message);
        }
    }
}
