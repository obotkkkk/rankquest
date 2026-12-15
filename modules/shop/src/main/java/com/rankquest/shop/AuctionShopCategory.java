package com.rankquest.shop;

import net.minecraft.server.level.ServerPlayer;
import java.util.List;

public final class AuctionShopCategory implements ShopCategory {
    @Override public String id(){return "auction-house";}
    @Override public String title(){return "Auction House";}
    @Override public String icon(){return "CHEST";}
    @Override public List<String> lore(){return List.of("§7Đấu giá vật phẩm bằng Point","§7Hết hạn sau 7 ngày uptime","§7Kho nhận: Ender Chest");}
    @Override public String permission(){return null;}
    @Override public boolean available(){return ShopModule.auctionRepository()!=null && ShopModule.auctionRepository().schemaReady();}
    @Override public void open(ServerPlayer player){AuctionGui.open(player);}
    @Override public String command(){return "ah";}
}
