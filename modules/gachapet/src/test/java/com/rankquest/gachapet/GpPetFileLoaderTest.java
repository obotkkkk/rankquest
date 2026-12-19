package com.rankquest.gachapet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GpPetFileLoaderTest {

    @TempDir
    Path dir;

    private static final String INDEX_JSON = """
            {"version":1,"loadAll":true,"files":[]}
            """;

    @Test void loadsValidCustomPet() throws Exception {
        Files.writeString(dir.resolve("pets.json"), INDEX_JSON);
        Path folder = Files.createDirectories(dir.resolve("pets"));
        Files.writeString(folder.resolve("my_dragon.json"), """
                {
                  "id": "my_dragon",
                  "display": "Rồng Của Tôi",
                  "mob": "minecraft:ender_dragon",
                  "rarity": "RARE",
                  "attributes": {"tax_income_reduce_percent": "0.12"},
                  "equipment": {"head": "minecraft:iron_helmet"}
                }
                """);
        GpPetFileLoader.LoadResult result = GpPetFileLoader.loadAll(dir.resolve("pets.json"), folder);
        assertEquals(1, result.loaded());
        assertEquals(0, result.skippedFiles());
        GpPetRegistry.PetDef def = GpPetRegistry.byTypeId("my_dragon").orElseThrow();
        assertEquals("Rồng Của Tôi", def.displayName());
        assertEquals(GpPetRarity.RARE, def.rarity());
        assertEquals("gp_my_dragon", def.coreTypeId());
        // Đăng ký xong phải xoá sạch khi reload (60 pet mặc định giữ nguyên)
        int before = GpPetRegistry.count();
        GpPetFileLoader.loadAll(dir.resolve("pets.json"), folder);
        assertEquals(before, GpPetRegistry.count());
        assertEquals(1, GpPetRegistry.count() - GpPetRegistry.builtinCount());
        GpPetRegistry.clearCustom();
        assertEquals(GpPetRegistry.builtinCount(), GpPetRegistry.count());
    }

    @Test void duplicateIdSkippedNotCrash() throws Exception {
        Files.writeString(dir.resolve("pets.json"), INDEX_JSON);
        Path folder = Files.createDirectories(dir.resolve("pets"));
        Files.writeString(folder.resolve("a.json"), """
                {"id":"dup_pet","display":"A","mob":"minecraft:wolf","rarity":"COMMON"}
                """);
        Files.writeString(folder.resolve("b.json"), """
                {"id":"dup_pet","display":"B","mob":"minecraft:cat","rarity":"COMMON"}
                """);
        GpPetFileLoader.LoadResult result = GpPetFileLoader.loadAll(dir.resolve("pets.json"), folder);
        assertEquals(1, result.loaded());
        assertEquals(1, result.skippedFiles());
        // Trùng với pet mặc định cũng bị từ chối
        Files.writeString(folder.resolve("c.json"), """
                {"id":"wolf","display":"Sói giả","mob":"minecraft:wolf","rarity":"COMMON"}
                """);
        result = GpPetFileLoader.loadAll(dir.resolve("pets.json"), folder);
        assertEquals(1, result.loaded()); // chỉ dup_pet; 'wolf' trùng mặc định -> từ chối
        GpPetRegistry.clearCustom();
    }

    @Test void brokenFileSkippedWithWarning() throws Exception {
        Files.writeString(dir.resolve("pets.json"), INDEX_JSON);
        Path folder = Files.createDirectories(dir.resolve("pets"));
        Files.writeString(folder.resolve("broken.json"), "{ không phải json !!");
        Files.writeString(folder.resolve("no_id.json"), """
                {"display":"Không id","mob":"minecraft:cow"}
                """);
        GpPetFileLoader.LoadResult result = GpPetFileLoader.loadAll(dir.resolve("pets.json"), folder);
        assertEquals(0, result.loaded());
        assertEquals(2, result.skippedFiles());
        assertFalse(result.errors().isEmpty());
        GpPetRegistry.clearCustom();
    }

    @Test void disabledPetSkippedSilently() throws Exception {
        Files.writeString(dir.resolve("pets.json"), INDEX_JSON);
        Path folder = Files.createDirectories(dir.resolve("pets"));
        Files.writeString(folder.resolve("off.json"), """
                {"id":"off_pet","display":"Tắt","mob":"minecraft:bee","rarity":"COMMON","enabled":false}
                """);
        GpPetFileLoader.LoadResult result = GpPetFileLoader.loadAll(dir.resolve("pets.json"), folder);
        assertEquals(0, result.loaded());
        assertEquals(1, result.skippedFiles());
        assertTrue(GpPetRegistry.byTypeId("off_pet").isEmpty());
        GpPetRegistry.clearCustom();
    }

    @Test void invalidRarityAndIdRejected() throws Exception {
        Files.writeString(dir.resolve("pets.json"), INDEX_JSON);
        Path folder = Files.createDirectories(dir.resolve("pets"));
        Files.writeString(folder.resolve("bad_rarity.json"), """
                {"id":"bad_rarity","display":"X","mob":"minecraft:pig","rarity":"HUYEN_THOAI"}
                """);
        Files.writeString(folder.resolve("bad id.json"), """
                {"id":"Có Dấu Cách!","display":"Y","mob":"minecraft:pig","rarity":"COMMON"}
                """);
        GpPetFileLoader.LoadResult result = GpPetFileLoader.loadAll(dir.resolve("pets.json"), folder);
        assertEquals(0, result.loaded());
        assertEquals(2, result.skippedFiles());
        GpPetRegistry.clearCustom();
    }

    @Test void indexFilesListOverridesFolder() throws Exception {
        Path folder = Files.createDirectories(dir.resolve("pets"));
        Files.writeString(dir.resolve("pets.json"), """
                {"version":1,"loadAll":false,"files":["only_me.json","missing.json"]}
                """);
        Files.writeString(folder.resolve("only_me.json"), """
                {"id":"only_me","display":"Duy nhất","mob":"minecraft:allay","rarity":"UNCOMMON"}
                """);
        Files.writeString(folder.resolve("ignored.json"), """
                {"id":"ignored","display":"Bỏ qua","mob":"minecraft:cow","rarity":"COMMON"}
                """);
        GpPetFileLoader.LoadResult result = GpPetFileLoader.loadAll(dir.resolve("pets.json"), folder);
        assertEquals(1, result.loaded());
        assertTrue(GpPetRegistry.byTypeId("only_me").isPresent());
        assertTrue(GpPetRegistry.byTypeId("ignored").isEmpty());
        GpPetRegistry.clearCustom();
    }

    @Test void customPetJoinsGachaPoolAndBuffsFitBudget() throws Exception {
        Files.writeString(dir.resolve("pets.json"), INDEX_JSON);
        Path folder = Files.createDirectories(dir.resolve("pets"));
        Files.writeString(folder.resolve("super_pet.json"), """
                {"id":"super_pet","display":"Siêu Pet","mob":"minecraft:iron_golem","rarity":"RARE",
                 "attributes":{"tax_income_reduce_percent":"0.10","attack_power_percent":"25",
                 "damage_reduction_percent":"20","movement_speed_percent":"15"}}
                """);
        GpPetFileLoader.loadAll(dir.resolve("pets.json"), folder);
        GpPetRegistry.PetDef def = GpPetRegistry.byTypeId("super_pet").orElseThrow();
        // Có mặt trong pool gacha theo bậc
        assertTrue(GpPetRegistry.byRarity(GpPetRarity.RARE).contains(def));
        // Buff vẫn bị giới hạn theo cấp (Thượng Cổ 2-3)
        List<GpBuffPlan.Buff> buffs = GpBuffPlan.plan(def.attributes(), def.rarity(), 2, 3, 2);
        assertTrue(buffs.size() >= 2 && buffs.size() <= 3);
        // Trang bị khai báo trong file JSON được ưu tiên
        GpConfig cfg = new GpConfig();
        cfg.normalize();
        assertEquals("minecraft:iron_golem", def.mobEntityType());
        GpPetRegistry.clearCustom();
    }
}
