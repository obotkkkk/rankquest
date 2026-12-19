package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import com.rankquest.gui.CoreMenu;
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
 * GUI /pet: danh sách pet đã sở hữu theo 3 bậc.
 * Chuột phải pet chưa trang bị → trang bị (tự thay pet đang đeo).
 * Chuột phải pet đang trang bị → tháo.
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

        Pet active = GpOwnership.activePet(player.getUUID());
        GpPetRegistry.PetDef equippedDef = GpOwnership.equippedPetDef(player.getUUID());

        container.setItem(4, GpItems.button(Items.BONE, "§6🐾 Pet của tôi",
                "§7Đang trang bị: §f" + (equippedDef == null ? "(không có)"
                        : equippedDef.label()),
                "§7Đã sở hữu: §f" + countOwned(player) + "/" + GpPetRegistry.count(),
                "§eChuột phải pet để trang bị / tháo"));

        int slot = 9;
        for (GpPetRarity rarity : GpPetRarity.values()) {
            container.setItem(slot, rarityHeader(player, rarity));
            slot += 1;
            for (GpPetRegistry.PetDef def : GpPetRegistry.byRarity(rarity)) {
                if (slot >= 54) {
                    break;
                }
                boolean owned = GpOwnership.ownsType(player.getUUID(), "gp_" + def.typeId());
                boolean equipped = equippedDef != null && equippedDef.typeId().equals(def.typeId());
                container.setItem(slot, petIcon(def, owned, equipped));
                if (owned) {
                    final GpPetRegistry.PetDef petDef = def;
                    actions.put(slot, (p, button, type) -> {
                        if (type != ClickType.PICKUP || button != 1) {
                            return;
                        }
                        if (equipped) {
                            boolean ok = GpOwnership.deactivatePet(p.getUUID());
                            p.sendSystemMessage(Component.literal(ok
                                    ? "§7🐾 Đã tháo pet." : "§cKhông tháo được."));
                            GpPetController.despawn(p.getUUID());
                        } else {
                            boolean ok = GpOwnership.activatePet(p.getUUID(),
                                    p.getName().getString(), petDef);
                            if (ok) {
                                GpPetEffect.announce(p, petDef);
                                GpPetEffect.apply(p, petDef);
                                GpPetController.spawn(p, petDef);
                            } else {
                                p.sendSystemMessage(Component.literal("§cKhông trang bị được pet."));
                            }
                        }
                        open(p);
                    });
                }
                slot++;
            }
            // Xuống dòng theo bậc: mỗi bậc bắt đầu đầu hàng mới
            slot = ((slot - 9) / 9 + 1) * 9 + 9;
            if (slot >= 54) {
                break;
            }
        }

        container.setItem(53, GpItems.button(Items.BARRIER, "§c✖ Đóng"));
        actions.put(53, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                p.closeContainer();
            }
        });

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
        List<String> lore = new ArrayList<>();
        lore.add("§7Bậc: " + def.rarity().color() + def.rarity().displayName());
        addStatLore(def, lore);
        lore.add(equipped ? "§6⚡ ĐANG TRANG BỊ - chuột phải để tháo"
                : "§eChuột phải để trang bị");
        return GpItems.button(equipped ? Items.NAME_TAG : mobIcon(def), def.label(), lore);
    }

    private static void addStatLore(GpPetRegistry.PetDef def, List<String> lore) {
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
