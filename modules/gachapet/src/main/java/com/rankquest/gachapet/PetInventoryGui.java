package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import com.rankquest.gui.CoreMenu;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * GUI /pet — bố cục mới:
 * <pre>
 * Row 0 : [info] ... [ĐANG TRANG BỊ ⭐ (viền enchant)] ... [đóng]
 * Row 1+ : 3 mục bậc (Thường / Trung Bình / Thượng Cổ), pet sở hữu click → GUI XÁC NHẬN
 *          (chống trượt tay — không còn 1 click là trúng pet)
 * </pre>
 * Pet đang trang bị có viền enchant + lore đầy đủ chỉ số.
 */
public final class PetInventoryGui {

    private PetInventoryGui() {
    }

    public static void open(ServerPlayer player) {
        GpOwnership.refresh(player.getUUID());
        SimpleContainer container = new SimpleContainer(54);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 54; i++) {
            container.setItem(i, GpItems.pane());
        }

        GpPetRegistry.PetDef equipped = GpOwnership.equippedPetDef(player.getUUID());

        container.setItem(0, GpItems.button(Items.BONE, "§6🐾 Pet của tôi",
                "§7Đã sở hữu: §f" + countOwned(player) + "/" + GpPetRegistry.count(),
                "§7Đang trang bị: §f" + (equipped == null ? "(không có)" : equipped.displayName()),
                "§eClick pet → GUI xác nhận → trang bị/tháo"));

