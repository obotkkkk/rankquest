package com.rankquest.gachapet;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * <b>Pet tuỳ chỉnh bằng file JSON (cho admin) - SPEC mới:</b>
 *
 * <pre>
 * config/rankquest/
 * ├── pets.json                ← file ĐĂNG KÝ bên ngoài (bắt buộc để bật/tắt)
 * └── pets/                    ← folder chứa danh sách các file pet
 *     ├── _example_tuy_chinh.json   (mỗi file = 1 pet, có id riêng, độc lập)
 *     └── pet_cua_admin.json
 * </pre>
 *
 * <p>Định nghĩa 1 file pet:</p>
 * <pre>
 * {
 *   "id": "hoang_tu_rong",              // duy nhất, [a-z0-9_] - coreTypeId = gp_hoang_tu_rong
 *   "display": "Hoàng Tử Rồng",
 *   "mob": "minecraft:ender_dragon",
 *   "rarity": "RARE",                   // COMMON | UNCOMMON | RARE
 *   "enabled": true,                    // false = bỏ qua (không nạp)
 *   "icon": "minecraft:dragon_egg",     // tuỳ chọn: item đại diện GUI/animation
 *   "attributes": { "tax_income_reduce_percent": "0.12", "attack_power_percent": "25" },
 *   "equipment": { "head": "minecraft:netherite_helmet", "mainhand": "minecraft:netherite_sword" }
 * }
 * </pre>
 *
 * <p>An toàn dữ liệu: file hỏng / id trùng / thiếu id → <b>bỏ qua file đó + cảnh báo</b>,
 * không crash, không ảnh hưởng 60 pet mặc định; pet nạp được sẽ có mặt trong gacha pool,
 * GUI /pet, buff, trang bị như pet thường.</p>
 */
