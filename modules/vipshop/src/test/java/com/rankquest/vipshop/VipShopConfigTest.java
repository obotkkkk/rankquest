package com.rankquest.vipshop;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Test config Shop VIP: parse JSON, chuẩn hoá, chống file hỏng. */
class VipShopConfigTest {

    // LƯU Ý (trung thực): test dựng ItemStack thật cần bootstrap Minecraft, mà bootstrap
    // 1.21.11 trong plain JUnit không chạy được (net.minecraft.server.jsonrpc.api.Schema
    // <clinit> cần môi trường server) -> phần marker custom_data của Thẻ Đổi Tên Pet
    // được kiểm bằng: (1) hằng số khớp module gachapet (TAG_TYPE/TYPE/TAG_CARD_NAME),
    // (2) chạy thật trên server test. Xem test-reports/.

    @Test void parseDefaultSchema() throws Exception {
        String json = """
                {
                  "enabled": true,
                  "currency": "POINT",
                  "items": [
                    {
                      "id": "pet_name_change_card",
                      "enabled": true,
                      "specialItem": "pet_name_card",
                      "item": "minecraft:name_tag",
                      "displayName": "&6&lThẻ Đổi Tên Pet",
                      "lore": ["&7Dùng để đổi tên Pet của bạn."],
                      "price": 1000,
                      "maxPurchase": 0
                    },
                    {
                      "id": "broken_item",
                      "enabled": false,
                      "price": -50
                    }
                  ]
                }
                """;
        Path tmp = Files.createTempFile("vipshop", ".json");
        Files.writeString(tmp, json);
        // Dùng Gson trực tiếp (không đụng FabricLoader trong unit test)
        var gson = new com.google.gson.GsonBuilder().create();
        VipShopConfig cfg = gson.fromJson(Files.readString(tmp), VipShopConfig.class);
        cfg.normalize();
        assertEquals(true, cfg.enabled);
        assertEquals("POINT", cfg.currency);
        // item bị disabled -> bị loại khỏi danh sách bán
        assertEquals(1, cfg.items.size());
        var card = cfg.items.get(0);
        assertEquals("pet_name_change_card", card.id);
        assertEquals(1000, card.price);
        assertEquals("pet_name_card", card.specialItem);
        assertEquals(0, card.maxPurchase);
        Files.deleteIfExists(tmp);
    }

    @Test void normalizeRejectsGarbage() {
        VipShopConfig cfg = new VipShopConfig();
        VipShopConfig.VipItem bad = new VipShopConfig.VipItem();
        bad.id = null; // thiếu id -> bị bỏ
        bad.price = -100;
        VipShopConfig.VipItem good = new VipShopConfig.VipItem();
        good.id = "test_item";
        good.price = 0; // sẽ được ép tối thiểu 1
        cfg.items.add(bad);
        cfg.items.add(good);
        cfg.currency = "GOLD"; // chỉ hỗ trợ POINT
        cfg.normalize();
        assertEquals(1, cfg.items.size());
        assertEquals("POINT", cfg.currency);
        assertEquals(1, cfg.items.get(0).price);
    }

    @Test void colorCodesConverted() {
        assertEquals("§6§lThẻ", VipShopItems.color("&6&lThẻ"));
        assertEquals("§x§f§f§a§a§0§0X", VipShopItems.color("&#FFAA00X"));
        assertEquals("A & B", VipShopItems.color("A & B"));
        assertEquals("", VipShopItems.color(null));
    }

    @Test void nameCardMarkerConstantsMatchGachapetContract() {
        // Định danh custom_data phải trùng khớp những gì module gachapet nhận diện
        // (hai module không phụ thuộc code nhau - chỉ thống nhất chuỗi này).
        assertEquals("gp:item_type", VipShopItems.TAG_TYPE);
        assertEquals("gachapet:pet_name_card", VipShopItems.TYPE_PET_NAME_CARD);
        assertEquals("gp:card_name", VipShopItems.TAG_CARD_NAME);
    }
}