        // ===== Slot "Đang trang bị" ở giữa hàng đầu =====
        if (equipped != null) {
            ItemStack equippedIcon = petIcon(equipped, true, true);
            container.setItem(4, equippedIcon);
            actions.put(4, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    openConfirm(p, equipped, true);
                }
            });
        } else {
            container.setItem(4, GpItems.button(Items.NAME_TAG, "§7(Chưa trang bị pet)",
                    "§7Chọn 1 pet bên dưới để trang bị"));
        }

        container.setItem(8, GpItems.button(Items.BARRIER, "§c✖ Đóng"));
        actions.put(8, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                p.closeContainer();
            }
        });

        // ===== Grid 3 bậc (row 1 trở đi) =====
        int slot = 9;
        for (GpPetRarity rarity : GpPetRarity.values()) {
            container.setItem(slot, rarityHeader(player, rarity));
            slot += 1;
            for (GpPetRegistry.PetDef def : GpPetRegistry.byRarity(rarity)) {
                if (slot >= 54) {
                    break;
                }
                boolean owned = GpOwnership.ownsType(player.getUUID(), def.coreTypeId());
                boolean isEquipped = equipped != null && equipped.typeId().equals(def.typeId());
                container.setItem(slot, petIcon(def, owned, isEquipped));
                if (owned) {
                    final GpPetRegistry.PetDef petDef = def;
                    actions.put(slot, (p, button, type) -> {
                        if (type == ClickType.PICKUP) {
                            // Mọi click (trái/phải) đều qua GUI xác nhận - chống trượt tay
                            openConfirm(p, petDef, isEquipped);
                        }
                    });
                }
                slot++;
            }
            slot = ((slot - 9) / 9 + 1) * 9 + 9;
            if (slot >= 54) {
                break;
            }
        }

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 6, player.getUUID(), actions),
                Component.literal("§6🐾 Pet của tôi")));
    }

    private static int countOwned(ServerPlayer player) {
        int count = 0;
        for (GpPetRarity rarity : GpPetRarity.values()) {
            count += GpOwnership.countByRarity(player.getUUID(), rarity);
        }
        return count;
    }

    // ================= GUI xác nhận (chống trượt tay) =================

    private static void openConfirm(ServerPlayer player, GpPetRegistry.PetDef def, boolean currentlyEquipped) {
        SimpleContainer container = new SimpleContainer(27);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 27; i++) {
            container.setItem(i, GpItems.pane());
        }
        container.setItem(11, petIcon(def, true, currentlyEquipped));
        String action = currentlyEquipped ? "§cTHÁO pet này?" : "§aTRANG BỊ pet này?";
        container.setItem(13, GpItems.button(Items.PAPER, "§eXác nhận",
                action,
                "§7" + def.displayName() + " §7(" + def.rarity().displayName() + "§7)",
                currentlyEquipped ? "§7Buff sẽ bị gỡ, pet vẫn còn trong bộ sưu tập."
                        : "§7Pet đang trang bị (nếu có) sẽ tự được tháo."));
        container.setItem(15, currentlyEquipped
                ? GpItems.button(Items.RED_DYE, "§c✔ XÁC NHẬN THÁO")
                : GpItems.button(Items.LIME_DYE, "§a✔ XÁC NHẬN TRANG BỊ"));
        actions.put(15, (p, b, t) -> {
            if (t != ClickType.PICKUP) {
                return;
            }
            p.closeContainer();
            if (currentlyEquipped) {
                boolean ok = GpOwnership.deactivatePet(p.getUUID());
                if (ok) {
                    GpPetController.despawn(p.getUUID());
                    p.sendSystemMessage(Component.literal("§7🐾 Đã tháo pet."));
                } else {
                    p.sendSystemMessage(Component.literal("§cKhông tháo được."));
                }
            } else {
                boolean ok = GpOwnership.activatePet(p.getUUID(), p.getName().getString(), def);
                if (ok) {
                    GpPetEffect.announce(p, def);
                    GpPetEffect.apply(p, def);
                    GpPetController.spawn(p, def);
                } else {
                    p.sendSystemMessage(Component.literal("§cKhông trang bị được pet."));
                }
            }
            open(p);
        });
        container.setItem(17, GpItems.button(Items.BARRIER, "§c✖ Huỷ"));
        actions.put(17, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                p.closeContainer();
                open(p);
            }
        });

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 3, player.getUUID(), actions),
                Component.literal("§eXác nhận " + (currentlyEquipped ? "tháo" : "trang bị") + " pet")));
    }

    // ================= Icon + lore =================

    private static ItemStack rarityHeader(ServerPlayer player, GpPetRarity rarity) {
        int owned = GpOwnership.countByRarity(player.getUUID(), rarity);
        int total = GpPetRegistry.byRarity(rarity).size();
        boolean full = owned >= Math.min(GpState.config().maxPerRarity, total);
        return GpItems.button(full ? Items.LIME_STAINED_GLASS_PANE : Items.PAPER,
                rarity.color() + "◆ " + rarity.displayName(),
                "§7Sở hữu: §f" + owned + "/" + total,
                full ? "§a✔ Đã sở hữu TOÀN BỘ bậc này!" : "§7Chưa đủ - tiếp tục quay nhé!");
    }

    private static ItemStack petIcon(GpPetRegistry.PetDef def, boolean owned, boolean equipped) {
        if (!owned) {
            return GpItems.button(Items.GRAY_DYE, "§8???",
                    "§7Chưa sở hữu", "§7Quay Key " + def.rarity().displayName() + " để mở khóa");
        }
        ItemStack stack = mobIconItem(def);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(
                        (equipped ? "§6⭐ " : "") + def.label())
                .withStyle(s -> s.withItalic(false)));
        if (equipped) {
            // Viền enchant = đang trang bị
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        List<String> lore = new ArrayList<>();
        lore.add("§7Bậc: " + def.rarity().color() + def.rarity().displayName());
        lore.add("§7Trạng thái: " + (equipped ? "§6⚡ ĐANG TRANG BỊ" : "§fChưa trang bị"));
        lore.add("");
        addStatLore(def, lore);
        lore.add("");
        lore.add(equipped ? "§eClick để THÁO (qua xác nhận)"
                : "§eClick để TRANG BỊ (qua xác nhận)");
        return GpItems.buttonWithLore(stack, lore);
    }

    /** Lore chỉ số đầy đủ (dùng chung cho GUI + xác nhận). */
    public static void addStatLore(GpPetRegistry.PetDef def, List<String> lore) {
        var attrs = def.attributes();
        var income = GpPetStatSchema.parsePercent(attrs.get(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE));
        if (income.signum() > 0) {
            lore.add(String.format("§7– Giảm thuế TNCN: §e%.0f%%", income.doubleValue() * 100));
        }
        var buy = GpPetStatSchema.parsePercent(attrs.get(GpPetStatSchema.ATTR_TAX_SHOP_BUY_REDUCE));
        if (buy.signum() > 0) {
            lore.add(String.format("§7– Giảm thuế mua: §e%.0f%%", buy.doubleValue() * 100));
        }
        var sell = GpPetStatSchema.parsePercent(attrs.get(GpPetStatSchema.ATTR_TAX_SHOP_SELL_REDUCE));
        if (sell.signum() > 0) {
            lore.add(String.format("§7– Giảm thuế bán: §e%.0f%%", sell.doubleValue() * 100));
        }
        var general = GpPetStatSchema.parsePercent(attrs.get(GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE));
        if (general.signum() > 0) {
            lore.add(String.format("§7– Giảm thuế chung: §e%.0f%%", general.doubleValue() * 100));
        }
        int attack = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_ATTACK_POWER));
        if (attack > 0) {
            lore.add("§7– Sức mạnh: §c+" + attack + "%");
        }
        int speed = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_MOVEMENT_SPEED));
        if (speed > 0) {
            lore.add("§7– Tốc độ: §b+" + speed + "%");
        }
        int dr = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_DAMAGE_REDUCTION));
        if (dr > 0) {
            lore.add("§7– Giảm sát thương: §a+" + dr + "%");
        }
        double regen = parseDouble(attrs.get(GpPetStatSchema.ATTR_HEALTH_REGEN));
        if (regen > 0) {
            lore.add("§7– Hồi máu: §a" + regen + "/s");
        }
        int mining = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_MINING_EFFICIENCY));
        if (mining > 0) {
            lore.add("§7– Đào nhanh: §e+" + mining + "%");
        }
        int fishing = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_FISHING_LUCK));
        if (fishing > 0) {
            lore.add("§7– Câu cá: §b+" + fishing + "%");
        }
        int xp = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_XP_GAIN));
        if (xp > 0) {
            lore.add("§7– Kinh nghiệm: §a+" + xp + "%");
        }
    }

    private static double parseDouble(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Double.parseDouble(raw.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Item đại diện mob vanilla (ItemStack, dùng cho GUI + animation 3D). */
    public static ItemStack mobIconItem(GpPetRegistry.PetDef def) {
        return new ItemStack(mobIcon(def));
    }

    private static Item mobIcon(GpPetRegistry.PetDef def) {
        return switch (def.mobEntityType()) {
            case "minecraft:wolf" -> Items.BONE;
            case "minecraft:cat", "minecraft:ocelot" -> Items.STRING;
            case "minecraft:horse", "minecraft:skeleton_horse" -> Items.LEATHER_HORSE_ARMOR;
            case "minecraft:cow", "minecraft:mooshroom" -> Items.LEATHER;
            case "minecraft:pig", "minecraft:hoglin" -> Items.PORKCHOP;
            case "minecraft:chicken" -> Items.FEATHER;
            case "minecraft:sheep" -> Items.WHITE_WOOL;
            case "minecraft:bee" -> Items.HONEYCOMB;
            case "minecraft:fox" -> Items.SWEET_BERRIES;
            case "minecraft:guardian", "minecraft:elder_guardian" -> Items.PRISMARINE_SHARD;
            case "minecraft:blaze" -> Items.BLAZE_ROD;
            case "minecraft:creeper" -> Items.GUNPOWDER;
            case "minecraft:ender_dragon", "minecraft:endermite" -> Items.ENDER_EYE;
            case "minecraft:wither", "minecraft:wither_skeleton" -> Items.WITHER_SKELETON_SKULL;
            case "minecraft:warden" -> Items.SCULK_CATALYST;
            case "minecraft:ghast" -> Items.GHAST_TEAR;
            case "minecraft:iron_golem" -> Items.IRON_INGOT;
            case "minecraft:snow_golem" -> Items.SNOWBALL;
            case "minecraft:dolphin", "minecraft:squid", "minecraft:glow_squid",
                    "minecraft:salmon", "minecraft:tropical_fish", "minecraft:pufferfish",
                    "minecraft:axolotl", "minecraft:turtle" -> Items.COD;
            case "minecraft:shulker" -> Items.SHULKER_SHELL;
            case "minecraft:spider" -> Items.SPIDER_EYE;
            case "minecraft:llama", "minecraft:trader_llama", "minecraft:camel" -> Items.HAY_BLOCK;
            case "minecraft:villager", "minecraft:wandering_trader", "minecraft:zombie_villager" -> Items.EMERALD;
            case "minecraft:allay" -> Items.AMETHYST_SHARD;
            case "minecraft:phantom" -> Items.PHANTOM_MEMBRANE;
            case "minecraft:magma_cube" -> Items.MAGMA_CREAM;
            case "minecraft:ravager", "minecraft:vindicator", "minecraft:evoker",
                    "minecraft:piglin_brute" -> Items.TOTEM_OF_UNDYING;
            case "minecraft:breeze" -> Items.BREEZE_ROD;
            case "minecraft:stray", "minecraft:husk", "minecraft:zoglin" -> Items.ROTTEN_FLESH;
            case "minecraft:strider" -> Items.WARPED_FUNGUS;
            case "minecraft:sniffer" -> Items.SNIFFER_EGG;
            case "minecraft:frog" -> Items.SLIME_BALL;
            case "minecraft:goat" -> Items.GOAT_HORN;
            default -> Items.PAPER;
        };
    }
}
