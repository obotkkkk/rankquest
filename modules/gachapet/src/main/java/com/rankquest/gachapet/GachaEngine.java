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

    /** Trọng số PHẦN CÒN LẠI (sau khi trừ tỷ lệ Key) của rương: [Key*, ThẻPoint, Quặng, Rỗng].
     *  Phần tử 0 chỉ còn mang tính tương thích hiển thị - xác suất Key thật dùng keyXxxPercent. */
    public static int[] weightsFor(GpConfig cfg, String chestNum) {
        return switch (chestNum) {
            case "2" -> new int[]{cfg.chest2KeyPet, cfg.chest2PointCard, cfg.chest2Ore, cfg.chest2Empty};
            case "3" -> new int[]{cfg.chest3KeyPet, cfg.chest3PointCard, cfg.chest3Ore, cfg.chest3Empty};
            default -> new int[]{cfg.chest1KeyPet, cfg.chest1PointCard, cfg.chest1Ore, cfg.chest1Empty};
        };
    }

    /** Tổng tỷ lệ nhận Key theo từng lần mở rương (% - thống nhất cho cả 3 rương). */
    public static double keyChancePercent(GpConfig cfg) {
        return Math.max(0, cfg.keyCommonPercent) + Math.max(0, cfg.keyUncommonPercent)
                + Math.max(0, cfg.keyRarePercent);
    }

    /**
     * Quay 1 lượt mở rương theo mô hình v2:
     * <ol>
     *   <li>Trước tiên quay tỷ lệ Key (mặc định 12%: 5% Thường + 4% Trung Bình + 3% Thượng Cổ),
     *       thống nhất cho cả ba loại rương.</li>
     *   <li>88% còn lại chia cho Thẻ Point / Quặng / Rỗng GIỮ NGUYÊN tương quan trọng số
     *       hiện có của rương (chuẩn hoá về tổng 88% - không tăng giá trị kinh tế trung bình).</li>
     * </ol>
     */
    public static RewardType rollOutcomeType(GpConfig cfg, String chestNum) {
        double keyChance = keyChancePercent(cfg);
        if (keyChance > 0 && RANDOM.nextDouble() * 100.0 < keyChance) {
            return RewardType.KEY_PET;
        }
        int[] w = weightsFor(cfg, chestNum);
        return rollNonKey(w[1], w[2], w[3]);
    }

    /** Chia phần không-Key theo trọng số tương đối (tự chuẩn hoá về 100% của 88%). */
    private static RewardType rollNonKey(int pointCard, int ore, int empty) {
        int total = Math.max(0, pointCard) + Math.max(0, ore) + Math.max(0, empty);
        if (total <= 0) {
            return RewardType.EMPTY;
        }
        int roll = RANDOM.nextInt(total);
        if ((roll -= Math.max(0, pointCard)) < 0) {
            return RewardType.POINT_CARD;
        }
        if ((roll -= Math.max(0, ore)) < 0) {
            return RewardType.ORE;
        }
        return RewardType.EMPTY;
    }

    /** Bậc Key trúng: theo keyXxxPercent (5/4/3) - nhưnh nhất cho cả ba loại rương. */
    public static GpPetRarity rollKeyRarity(GpConfig cfg) {
        double common = Math.max(0, cfg.keyCommonPercent);
        double uncommon = Math.max(0, cfg.keyUncommonPercent);
        double rare = Math.max(0, cfg.keyRarePercent);
        double total = common + uncommon + rare;
        if (total <= 0) {
            return GpPetRarity.COMMON;
        }
        double roll = RANDOM.nextDouble() * total;
        if ((roll -= common) < 0) {
            return GpPetRarity.COMMON;
        }
        if ((roll -= uncommon) < 0) {
            return GpPetRarity.UNCOMMON;
        }
        return GpPetRarity.RARE;
    }

    /** Tỷ lệ nhận Pet MỚI khi mở Key Pet (%) - cấu hình riêng từng loại Key. */
    public static double petSuccessPercent(GpConfig cfg, GpPetRarity rarity) {
        return switch (rarity) {
            case UNCOMMON -> Math.max(0, cfg.uncommonPetSuccessPercent);
            case RARE -> Math.max(0, cfg.rarePetSuccessPercent);
            default -> Math.max(0, cfg.commonPetSuccessPercent);
        };
    }

    /** Quay có trúng Pet mới không khi mở Key (pet càng hiếm càng khó). */
    public static boolean rollPetSuccess(GpConfig cfg, GpPetRarity rarity) {
        double pct = petSuccessPercent(cfg, rarity);
        return pct > 0 && RANDOM.nextDouble() * 100.0 < pct;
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

    /** (cũ) Giữ cho tương thích API - bậc Key giờ nhưnh nhất mọi rương, xem {@link #rollKeyRarity(GpConfig)}. */
    public static GpPetRarity rollKeyRarity(GpConfig cfg, String chestNum) {
        return rollKeyRarity(cfg);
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

    /** Chọn 1 item linh tinh + số lượng (dùng khi quay hụt). */
    public static Roll rollFiller(GpConfig cfg) {
        List<String> fillers = cfg.fillerItems;
        if (fillers == null || fillers.isEmpty()) {
            return new Roll(RewardType.EMPTY, null, 0, null, 0);
        }
        String item = fillers.get(RANDOM.nextInt(fillers.size()));
        int count = cfg.fillerMinCount + RANDOM.nextInt(Math.max(1, cfg.fillerMaxCount - cfg.fillerMinCount + 1));
        return new Roll(RewardType.ORE, null, 0, item, count);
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
