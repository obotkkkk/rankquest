package com.rankquest.player;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.player.PlayerService;
import com.rankquest.db.DatabaseManager;
import com.rankquest.util.NameKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Truy van nguoi choi: ten chuan hoa, UUID (online -> DB -> offline), online list. */
public final class PlayerManager implements PlayerService {

    private final DatabaseManager db;

    public PlayerManager(DatabaseManager db) {
        this.db = db;
    }

    @Override
    public Optional<PlayerProfile> profile(String playerName) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        ServerPlayer online = onlinePlayer(playerName);
        if (online != null) {
            return Optional.of(new PlayerProfile(online.getScoreboardName(), online.getUUID(), true,
                    isBot(online.getScoreboardName()), 0L, System.currentTimeMillis()));
        }
        try {
            return db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT player_name, last_uuid, first_seen, last_seen FROM players "
                                + "WHERE player_name = ?")) {
                    ps.setString(1, key);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            return Optional.<PlayerProfile>empty();
                        }
                        String name = rs.getString(1);
                        String uuidText = rs.getString(2);
                        UUID uuid = parseUuid(uuidText);
                        if (uuid == null) {
                            uuid = offlineUuid(name);
                        }
                        return Optional.of(new PlayerProfile(name, uuid, false, isBot(name),
                                rs.getLong(3), rs.getLong(4)));
                    }
                }
            });
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    @Override
    public UUID uuidOf(String playerName) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            throw new IllegalArgumentException("ten nguoi choi khong hop le");
        }
        ServerPlayer online = onlinePlayer(playerName);
        if (online != null) {
            return online.getUUID();
        }
        try {
            UUID stored = db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT last_uuid FROM players WHERE player_name = ?")) {
                    ps.setString(1, key);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? parseUuid(rs.getString(1)) : null;
                    }
                }
            });
            if (stored != null) {
                return stored;
            }
        } catch (Exception ignored) {
            // DB chua san sang -> UUID offline
        }
        return offlineUuid(key);
    }

    @Override
    public List<String> onlineNames() {
        MinecraftServer server = RankQuestAPI.server();
        List<String> names = new ArrayList<>();
        if (server == null) {
            return names;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            names.add(player.getScoreboardName());
        }
        return names;
    }

    @Override
    public boolean isOnline(String playerName) {
        return onlinePlayer(playerName) != null;
    }

    @Override
    public int knownPlayers() {
        try {
            return db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT COUNT(*) FROM players");
                     ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            });
        } catch (Exception e) {
            return 0;
        }
    }

    private static ServerPlayer onlinePlayer(String name) {
        String key = NameKey.of(name);
        if (key.isEmpty()) {
            return null;
        }
        MinecraftServer server = RankQuestAPI.server();
        if (server == null) {
            return null;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (NameKey.same(player.getScoreboardName(), key)) {
                return player;
            }
        }
        return null;
    }

    private static boolean isBot(String name) {
        try {
            return RankQuestAPI.permissions().isBot(name);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** UUID offline on dinh (giong cach vanilla tinh cho server offline-mode). */
    public static UUID offlineUuid(String playerName) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + NameKey.of(playerName))
                .getBytes(StandardCharsets.UTF_8));
    }
}
