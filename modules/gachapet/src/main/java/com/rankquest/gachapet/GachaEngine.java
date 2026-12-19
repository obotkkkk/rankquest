package com.rankquest.gachapet;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Logic gacha thuần túy (không Minecraft/DB) - trọng số, quay, xác suất. */
public final class GachaEngine {

    public enum RewardType { KEY_PET, POINT_CARD, ORE, EMPTY }

    /** Kết quả một lượt quay. */
    public record Roll(RewardType type, GpPetRarity rarity, long points, String oreItem, int oreCount) {}

    private static final SecureRandom RANDOM = new SecureRandom();

    // ================= Giá rương =================

    /** Giá Point của rương 1/2/3. */
    public static long chestPrice(GpConfig cfg, String chestNum) {
        long price = switch (chestNum) {
            case "2" -> cfg.chest2Price;
            case "3" -> cfg.chest3Price;
            default -> cfg.chest1Price;
        };
        return Math.max(1, price);
    }

    /** Trọng số mặc định của rương: rương càng đắt càng dễ ra Key. */
    public static int[] weightsFor(GpConfig cfg, String chestNum) {
        return switch (chestNum) {
            case "2" -> new int[]{cfg.chest2KeyPet, cfg.chest2PointCard, cfg.chest2Ore, cfg.chest2Empty};
            case "3" -> new int[]{cfg.chest3KeyPet, cfg.chest3PointCard, cfg.chest3Ore, cfg.chest3Empty};
            default -> new int[]{cfg.chest1KeyPet, cfg.chest1PointCard, cfg.chest1Ore, cfg.chest1Empty};
        };
    }

    /** Quay 1 lượt: trả về loại thưởng theo trọng số. */
    public static RewardType rollType(int[] weights) {
        int total = 0;
        for (int w : weights) {
            total += Math.max(0, w);
        }
        if (total <= 0) {
            return RewardType.EMPTY;
        }
        int roll = RANDOM.nextInt(total);
        int[] order = {0, 1, 2, 3};
        RewardType[] types = {RewardType.KEY_PET, RewardType.POINT_CARD, RewardType.ORE, RewardType.EMPTY};
        for (int i : order) {
            roll -= Math.max(0, weights[i]);
            if (roll < 0) {
                return types[i];
            }
        }
        return RewardType.EMPTY;
    }

    /** Bậc Key trúng theo trọng số của rương (rương đắt -> key bậc cao hơn). */
    public static GpPetRarity rollKeyRarity(GpConfig cfg, String chestNum) {
        int common = cfg.keyCommonWeight;
        int uncommon = cfg.keyUncommonWeight;
        int rare = cfg.keyRareWeight;
        // Rương 2/3 dịch chuyển phần trăm về bậc cao
        if ("2".equals(chestNum)) {
            common = Math.max(1, common / 2);
        } else if ("3".equals(chestNum)) {
            common = Math.max(1, common / 4);
            uncommon = Math.max(1, uncommon * 3 / 2);
        }
        int total = common + uncommon + rare;
        int roll = RANDOM.nextInt(Math.max(1, total));
        if ((roll -= common) < 0) {
            return GpPetRarity.COMMON;
        }
        if ((roll -= uncommon) < 0) {
            return GpPetRarity.UNCOMMON;
        }
        return GpPetRarity.RARE;
    }

    /** Số Point của Thẻ Point trúng được. */
    public static long rollPointCard(GpConfig cfg, String chestNum) {
        long base = switch (chestNum) {
            case "2" -> cfg.chest2PointCardBase;
            case "3" -> cfg.chest3PointCardBase;
            default -> cfg.chest1PointCardBase;
        };
        // 70%..130% của mốc gốc
        double factor = 0.7 + RANDOM.nextDouble() * 0.6;
        return Math.max(1, Math.round(base * factor));
    }

    /** Quặng random từ danh sách + số lượng. */
    public static Roll rollOre(GpConfig cfg) {
        List<String> ores = cfg.oreItems;
        if (ores == null || ores.isEmpty()) {
            return new Roll(RewardType.EMPTY, null, 0, null, 0);
        }
        String ore = ores.get(RANDOM.nextInt(ores.size()));
        int count = cfg.oreMinCount + RANDOM.nextInt(Math.max(1, cfg.oreMaxCount - cfg.oreMinCount + 1));
        return new Roll(RewardType.ORE, null, 0, ore, count);
    }

    /** Chọn 1 pet còn thiếu từ pool của bậc (owned = core typeIds dạng "gp_xxx"). */
    public static GpPetRegistry.PetDef pickMissingPet(List<GpPetRegistry.PetDef> poolOfRarity,
                                                      java.util.Set<String> ownedCoreTypeIds) {
        List<GpPetRegistry.PetDef> missing = poolOfRarity.stream()
                .filter(def -> !ownedCoreTypeIds.contains(def.coreTypeId()))
                .toList();
        if (missing.isEmpty()) {
            return null;
        }
        return missing.get(RANDOM.nextInt(missing.size()));
    }

    /** Thuế TNCN khi nhận Thẻ Point (config %, ví dụ 10 = 10%). */
    public static long pointCardTax(GpConfig cfg, long points) {
        BigDecimal tax = BigDecimal.valueOf(points)
                .multiply(BigDecimal.valueOf(cfg.pointCardTaxPercent))
                .divide(BigDecimal.valueOf(100), 0, java.math.RoundingMode.DOWN);
        return tax.max(BigDecimal.ZERO).longValue();
    }

    /** Id tuỳ chỉnh cho Pet Key (chống giả mạo bằng đổi tên): bậc + token ngẫu nhiên. */
    public static String newKeyToken() {
        return Long.toHexString(RANDOM.nextLong() & Long.MAX_VALUE);
    }

    /** Tên hiển thị của key theo bậc. */
    public static String keyLabel(GpPetRarity rarity) {
        return "Key Pet " + rarity.displayName() + " (" + rarity.name().toLowerCase(Locale.ROOT) + ")";
    }
}
