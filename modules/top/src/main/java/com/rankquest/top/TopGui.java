package com.rankquest.top;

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
import java.util.List;

/**
 * /top - 3 hang, 3 o giua: Point (vang) / Kill (do) / Dao (lam).
 * Kinh xung quanh cung mau tung o, hover hien Top 1-3.
 */
public final class TopGui {

    private TopGui() {
    }

    public static void open(ServerPlayer player) {
        SimpleContainer inv = new SimpleContainer(54);

        for (int slot = 0; slot < 54; slot++) {
            int col = slot % 9;
            Item pane = col <= 2 ? Items.YELLOW_STAINED_GLASS_PANE
                    : col <= 5 ? Items.RED_STAINED_GLASS_PANE : Items.BLUE_STAINED_GLASS_PANE;
            inv.setItem(slot, item(pane, " "));
        }

        var stats = TopModule.stats();
        inv.setItem(10, topItem(Items.GOLD_INGOT, "point", "Point", "Point", stats));
        inv.setItem(13, topItem(Items.IRON_SWORD, "kill", "Kill", "mạng", stats));
        inv.setItem(16, topItem(Items.DIAMOND_PICKAXE, "mine", "Đào", "khối", stats));
        inv.setItem(28, topItem(Items.WHEAT, "breed", "Chăn Nuôi", "con", stats));
        inv.setItem(31, topItem(Items.WHEAT_SEEDS, "farm", "Nông Dân", "nông sản", stats));
        inv.setItem(34, topItem(Items.FISHING_ROD, "fish", "Câu Cá", "lần", stats));

        player.openMenu(new SimpleMenuProvider(
                (syncId, inv2, p) -> new ChestMenu(MenuType.GENERIC_9x6, syncId, inv2, inv, 6) {
                    @Override
                    public void clicked(int slotId, int button, ClickType clickType,
                                        net.minecraft.world.entity.player.Player pl) {
                        // khong lay duoc item nao (Esc de dong)
                    }

                    @Override
                    public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player pl, int index) {
                        return ItemStack.EMPTY;
                    }
                },
                Component.literal("§6§l✦ BẢNG XẾP HẠNG ✦")));
    }

    private static ItemStack topItem(Item icon, String category, String title, String unit,
                                     TopStats stats) {
        List<String> lore = new ArrayList<>();
        lore.add("§8§m                             ");
        List<TopStats.Entry> top3 = stats.top(category, 3);
        if (top3.isEmpty()) {
            lore.add("§7Chưa có ai trong bảng này.");
        } else {
            for (int i = 0; i < top3.size(); i++) {
                TopStats.Entry e = top3.get(i);
                String medal = switch (i) {
                    case 0 -> "§6①";
                    case 1 -> "§f②";
                    default -> "§c③";
                };
                lore.add(medal + " §f" + e.name() + " §8- §e" + shortNumber(e.value()) + " " + unit);
            }
        }
        lore.add("§8§m                             ");
        int min = TopConfig.get().minFor(category);
        lore.add("§7Yêu cầu vào bảng: §e≥ " + TopFormat.shortNumber(min) + " " + unit);
        lore.add("§7Thưởng mỗi ngày: §e" + TopConfig.get().pointsFor(1) + "§7/§e"
                + TopConfig.get().pointsFor(2) + "§7/§e" + TopConfig.get().pointsFor(3) + " Point (top 1/2/3)");
        lore.add("§7Kèm rank: §f" + TopRanks.spec(category, 1).display()
                + "§7, §f" + TopRanks.spec(category, 2).display()
                + "§7, §f" + TopRanks.spec(category, 3).display());

        ItemStack stack = item(icon, "§6§l" + title.toUpperCase() + " §8- §7top 3", lore.toArray(new String[0]));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return stack;
    }

    public static String shortNumber(long value) {
        return TopFormat.shortNumber(value);
    }

    private static ItemStack item(Item item, String name, String... lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        if (lore.length > 0) {
            List<Component> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(Component.literal(line));
            }
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        return stack;
    }
}
