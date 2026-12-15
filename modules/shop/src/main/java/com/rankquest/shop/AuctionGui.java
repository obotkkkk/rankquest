package com.rankquest.shop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.util.PointAmount;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class AuctionGui {
    private static final int PER_PAGE = 28;
    private static final int[] SLOTS = contentSlots();

    private AuctionGui() {}

    private static int[] contentSlots() {
        List<Integer> slots = new ArrayList<>();
        for (int row=1; row<=4; row++) for(int col=1; col<=7; col++) slots.add(row*9+col);
        return slots.stream().mapToInt(Integer::intValue).toArray();
    }

    public static void open(ServerPlayer player) { open(player, 1); }

    public static void open(ServerPlayer player, int page) {
        AuctionRepository repository = ShopModule.auctionRepository();
        if (!repository.schemaReady()) {
            player.sendSystemMessage(Component.literal("§cAuction House chưa sẵn sàng."));
            return;
        }
        RankQuestAPI.database().async("auction.gui-list", () -> {
            try {
                List<AuctionRepository.Listing> listings = repository.listOpen(System.currentTimeMillis());
                RankQuestAPI.server().execute(() -> render(player, page, listings));
            } catch (Exception e) {
                RankQuestAPI.server().execute(() -> player.sendSystemMessage(Component.literal("§cKhông đọc được Auction House")));
            }
        });
    }

    private static void render(ServerPlayer player, int page, List<AuctionRepository.Listing> listings) {
        int pages=Math.max(1,(listings.size()+PER_PAGE-1)/PER_PAGE);
        int p=Math.min(Math.max(1,page),pages);
        SimpleContainer inv=new SimpleContainer(54);
        Map<Integer,Consumer<ServerPlayer>> actions=new HashMap<>();
        fillBorder(inv);
        int from=(p-1)*PER_PAGE;
        for(int i=0;i<PER_PAGE && from+i<listings.size();i++) {
            AuctionRepository.Listing listing=listings.get(from+i);
            int slot=SLOTS[i];
            ItemStack preview;
            try { preview=AuctionNbt.decode(listing.itemNbt(), player.registryAccess()).copy(); }
            catch(RuntimeException e) { preview=new ItemStack(Items.BARRIER); }
            List<Component> lore=new ArrayList<>();
            lore.add(Component.literal("§7Người bán: §f"+listing.seller()));
            lore.add(Component.literal("§7Giá: §e"+PointAmount.format(listing.price())+" Point"));
            lore.add(Component.literal("§7Thuế người mua: 5%"));
            lore.add(Component.literal("§8ID: "+listing.id()));
            lore.add(Component.literal("§aClick để xem xác nhận"));
            preview.set(DataComponents.LORE,new ItemLore(lore));
            inv.setItem(slot,preview);
            actions.put(slot,sp->openConfirm(sp,listing,p));
        }
        inv.setItem(45,item(Items.ARROW,"§e« Trang trước","§7Trang "+Math.max(1,p-1)+"/"+pages));
        inv.setItem(53,item(Items.ARROW,"§eTrang sau »","§7Trang "+Math.min(pages,p+1)+"/"+pages));
        inv.setItem(49,item(Items.BOOK,"§6Trang §e"+p+"§7/§e"+pages,"§7Tổng §f"+listings.size()+" vật phẩm"));
        inv.setItem(48,item(Items.CHEST,"§bKho Ender Chest","§7Dùng /ah claim"));
        inv.setItem(50,item(Items.ARROW,"§e« Cửa hàng","§7Quay lại /shop"));
        inv.setItem(51,item(Items.BARRIER,"§cĐóng","§7Thoát Auction House"));
        actions.put(45,sp->open(sp,Math.max(1,p-1)));
        actions.put(53,sp->open(sp,Math.min(pages,p+1)));
        actions.put(48,sp->AuctionCommands.claim(sp));
        actions.put(50,ShopHubGui::open);
        actions.put(51,ServerPlayer::closeContainer);
        openMenu(player,inv,actions,"§6§lAUCTION HOUSE §8- §7"+listings.size()+" vật phẩm");
    }

    private static void openConfirm(ServerPlayer player, AuctionRepository.Listing listing, int backPage) {
        SimpleContainer inv=new SimpleContainer(27);
        Map<Integer,Consumer<ServerPlayer>> actions=new HashMap<>();
        ItemStack preview;
        try { preview=AuctionNbt.decode(listing.itemNbt(),player.registryAccess()).copy(); }
        catch(RuntimeException e){preview=new ItemStack(Items.BARRIER);}
        preview.set(DataComponents.LORE,new ItemLore(List.of(
                Component.literal("§7Người bán: §f"+listing.seller()),
                Component.literal("§7Giá: §e"+PointAmount.format(listing.price())+" Point"),
                Component.literal("§cThuế 5% của máy chủ"), Component.literal("§7Người mua trả đúng giá niêm yết"))));
        inv.setItem(13,preview);
        inv.setItem(11,item(Items.LIME_CONCRETE,"§a✔ Xác nhận mua","§7Trừ §e"+PointAmount.format(listing.price())+" Point"));
        inv.setItem(15,item(Items.RED_CONCRETE,"§c✘ Huỷ","§7Quay lại trang"));
        actions.put(11,sp->{
            String key="auction-purchase:"+listing.id()+":"+sp.getName().getString();
            RankQuestAPI.database().async("auction.purchase",()->{
                AuctionRepository.Operation op=ShopModule.auctionRepository().purchase(listing.id(),sp.getName().getString(),key,System.currentTimeMillis());
                RankQuestAPI.server().execute(()->{
                    sp.sendSystemMessage(Component.literal(op.message()));
                    if(op.kind()==AuctionRepository.ResultKind.OK) open(sp,backPage); else openConfirm(sp,listing,backPage);
                });
            });
        });
        actions.put(15,sp->open(sp,backPage));
        openMenu(player,inv,actions,"§e§lXÁC NHẬN MUA §8- §7"+listing.id());
    }

    private static void fillBorder(SimpleContainer inv) {
        ItemStack dark=item(Items.YELLOW_STAINED_GLASS_PANE," ");
        ItemStack light=item(Items.ORANGE_STAINED_GLASS_PANE," ");
        for(int slot=0;slot<54;slot++) {
            if(slot<9||slot>=45||slot%9==0||slot%9==8) inv.setItem(slot,slot%2==0?dark:light);
        }
    }

    private static ItemStack item(Item item,String name,String... lore) {
        ItemStack stack=new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME,Component.literal(name));
        if(lore.length>0) {
            List<Component> lines=new ArrayList<>();
            for(String line:lore) lines.add(Component.literal(line));
            stack.set(DataComponents.LORE,new ItemLore(lines));
        }
        return stack;
    }

    private static void openMenu(ServerPlayer player,SimpleContainer inv,Map<Integer,Consumer<ServerPlayer>> actions,String title) {
        player.openMenu(new SimpleMenuProvider((sync,pi,p)->new AuctionMenu(sync,pi,inv,actions),Component.literal(title)));
    }

    private static final class AuctionMenu extends ChestMenu {
        private final Map<Integer,Consumer<ServerPlayer>> actions;
        AuctionMenu(int sync,net.minecraft.world.entity.player.Inventory pi,net.minecraft.world.Container inv,
                    Map<Integer,Consumer<ServerPlayer>> actions) {
            super(MenuType.GENERIC_9x6,sync,pi,inv,6); this.actions=actions;
        }
        @Override public void clicked(int slotId,int button,ClickType clickType,net.minecraft.world.entity.player.Player player) {
            if(player instanceof ServerPlayer sp) {
                Consumer<ServerPlayer> action=actions.get(slotId); if(action!=null) action.accept(sp);
            }
        }
        @Override public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player,int index){return ItemStack.EMPTY;}
    }
}
