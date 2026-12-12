package com.rankquest.top;

import com.rankquest.api.Perks;
import com.rankquest.api.RankQuestAPI;

import java.util.Map;

/**
 * Dinh nghia 3 bang TOP va rank thuong theo hang (chi top 1..3).
 *
 * point: Ty Phu / Trieu Phu / Dai Gia
 * kill : Sat Nhan Hang Loat / Sat Nhan / Sat Nhan Tap Su
 * mine : Nghien Cao Nien / Nghien Trung Nien / Nghien Nhe
 */
public final class TopRanks {

    public record RankSpec(String id, String display, String prefix, Perks perks) {
    }

    /** Thuong Point moi ngay cho top 1..3 (moi bang). */
    public static final int[] DAILY_POINTS = {5000, 3000, 2000};

    /** Ten/prefix mac dinh (dung khi top.json khong cau hinh). */
    private static RankSpec[] defaults(String category) {
        return switch (category) {
            case "point" -> new RankSpec[]{
                    spec("point", 1, "Tỷ Phú", "§6§l[Tỷ Phú]§r"),
                    spec("point", 2, "Triệu Phú", "§e§l[Triệu Phú]§r"),
                    spec("point", 3, "Đại Gia", "§f§l[Đại Gia]§r")
            };
            case "kill" -> new RankSpec[]{
                    spec("kill", 1, "Tử Thần", "§4§l[Tử Thần]§r"),
                    spec("kill", 2, "Sát Thủ", "§c§l[Sát Thủ]§r"),
                    spec("kill", 3, "Lính Mới", "§7§l[Lính Mới]§r")
            };
            case "breed" -> new RankSpec[]{
                    spec("breed", 1, "Trùm Trại", "§2§lTrùm Trại"),
                    spec("breed", 2, "Chăn Nuôi Gia", "§a§lChăn Nuôi Gia"),
                    spec("breed", 3, "Tập Nuôi", "§7§lTập Nuôi")
            };
            case "farm" -> new RankSpec[]{
                    spec("farm", 1, "Vua Nông Sản", "§6§lVua Nông Sản"),
                    spec("farm", 2, "Lão Nông", "§e§lLão Nông"),
                    spec("farm", 3, "Tập Trồng", "§7§lTập Trồng")
            };
            case "fish" -> new RankSpec[]{
                    spec("fish", 1, "Vua Biển", "§1§lVua Biển"),
                    spec("fish", 2, "Ngư Phủ", "§9§lNgư Phủ"),
                    spec("fish", 3, "Câu Cá Hụt", "§b§lCâu Cá Hụt")
            };
            case "mine" -> new RankSpec[]{
                    spec("mine", 1, "Vua Mỏ", "§b§l[Vua Mỏ]§r"),
                    spec("mine", 2, "Thợ Mỏ", "§a§l[Thợ Mỏ]§r"),
                    spec("mine", 3, "Thợ Học Việc", "§8§l[Học Việc]§r")
            };
            default -> new RankSpec[0];
        };
    }

    private static RankSpec spec(String category, int pos, String display, String prefix) {
        Perks perks = switch (pos) {
            case 1 -> new Perks(3, 3, 20);
            case 2 -> new Perks(2, 2, 10);
            default -> new Perks(1, 1, 5);
        };
        // uu tien cau hinh trong top.json
        try {
            TopConfig.RankEntry entry = TopConfig.get().rank(category, pos);
            if (entry != null) {
                if (entry.display != null && !entry.display.isBlank()) {
                    display = entry.display;
                }
                if (entry.prefix != null && !entry.prefix.isBlank()) {
                    prefix = entry.prefix;
                }
                perks = new Perks(Math.max(0, entry.questSlots), Math.max(0, entry.cancelPerDay),
                        Math.max(0, entry.rewardBonusPct));
            }
        } catch (Throwable ignored) {
            // khong co config -> dung mac dinh
        }
        return new RankSpec("top:" + category + ":" + pos, display, prefix, perks);
    }

    private TopRanks() {
    }

    /** Danh sach 3 bac cua 1 bang, da ap cau hinh trong top.json (doc lai moi lan goi). */
    public static RankSpec[] forCategory(String category) {
        return defaults(category);
    }

    public static RankSpec spec(String category, int pos) {
        RankSpec[] specs = forCategory(category);
        return pos >= 1 && pos <= specs.length ? specs[pos - 1] : null;
    }

    /** Tim spec theo id rank (vd. "top:mine:1"). */
    public static RankSpec byId(String rankId) {
        for (String category : new String[]{"point", "kill", "mine", "breed", "farm", "fish"}) {
            for (RankSpec spec : forCategory(category)) {
                if (spec.id().equals(rankId)) {
                    return spec;
                }
            }
        }
        return null;
    }

    /** Rank module da san sang chua (cap rank top can module rank). */
    public static boolean available() {
        return RankQuestAPI.perks("__probe__") != null;
    }
}
