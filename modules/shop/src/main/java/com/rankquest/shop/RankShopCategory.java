package com.rankquest.shop;

import com.rankquest.rank.RankQuestRank;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

public final class RankShopCategory implements ShopCategory {
    @Override
    public String id() {
        return "rank";
    }

    @Override
    public String title() {
        return "Shop Rank";
    }

    @Override
    public String icon() {
        return "DIAMOND";
    }

    @Override
    public List<String> lore() {
        return List.of("§7Mua rank bằng Point",
                "§7Đổi rank đã sở hữu",
                "§7Kho rank và cấp bậc");
    }

    @Override
    public String permission() {
        return null;
    }

    @Override
    public boolean available() {
        return FabricLoader.getInstance().isModLoaded("rankquest-rank");
    }

    @Override
    public void open(ServerPlayer player) {
        RankQuestRank.openRankGui(player);
    }

    @Override
    public String command() {
        return "rank";
    }
}
