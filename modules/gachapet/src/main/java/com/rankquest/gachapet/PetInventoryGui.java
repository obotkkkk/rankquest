package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import com.rankquest.command.CoreMenu;
import com.rankquest.util.Message;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * GUI /pet – danh sách pet đã sở hữu, click phải để equip/unequip.
 *
 * Layout 6×9 = 54 slots:
 * Row 0-1: Pane xám + tiêu đề
 * Row 2-4: Slots pet (grid 3×3 per row)
 * Row 5: Pane xám + hướng dẫn
 */
public final class PetInventoryGui {

    private static final Logger LOGGER = LoggerFactory.getLogger("PetInventoryGui");

    private PetInventoryGui() {}

    /** Mở GUI danh sách pet của player. */
    public static void open(ServerPlayer player) {
        // Refresh ownership cache
        GpPetOwnershipCache.refresh(player.getUUID());

        var corePets = RankQuestAPI.isServiceReady() ?
                RankQuestAPI.pets().getPlayerPets(player.getUUID()) : List.of();

        SimpleContainer container = new SimpleContainer(54);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();

        // Row 0-1: Title + pane
        container.setItem(0, GpItems.buttonWithLore(Items.PLAYER_HEAD, "§6🐾 Danh Sách Pet",
                List.of("§fSở hữu: §e" + corePets.size(),
                        "§7Mỗi bậc có tối đa " + GpConfig.INSTANCE.maxPerRarity + " con"),
                null));
        fillPanes(container, 1, 9);

        // Row 2-5: Pet grid (3 rows × 3 pets per row = max 12 hiển thị)
        int slotIndex = 27; // start at row 3, slot 0
        int displayed = 0;
        int maxDisplay = 12;

        for (int i = 0; i < corePets.size() && displayed < maxDisplay; i++) {
            Pet pet = corePets.get(i);
            ItemStack petStack = createPetItem(pet);
            boolean isActive = pet.active();

            if (isActive) {
                // Pet đang active: highlight với golden border effect
                petStack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                        Component.literal("§6⭐ " + getMobDisplayName(pet)).withStyle(s -> s.withItalic(false)));
                var loreLines = new ArrayList<Component>();
                addLoreToList(loreLines, "§eĐang trang bị!", false);
                addLoreToList(loreLines, "§7– Bậc: §b" + getRarityColor(pet.rarity()) + pet.rarity().name(), false);
                petStack.set(net.minecraft.core.component.DataComponents.LORE,
                        new net.minecraft.world.item.component.ItemLore(loreLines));
            } else {
                // Pet chưa active: grayed out slightly
                petStack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                        Component.literal("§f" + getMobDisplayName(pet)).withStyle(s -> s.withItalic(false)));
            }

            int slot = slotIndex + (displayed % 3);
            container.setItem(slot, petStack);

            // Click action: Equip/Unequip pet
            String petId = pet.petId();
            String typeId = pet.typeId();
            actions.put(slot, (p, btn, type) -> handlePetClick(p, petId, typeId, isActive));

            displayed++;
            if ((displayed % 3) == 0) {
                slotIndex += 9; // move to next row
            }
        }

        // Fill remaining slots with panes
        for (int s = 27; s <= 53; s++) {
            if (container.getItem(s).isEmpty()) {
                container.setItem(s, GpItems.pane());
            }
        }

        // Row 0 pane
        container.setItem(0, GpItems.buttonWithLore(Items.TORCH, "§6🐾 Danh Sách Pet",
                List.of("§fSở hữu: §e" + corePets.size(),
                        "§7Mỗi bậc tối đa " + GpConfig.INSTANCE.maxPerRarity),
                null));
        fillPanes(container, 1, 9);

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, pi, ctx) -> new CoreMenu(syncId, pi, container, 6,
                        player.getUUID(), actions),
                Component.literal("§6🐾 Pet Inventory")));
    }

    /** Xử lý click vào pet slot. */
    private static void handlePetClick(ServerPlayer player, String petId, String typeId,
                                        boolean currentlyActive) {
        if (!RankQuestAPI.isServiceReady()) {
            Message.tell(player, "§cPet service chưa sẵn sàng.");
            return;
        }
        var petSvc = RankQuestAPI.pets();

        if (currentlyActive) {
            // Tháo pet ra
            try {
                petSvc.setActivePet(player.getUUID(), "none");
                Message.tell(player, "§7🐾 Đã tháo pet ra.");
                GpPetEffect.clearAllBuffs(player);
            } catch (Exception e) {
                LOGGER.warn("[GachaPet] error unequipping pet: {}", e.toString());
                Message.tell(player, "§cKhông thể tháo pet.");
            }
        } else {
            // Equipping pet mới → tự động thay pet cũ (max 1 pet)
            boolean ok = petSvc.setActivePet(player.getUUID(), petId);
            if (ok) {
                Message.tell(player, "§a🐾 Đã trang bị pet!");
                GpPetEffect.onPlayerJoinOrDimensionChange(player);
            } else {
                Message.tell(player, "§cKhông thể trang bị pet này.");
            }
        }
    }

    /** Tạo ItemStack cho một pet. */
    private static ItemStack createPetItem(Pet pet) {
        EntityType<?> entityType = GpPetRegistry.entityTypeOf(pet.typeId());
        Item item = getVanillaItemForEntityType(entityType);
        return GpItems.buttonWithLore(item, "§f" + getMobDisplayName(pet),
                List.of(
                        "§7– Cấp: §b" + pet.level(),
                        "§7– Bậc: §f" + pet.rarity().name(),
                        "",
                        "§o" + (pet.active() ? "§6⚡ Đang trang bị" : "§7Chuột phải để trang bị")
                ));
    }

    /** Map entity type → vanilla item cho rendering. */
    private static Item getVanillaItemForEntityType(EntityType<?> type) {
        return switch (type) {
            case EntityType.WOLF -> Items.BONE;
            case EntityType.CAT -> Items.FISH;
            case EntityType.HORSE -> Items.LEATHER;
            case EntityType.RABBIT -> Items.RABBIT_FOOT;
            case EntityType.FOX -> Items.SALMON;
            case EntityType.PARROT -> Items.GREEN_DYE;
            case EntityType.OCELOT -> Items.COBBLESTONE;
            case EntityType.TURTLE -> Items.SCULK_SENSOR;
            case EntityType.LLAMA -> Items.WHITE_WOOL;
            default -> Items.AIR;
        };
    }

    /** Lấy tên hiển thị dễ đọc cho mob. */
    private static String getMobDisplayName(Pet pet) {
        return pet.typeId().replace("_", " ").toUpperCase(Locale.ROOT);
    }

    /** Màu rarity. */
    private static String getRarityColor(com.rankquest.api.pet.PetRarity rarity) {
        return switch (rarity) {
            case COMMON -> "§7";
            case UNCOMMON -> "§a";
            case RARE -> "§b";
            case EPIC -> "§d";
            case LEGENDARY -> "§6";
        };
    }

    /** Fill panes xám. */
    private static void fillPanes(SimpleContainer container, int from, int to) {
        ItemStack pane = GpItems.pane();
        for (int i = from; i < to && i < container.getContainerSize(); i++) {
            if (container.getItem(i).isEmpty()) {
                container.setItem(i, pane.copy());
            }
        }
    }

    private static void addLoreToList(java.util.List<Component> list, String text, boolean isLore) {
        list.add(Component.literal(text).withStyle(s -> s.withItalic(false)));
    }
}
