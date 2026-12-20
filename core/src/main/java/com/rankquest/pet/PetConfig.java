package com.rankquest.pet;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** config/rankquest/pets.json - tham so nen cho PetService cua Core. */
public final class PetConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/pets.json";

    public int version = 1;
    /** Cap toi da tuyet doi (khong loai pet nao vuot qua). */
    public int max_level = 100;
    /** XP can de len cap 2. */
    public long xp_base = 100L;
    /** He so tang XP moi cap. */
    public double xp_growth = 1.15;
    /** So pet toi da moi nguoi choi (0 = khong gioi han).
     *  v1.13.0: mac dinh 0 = KHONG GIOI HAN - phu hop Pet v3 (bo tran 20/rarity).
     *  Server cu co san pets.json voi gia tri 10 thi can sua file thanh 0 (hoặc so lon). */
    public int max_pets_per_player = 0;

    public int maxLevel() {
        return Math.max(1, max_level);
    }

    public long xpForNextLevel(int level) {
        double growth = Math.max(1.0, xp_growth);
        long base = Math.max(1L, xp_base);
        return Math.max(1L, Math.round(base * Math.pow(growth, Math.max(0, level - 1))));
    }

    /** Cap tuong ung voi tong XP. */
    public int levelForExperience(long experience, int typeMaxLevel) {
        int cap = Math.min(maxLevel(), Math.max(1, typeMaxLevel));
        int level = 1;
        long remaining = Math.max(0L, experience);
        while (level < cap) {
            long need = xpForNextLevel(level);
            if (remaining < need) {
                break;
            }
            remaining -= need;
            level++;
        }
        return level;
    }

    public void normalize() {
        max_level = Math.max(1, Math.min(1000, max_level));
        xp_base = Math.max(1L, xp_base);
        xp_growth = Math.max(1.0, Math.min(4.0, xp_growth));
        // v1.13.0: cho phep tran lon (hang tram pet) - 0 van = khong gioi han
        max_pets_per_player = Math.max(0, Math.min(1000, max_pets_per_player));
    }

    public static PetConfig load() {
        Path dir;
        try {
            dir = FabricLoader.getInstance().getConfigDir().resolve("rankquest");
        } catch (Throwable t) {
            PetConfig fallback = new PetConfig();
            fallback.normalize();
            return fallback;
        }
        Path file = dir.resolve("pets.json");
        try {
            Files.createDirectories(dir);
            if (Files.notExists(file)) {
                try (InputStream in = PetConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[RankQuest] tao pets.json mac dinh: {}", file);
                    }
                }
            }
            if (Files.exists(file)) {
                PetConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        PetConfig.class);
                if (parsed != null) {
                    // v1.13.2: TỰ NÂNG CẤP server cũ - max_pets_per_player == 10 là MẶC ĐỊNH
                    // CŨ (không phải admin chủ động đặt) -> nâng lên 0 = không giới hạn,
                    // phù hợp Pet v3 bỏ trần 20/rarity. Backup file cũ trước khi ghi; giá trị
                    // admin TỰ ĐẶT (khác 10) được giữ nguyên tuyệt đối.
                    if (parsed.max_pets_per_player == 10) {
                        try {
                            Path backup = dir.resolve("pets-old-" + System.currentTimeMillis() + ".json");
                            Files.copy(file, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                            parsed.max_pets_per_player = 0;
                            parsed.version = Math.max(2, parsed.version);
                            Files.writeString(file, GSON.toJson(parsed), StandardCharsets.UTF_8);
                            LOGGER.info("[RankQuest] NANG CAP pets.json: max_pets_per_player 10 (mac dinh "
                                    + "cu) -> 0 (khong gioi han). Backup: {}", backup.getFileName());
                        } catch (Exception e) {
                            LOGGER.warn("[RankQuest] khong ghi duoc pets.json sau upgrade (van ap dung "
                                    + "trong phien nay): {}", e.toString());
                            parsed.max_pets_per_player = 0;
                        }
                    }
                    parsed.normalize();
                    return parsed;
                }
            }
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi doc pets.json: {}, dung mac dinh", e.toString());
        }
        PetConfig fallback = new PetConfig();
        fallback.normalize();
        return fallback;
    }
}
