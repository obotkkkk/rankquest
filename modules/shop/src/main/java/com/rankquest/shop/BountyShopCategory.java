package com.rankquest.shop;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;

public final class BountyShopCategory implements ShopCategory {
    @Override public String id() { return "kill-bounty"; }
    @Override public String title() { return "Kill Bounty"; }
    @Override public String icon() { return "DIAMOND"; }
    @Override public List<String> lore() {
        return List.of("§7Treo thưởng săn mục tiêu bằng Point",
                "§7Thời hạn §e12 giờ uptime",
                "§7Thuế §e6%§7 chỉ khi hoàn thành");
    }
    @Override public String permission() { return null; }
    @Override public boolean available() {
        return ShopModule.bountyRepository() != null && ShopModule.bountyRepository().schemaReady();
    }
    @Override public void open(ServerPlayer player) { BountyGui.open(player); }
    @Override public String command() { return "bounty"; }
}
