package com.rankquest.api.player;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Truy van thong tin nguoi choi tap trung (ten chuan hoa, UUID, online). */
public interface PlayerService {

    /** Ho so theo ten (offline-mode: UUID lay tu lan dang nhap gan nhat). */
    Optional<PlayerProfile> profile(String playerName);

    /** UUID cua nguoi choi: uu tien UUID online, roi UUID da luu, cuoi cung UUID offline. */
    UUID uuidOf(String playerName);

    List<String> onlineNames();

    boolean isOnline(String playerName);

    /** So nguoi choi da tung vao server (khong tinh bot). */
    int knownPlayers();

    /** Ho so nguoi choi. */
    record PlayerProfile(String name, UUID uuid, boolean online, boolean bot,
                         long firstSeen, long lastSeen) {
    }
}
