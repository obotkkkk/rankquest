package com.rankquest.gachapet;

import com.rankquest.gui.CoreMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.Map;

/**
 * GUI mở Pet Key (chuột phải key): quay trong pool CÙNG BẬC, đã loại pet sở hữu
 * (chống trùng tuyệt đối). Full 20/20 → ô kính xanh "Chúc mừng...".
 * Kết quả: Rỗng | Item linh tinh | Pet mới.
 */
public final class KeyOpenGui {

    private KeyOpenGui() {
    }

    public static void open(ServerPlayer player, GpPetRarity rarity) {
        GpOwnership.refresh(player.getUUID());
        SimpleContainer container = new SimpleContainer(27);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 27; i++) {
            container.setItem(i, GpItems.pane());
        }

        int owned = GpOwnership.countByRarity(player.getUUID(), rarity);
        int total = GpPetRegistry.byRarity(rarity).size();
        boolean full = owned >= Math.min(GpState.config().maxPerRarity, total);

        if (full) {
            // Full pool: cả 9 ô giữa là kính xanh + thông điệp
            for (int i = 9; i <= 17; i++) {
                container.setItem(i, GpItems.greenPane());
            }
            container.setItem(13, GpItems.button(Items.LIME_STAINED_GLASS,
                    "§a✔ Chúc mừng bạn đã sở hữu toàn bộ pet bậc " + rarity.displayName() + "!",
                    "§7Sở hữu: §f" + owned + "/" + total,
                    "§7Key này có thể giữ làm kỷ niệm hoặc đưa admin đổi thưởng."));
            container.setItem(26, GpItems.button(Items.BARRIER, "§c✖ Đóng"));
            actions.put(26, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    p.closeContainer();
                }
            });
        } else {
            container.setItem(4, GpItems.button(Items.NETHER_STAR,
                    "§e🔑 Quay Pet " + rarity.color() + rarity.displayName(),
                    "§7Sở hữu: §f" + owned + "/" + total + " §7bậc này",
                    "§7Pet đã có sẽ bị §cloại khỏi pool§7 (không trùng)"));
            container.setItem(11, GpItems.button(Items.AMETHYST_SHARD, "§d✨ BẮT ĐẦU QUAY",
                    "§7Kết quả có thể là:",
                    "§7– §aPet mới §7(mở khóa vào /pet)",
                    "§7– §fItem linh tinh",
                    "§7– §cRỗng"));
            actions.put(11, (p, button, type) -> {
                if (type == ClickType.PICKUP) {
                    roll(p, rarity);
                }
            });
            container.setItem(15, GpItems.button(Items.BARRIER, "§c✖ Đóng"));
            actions.put(15, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    p.closeContainer();
                }
            });
        }

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 3, player.getUUID(), actions),
                Component.literal("§e🔑 Quay Pet " + rarity.displayName())));
    }

    /** Quay 1 lần bằng key: tiêu 1 key → animation rương 3D → kết quả theo pool còn thiếu. */
    private static void roll(ServerPlayer player, GpPetRarity rarity) {
        if (GpChestAnimation.isPlaying(player.getUUID())) {
            player.sendSystemMessage(Component.literal("§cĐang quay, chờ xong nhé!"));
            return;
        }
        // 1. Tìm + tiêu 1 key đúng bậc (trước khi random - chống nhân bản kết quả)
        if (!consumeKey(player, rarity)) {
            player.sendSystemMessage(Component.literal("§cBạn không có Key Pet bậc này!"));
            return;
        }
        // 2. Pool còn thiếu (đã loại pet sở hữu) - roll TRƯỚC để biết icon hiển thị
        GpPetRegistry.PetDef won = GachaEngine.pickMissingPet(
                GpPetRegistry.byRarity(rarity),
                GpOwnership.ownedTypeIds(player.getUUID()));
        GpConfig cfg = GpState.config();
        boolean fillerWin = won == null && java.util.concurrent.ThreadLocalRandom.current().nextBoolean()
                && !cfg.fillerItems.isEmpty();
        String filler = fillerWin ? cfg.fillerItems.get(
                java.util.concurrent.ThreadLocalRandom.current().nextInt(cfg.fillerItems.size())) : null;

        // 3. Animation rương mở với icon kết quả
        ItemStack icon = won != null ? petIconItem(won)
                : (filler != null ? itemIconOf(filler) : new ItemStack(net.minecraft.world.item.Items.BARRIER));
        player.closeContainer();
        GpChestAnimation.play(player, icon, () -> {
            if (won != null) {
                // 4a. Trúng pet mới: mở khóa + auto trang bị nếu đang trống
                boolean activated = GpOwnership.activatePet(player.getUUID(),
                        player.getName().getString(), won);
                GpOwnership.refresh(player.getUUID());
                player.sendSystemMessage(Component.literal(
                        "§a🎉 CHÚC MỪNG! Bạn mở khóa " + won.label() + "§a!"));
                if (activated) {
                    GpPetEffect.announce(player, won);
                    GpPetEffect.apply(player, won);
                    GpPetController.spawn(player, won);
                } else {
                    player.sendSystemMessage(Component.literal(
                            "§7Đã lưu vào §f/pet §7- chuột phải để trang bị."));
                }
            } else if (filler != null) {
                giveItem(player, filler, 8);
                player.sendSystemMessage(Component.literal("§7Hụt pet - nhận vài item linh tinh."));
            } else {
                player.sendSystemMessage(Component.literal("§cHụt rồi! Chúc may mắn lần sau."));
            }
        });
    }

    /** Icon 3D cho pet trúng thưởng (item đại diện mob, có tên pet). */
    private static ItemStack petIconItem(GpPetRegistry.PetDef def) {
        ItemStack stack = PetInventoryGui.mobIconItem(def);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                Component.literal(def.label()).withStyle(s -> s.withItalic(false)));
        return stack;
    }

    private static ItemStack itemIconOf(String itemId) {
        try {
            var id = net.minecraft.resources.Identifier.parse(itemId);
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
            return new ItemStack(item);
        } catch (Exception e) {
            return new ItemStack(net.minecraft.world.item.Items.PAPER);
        }
    }

    /** Tiêu 1 key đúng bậc (duyệt túi + hotbar). */
    private static boolean consumeKey(ServerPlayer player, GpPetRarity rarity) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (GpItems.isPetKey(stack) && GpItems.keyRarity(stack) == rarity) {
                stack.shrink(1);
                return true;
            }
        }
        return false;
    }

    private static void giveItem(ServerPlayer player, String itemId, int count) {
        try {
            var id = net.minecraft.resources.Identifier.parse(itemId);
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
            ItemStack stack = new ItemStack(item, count);
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
        } catch (Exception ignored) {
        }
    }
}
