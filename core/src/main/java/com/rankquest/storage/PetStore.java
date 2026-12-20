package com.rankquest.storage;

import com.rankquest.api.pet.Pet;
import com.rankquest.api.pet.PetRarity;
import com.rankquest.db.DatabaseManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Kho du lieu pet (bang core_pets). Chi doc/ghi theo yeu cau, khong load toan bo. */
public final class PetStore {

    private static final String COLS = "pet_id, owner_uuid, owner_name, pet_type, level, experience, "
            + "rarity, active, attributes, abilities, metadata, created_at, updated_at";

    private final DatabaseManager db;

    public PetStore(DatabaseManager db) {
        this.db = db;
    }

    public void insert(Connection conn, Pet pet) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO core_pets(" + COLS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            bind(ps, pet);
            ps.executeUpdate();
        }
    }

    public void update(Connection conn, Pet pet) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE core_pets SET level=?, experience=?, rarity=?, active=?, attributes=?, "
                        + "abilities=?, metadata=?, updated_at=? WHERE pet_id=? AND owner_uuid=?")) {
            ps.setInt(1, pet.level());
            ps.setString(2, Long.toString(pet.experience()));
            ps.setString(3, pet.rarity().name());
            ps.setInt(4, pet.active() ? 1 : 0);
            ps.setString(5, join(toStringMap(pet.attributes())));
            ps.setString(6, join(pet.abilities()));
            ps.setString(7, join(toStringMap(pet.metadata())));
            ps.setLong(8, pet.updatedAt());
            ps.setString(9, pet.petId());
            ps.setString(10, pet.ownerUuid());
            ps.executeUpdate();
        }
    }

    public Optional<Pet> find(Connection conn, String petId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT " + COLS + " FROM core_pets WHERE pet_id = ?")) {
            ps.setString(1, petId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(read(rs)) : Optional.empty();
            }
        }
    }

    public Optional<Pet> find(Connection conn, String ownerUuid, String petId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT " + COLS + " FROM core_pets WHERE pet_id = ? AND owner_uuid = ?")) {
            ps.setString(1, petId);
            ps.setString(2, ownerUuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(read(rs)) : Optional.empty();
            }
        }
    }

    /** v1.13.7 (clampall): đọc TOÀN BỘ pet (quản trị hiếm khi dùng — không load theo tick). */
    public List<Pet> selectAll(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT " + COLS + " FROM core_pets ORDER BY created_at ASC")) {
            try (ResultSet rs = ps.executeQuery()) {
                List<Pet> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(read(rs));
                }
                return out;
            }
        }
    }

    public List<Pet> byOwner(Connection conn, String ownerUuid) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT " + COLS + " FROM core_pets WHERE owner_uuid = ? ORDER BY created_at ASC")) {
            ps.setString(1, ownerUuid);
            try (ResultSet rs = ps.executeQuery()) {
                List<Pet> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(read(rs));
                }
                return out;
            }
        }
    }

    public Optional<Pet> activePet(Connection conn, String ownerUuid) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT " + COLS + " FROM core_pets WHERE owner_uuid = ? AND active = 1 LIMIT 1")) {
            ps.setString(1, ownerUuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(read(rs)) : Optional.empty();
            }
        }
    }

    public boolean delete(Connection conn, String ownerUuid, String petId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM core_pets WHERE pet_id = ? AND owner_uuid = ?")) {
            ps.setString(1, petId);
            ps.setString(2, ownerUuid);
            return ps.executeUpdate() == 1;
        }
    }

    public void deactivateAll(Connection conn, String ownerUuid) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE core_pets SET active = 0, updated_at = ? WHERE owner_uuid = ? AND active = 1")) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setString(2, ownerUuid);
            ps.executeUpdate();
        }
    }

    public int countByOwner(Connection conn, String ownerUuid) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM core_pets WHERE owner_uuid = ?")) {
            ps.setString(1, ownerUuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static void bind(PreparedStatement ps, Pet pet) throws SQLException {
        ps.setString(1, pet.petId());
        ps.setString(2, pet.ownerUuid());
        ps.setString(3, pet.ownerName());
        ps.setString(4, pet.typeId());
        ps.setInt(5, pet.level());
        ps.setString(6, Long.toString(pet.experience()));
        ps.setString(7, pet.rarity().name());
        ps.setInt(8, pet.active() ? 1 : 0);
        ps.setString(9, join(toStringMap(pet.attributes())));
        ps.setString(10, join(pet.abilities()));
        ps.setString(11, join(toStringMap(pet.metadata())));
        ps.setLong(12, pet.createdAt());
        ps.setLong(13, pet.updatedAt());
    }

    private static Pet read(ResultSet rs) throws SQLException {
        return new Pet(
                rs.getString(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getInt(5),
                parseLong(rs.getString(6)),
                PetRarity.parse(rs.getString(7)),
                rs.getInt(8) != 0,
                toMap(split(rs.getString(9))),
                split(rs.getString(10)),
                toMap(split(rs.getString(11))),
                rs.getLong(12),
                rs.getLong(13));
    }

    private static long parseLong(String raw) {
        try {
            return raw == null ? 0L : Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static Map<String, String> toStringMap(Map<String, String> map) {
        return map == null ? Map.of() : new LinkedHashMap<>(map);
    }

    private static String join(Map<String, String> map) {
        if (map == null || map.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        map.forEach((k, v) -> {
            if (k == null || k.isBlank()) {
                return;
            }
            if (sb.length() > 0) {
                sb.append('\u0001');
            }
            sb.append(k).append('=').append(v == null ? "" : v);
        });
        return sb.toString();
    }

    private static String join(List<String> values) {
        return values == null || values.isEmpty() ? "" : String.join("\u0001", values);
    }

    private static List<String> split(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return List.of(raw.split("\u0001"));
    }

    private static Map<String, String> toMap(List<String> values) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String entry : values) {
            int idx = entry.indexOf('=');
            if (idx > 0) {
                out.put(entry.substring(0, idx), entry.substring(idx + 1));
            }
        }
        return out;
    }
}
