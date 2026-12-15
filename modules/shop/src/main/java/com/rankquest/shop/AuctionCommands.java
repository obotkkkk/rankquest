package com.rankquest.shop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.util.PointAmount;
import com.rankquest.util.NameKey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class AuctionCommands {
    private AuctionCommands() {}
    private static final Set<String> CLAIM_LOCK = ConcurrentHashMap.newKeySet();

    public static void claim(ServerPlayer player) {
        String key = NameKey.of(player.getName().getString());
        if (!CLAIM_LOCK.add(key)) {
            player.sendSystemMessage(Component.literal("§eĐang xử lý kho Auction, vui lòng chờ."));
            return;
        }
        RankQuestAPI.database().async("auction.claim", () -> {
            try {
                List<AuctionRepository.InboxItem> inbox =
                        ShopModule.auctionRepository().pendingInbox(player.getName().getString());
                ShopModule.auctionRepository().reserveInbox(player.getName().getString());
                RankQuestAPI.server().execute(() -> claimToEnderChest(player, inbox));
            } catch (Exception e) {
                RankQuestAPI.server().execute(() ->
                        player.sendSystemMessage(Component.literal("§cKhông thể đọc kho Ender Chest Auction")));
                CLAIM_LOCK.remove(key);
            }
        });
    }

    private static void claimToEnderChest(ServerPlayer player, List<AuctionRepository.InboxItem> inbox) {
        int placed=0;
        java.util.List<String> placedIds=new java.util.ArrayList<>();
        for(AuctionRepository.InboxItem row: inbox) {
            try {
                ItemStack stack=AuctionNbt.decode(row.itemNbt(),player.registryAccess());
                if(stack.isEmpty()) continue;
                boolean added=false;
                for(int slot=0;slot<player.getEnderChestInventory().getContainerSize();slot++) {
                    ItemStack existing=player.getEnderChestInventory().getItem(slot);
                    if(existing.isEmpty()) {
                        player.getEnderChestInventory().setItem(slot,stack.copy());
                        placed++;
                        placedIds.add(row.listingId());
                        added=true;
                        break;
                    }
                }
                if(!added) break;
            } catch(RuntimeException ignored) {}
        }
        if(placed>0) {
            final int n=placed;
            final java.util.List<String> ids=placedIds;
            RankQuestAPI.database().async("auction.claim.mark", () -> {
                try {
                    for(String listingId:ids) {
                        ShopModule.auctionRepository().claimListing(player.getName().getString(),listingId,System.currentTimeMillis());
                    }
                    ShopModule.auctionRepository().restoreClaiming(player.getName().getString());
                } catch(Exception ignored) {
                    try {
                        ShopModule.auctionRepository().restoreClaiming(player.getName().getString());
                    } catch(Exception ignoredAgain) {}
                } finally {
                    CLAIM_LOCK.remove(NameKey.of(player.getName().getString()));
                }
            });
            player.sendSystemMessage(Component.literal("§aĐã nhận §e"+n+"§a vật phẩm vào Ender Chest."));
        } else {
            player.sendSystemMessage(Component.literal("§eKho Ender Chest Auction trống hoặc không còn ô trống."));
            RankQuestAPI.database().async("auction.claim.restore", () -> {
                try {
                    ShopModule.auctionRepository().restoreClaiming(player.getName().getString());
                } catch (Exception ignored) {}
                CLAIM_LOCK.remove(NameKey.of(player.getName().getString()));
            });
        }
    }

    public static void sell(ServerPlayer player, String pointRaw, int amount) {
        if(amount<1) { player.sendSystemMessage(Component.literal("§cSố lượng phải lớn hơn 0")); return; }
        ItemStack held=player.getMainHandItem();
        if(held.isEmpty()) { player.sendSystemMessage(Component.literal("§cHãy cầm vật phẩm cần bán trên tay")); return; }
        if(amount>held.getCount()) { player.sendSystemMessage(Component.literal("§cBạn không có đủ vật phẩm")); return; }
        final BigDecimal price;
        try { price=PointAmount.parse(pointRaw); }
        catch(IllegalArgumentException e) { player.sendSystemMessage(Component.literal("§c"+e.getMessage())); return; }
        if(price.signum()<=0) { player.sendSystemMessage(Component.literal("§cGiá phải lớn hơn 0")); return; }
        ItemStack listingStack=held.copyWithCount(amount);
        String nbt;
        try { nbt=AuctionNbt.encode(listingStack,player.registryAccess()); }
        catch(RuntimeException e) { player.sendSystemMessage(Component.literal("§cKhông thể lưu vật phẩm")); return; }
        RankQuestAPI.database().async("auction.create", () -> {
            AuctionRepository.Operation op=ShopModule.auctionRepository()
                    .createListing(player.getName().getString(),price,nbt,System.currentTimeMillis());
            RankQuestAPI.server().execute(() -> {
                player.sendSystemMessage(Component.literal(op.message()));
                if(op.kind()==AuctionRepository.ResultKind.OK) {
                    ItemStack current=player.getMainHandItem();
                    if(!current.isEmpty()
                            && current.getItem() == listingStack.getItem()
                            && current.getComponents().equals(listingStack.copyWithCount(current.getCount()).getComponents())
                            && current.getCount() >= amount) {
                        current.shrink(amount);
                    } else {
                        player.sendSystemMessage(Component.literal(
                                "§eHãy giữ vật phẩm đang rao bán trên tay; giao dịch Auction đã lưu."));
                    }
                }
            });
        });
    }

    public static void cancel(ServerPlayer player,String listingId) {
        RankQuestAPI.database().async("auction.cancel", () -> {
            AuctionRepository.Operation op=ShopModule.auctionRepository()
                    .cancel(listingId,player.getName().getString(),System.currentTimeMillis());
            RankQuestAPI.server().execute(() -> player.sendSystemMessage(Component.literal(op.message())));
        });
    }
}