public final class GpPetFileLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_]{2,32}");
    private static final String INDEX_RESOURCE = "/rankquest/pets-index.json";
    private static final String EXAMPLE_RESOURCE = "/rankquest/pets-example.json";

    private GpPetFileLoader() {
    }

    /** Nội dung file đăng ký mẫu (ghi khi chưa tồn tại - không ghi đè file admin). */
    public static final class Index {
        public int version = 1;
        public String note = "File DANG KY pet tuy chinh. Moi file pet nam trong folder pets/ "
                + "- moi file co 1 id rieng va doc lap. Them ten file vao danh sach 'files' "
                + "(hoac de loadAll=true de tu nap tat ca file trong folder). "
                + "Sua/xoa pet trong file -> chay /rq gachapet reload (xoa pet can restart).";
        public boolean loadAll = true;
        public List<String> files = new ArrayList<>();
    }

    /** Cấu trúc 1 file pet (thuần dữ liệu, test được).
     *
     *  <p>v3 thêm: {@code group} (animal | monster | boss - phân loại cấu hình được),
     *  {@code allowGacha} (pet có xuất hiện trong gacha không, mặc định true),
     *  {@code entityType} (bí danh của "mob" theo spec mẫu).
     *  Chỉ số/buff random KHÔNG khai báo trong file - được random MỘT LẦN theo nhóm
     *  khi người chơi nhận pet (GpPetRoller); attributes cố định trong file (vd giảm
     *  thuế) luôn được giữ nguyên và merge với kết quả random.</p> */
    public static final class PetFileDef {
        public String id;
        public String display;
        public String mob;
        /** bí danh theo spec: "entityType" thay thế cho "mob" nếu thiếu. */
        public String entityType;
        public String rarity;
        public Boolean enabled;
        public String icon;
        /** v3: animal | monster | boss (không khai báo = suy theo rarity). */
        public String group;
        /** v3: cho phép pet này xuất hiện trong gacha (mặc định true). */
        public Boolean allowGacha;
        /** v3: giữ cho tương thích spec - true (mặc định) = random theo nhóm khi cấp. */
        public Boolean randomStats;
        public Boolean randomBuffs;
        public Map<String, String> attributes = new LinkedHashMap<>();
        public Map<String, String> equipment = new LinkedHashMap<>();
    }

    public record LoadResult(int loaded, int skippedFiles, List<String> errors) {
    }

    /**
     * Bố cục mặc định: tạo folder pets/ + pets.json + file mẫu nếu chưa có (không ghi đè),
     * rồi nạp toàn bộ pet tuỳ chỉnh vào registry.
     */
    public static LoadResult loadDefaultLayout(Path rankquestConfigDir) {
        Path folder = rankquestConfigDir.resolve("pets");
        Path indexFile = rankquestConfigDir.resolve("pets.json");
        try {
            Files.createDirectories(folder);
            if (Files.notExists(indexFile)) {
                try (InputStream in = GpPetFileLoader.class.getResourceAsStream(INDEX_RESOURCE)) {
                    if (in != null) {
                        Files.write(indexFile, in.readAllBytes());
                        LOGGER.info("[GachaPet] tao file dang ky pets.json mac dinh: {}", indexFile);
                    }
                }
            }
            Path example = folder.resolve("_example_tuy_chinh.json");
            if (Files.notExists(example)) {
                try (InputStream in = GpPetFileLoader.class.getResourceAsStream(EXAMPLE_RESOURCE)) {
                    if (in != null) {
                        Files.write(example, in.readAllBytes());
                        LOGGER.info("[GachaPet] tao file pet mau: {}", example);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[GachaPet] khong tao duoc bo cau truc pets/: {}", e.toString());
        }
        return loadAll(indexFile, folder);
    }

    /**
     * Nạp pet tuỳ chỉnh theo file đăng ký + folder. Trước khi nạp, xoá các pet tuỳ chỉnh
     * cũ trong registry (reload sạch); 60 pet mặc định không bao giờ bị ảnh hưởng.
     */
    public static LoadResult loadAll(Path indexFile, Path folder) {
        GpPetRegistry.clearCustom();
        List<String> errors = new ArrayList<>();
        int loaded = 0;
        int skipped = 0;

        boolean loadAll = true;
        List<String> listed = List.of();
        if (Files.exists(indexFile)) {
            try {
                Index index = GSON.fromJson(Files.readString(indexFile, StandardCharsets.UTF_8), Index.class);
                if (index != null) {
                    loadAll = index.loadAll;
                    listed = index.files == null ? List.of() : index.files;
                }
            } catch (Exception e) {
                errors.add("pets.json hong - nap mac dinh (loadAll=true): " + e.getMessage());
            }
        } else {
            errors.add("khong tim thay file dang ky pets.json - nap theo folder pets/");
        }

        // Danh sách file: nếu loadAll=true → tất cả file .json trong folder (trừ _builtin?),
        // cộng thêm các file được liệt kê tường minh (kể cả nằm ngoài pattern)
        List<Path> files = new ArrayList<>();
        if (loadAll && Files.isDirectory(folder)) {
            try (Stream<Path> stream = Files.list(folder)) {
                stream.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".json"))
                        .sorted().forEach(files::add);
            } catch (Exception e) {
                errors.add("khong doc duoc folder pets/: " + e.getMessage());
            }
        }
        for (String name : listed) {
            if (name == null || name.isBlank()) {
                continue;
            }
            Path p = folder.resolve(name.trim());
            if (!files.contains(p) && Files.isRegularFile(p)) {
                files.add(p);
            }
        }

        for (Path file : files) {
            String fileName = file.getFileName().toString();
            try {
                PetFileDef def = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), PetFileDef.class);
                if (def == null) {
                    skipped++;
                    errors.add(fileName + ": file rong");
                    continue;
                }
                if (def.enabled != null && !def.enabled) {
                    skipped++;
                    continue; // admin chủ động tắt - không cảnh báo
                }
                String problem = validate(def);
                if (problem != null) {
                    skipped++;
                    errors.add(fileName + ": " + problem);
                    continue;
                }
                GpPetRegistry.PetDef petDef = toPetDef(def);
                if (GpPetRegistry.registerCustom(petDef)) {
                    // v3: nhóm + allowGacha khai báo trong file JSON
                    GpPetRegistry.setFlags(petDef.typeId(), def.group, def.allowGacha);
                    loaded++;
                } else {
                    skipped++;
                    errors.add(fileName + ": id '" + def.id + "' da ton tai (pet mac dinh hoac file khac)");
                }
            } catch (Exception e) {
                skipped++;
                errors.add(fileName + ": loi doc file - " + e.getMessage());
            }
        }

        if (loaded > 0 || !errors.isEmpty()) {
            LOGGER.info("[GachaPet] nap pet tuy chinh: {} nhan, {} bo qua, {} canh bao.", loaded, skipped, errors.size());
        }
        for (String error : errors) {
            LOGGER.warn("[GachaPet] pet tuy chinh: {}", error);
        }
        return new LoadResult(loaded, skipped, List.copyOf(errors));
    }

    /** Kiểm tra dữ liệu file - tra ve null neu hop le, ngược lai tra ve ly do tu choi. */
    static String validate(PetFileDef def) {
        if (def.id == null || def.id.isBlank()) {
            return "thieu 'id'";
        }
        String id = def.id.trim().toLowerCase(java.util.Locale.ROOT);
        if (!ID_PATTERN.matcher(id).matches()) {
            return "id '" + def.id + "' khong hop le (chi a-z 0-9 _, do dai 2-32)";
        }
        if ((def.mob == null || def.mob.isBlank())
                && (def.entityType == null || def.entityType.isBlank())) {
            return "thieu 'mob'/'entityType' (vd minecraft:fox)";
        }
        if (def.display != null && def.display.length() > 40) {
            return "'display' qua dai (toi da 40 ky tu)";
        }
        if (def.rarity != null && GpPetRarity.parse(def.rarity) == GpPetRarity.COMMON
                && !def.rarity.trim().equalsIgnoreCase("COMMON")
                && !def.rarity.trim().equalsIgnoreCase("common")) {
            return "rarity '" + def.rarity + "' khong hop le (COMMON | UNCOMMON | RARE)";
        }
        return null;
    }

    private static GpPetRegistry.PetDef toPetDef(PetFileDef def) {
        String id = def.id.trim().toLowerCase(java.util.Locale.ROOT);
        String rawMob = (def.mob == null || def.mob.isBlank()) ? def.entityType : def.mob;
        String mob = (rawMob == null ? "" : rawMob).trim().toLowerCase(java.util.Locale.ROOT);
        if (!mob.contains(":")) {
            mob = "minecraft:" + mob;
        }
        GpPetRarity rarity = GpPetRarity.parse(def.rarity);
        String display = (def.display == null || def.display.isBlank()) ? id : def.display.trim();
        Map<String, String> attributes = def.attributes == null
                ? Map.of() : new LinkedHashMap<>(def.attributes);
        Map<String, String> equipment = def.equipment == null
                ? null : new LinkedHashMap<>(def.equipment);
        String icon = def.icon == null || def.icon.isBlank() ? null : def.icon.trim();
        return new GpPetRegistry.PetDef(id, display, mob, rarity, attributes, icon, equipment);
    }
}
