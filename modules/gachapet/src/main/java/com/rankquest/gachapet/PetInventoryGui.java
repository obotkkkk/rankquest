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
import java.util.UUID;
import java.util.Comparator;

/**
 * GUI /pet — danh sách pet người chơi SỞ HỮU, có PHÂN TRANG:
 * <pre>
 * Row 0 : [info tổng] ... [ĐANG TRANG BỊ ⭐] ... [đóng]
 * Row 1-3: pet đã sở hữu (27 ô/trang), pet đang trang bị có viền enchant ⭐
 * Row 4 : [◀ trang trước] [trang x/y] [trang sau ▶] ... [đóng]
 * </pre>
 * Click pet → GUI XÁC NHẬN (chống trượt tay). Giới hạn 1 pet trang bị của Core giữ nguyên
 * (không nhầm với giới hạn bộ sưu tập 20/bậc — bộ sưu tập đầy chỉ chặn quay trùng,
 * không bao giờ xoá/ghi đè pet cũ).
 */
public final class PetInventoryGui {

    /** Trang đang xem theo player. */
    private static final Map<UUID, Integer> PAGE = new HashMap<>();
    /** v3.1 BỘ LỌC pet: 0=Tất cả (mặc định), 1=Thường, 2=Trung, 3=Thượng. Nút bấm xoay
     *  vòng; THOÁT GUI (không bấm nút) quay về 0. */
    private static final Map<UUID, Integer> RARITY_FILTER = new HashMap<>();
    /** Số ô pet mỗi trang (3 hàng giữa). */
    private static final int PAGE_SIZE = 27;

    private PetInventoryGui() {
    }

    public static void open(ServerPlayer player) {
        // Mở GUI MỚI (từ lệnh/khác) -> bộ lọc về Tất cả như spec "thoát vào lại về 1"
        RARITY_FILTER.put(player.getUUID(), 0);
        open(player, PAGE.getOrDefault(player.getUUID(), 0), true);
    }

    public static void open(ServerPlayer player, int page) {
        open(player, page, true);
    }

    /** keepFilter=false -> reset bộ lọc về Tất cả. */
    public static void open(ServerPlayer player, int page, boolean keepFilter) {
        if (!keepFilter) {
            RARITY_FILTER.put(player.getUUID(), 0);
        }
        // Đọc cache bất đồng bộ rồi mới dựng GUI (không query DB trên server thread)
        GpOwnership.refreshAsync(player.getUUID(), () -> openNow(player, Math.max(0, page)));
    }

    private static void openNow(ServerPlayer player, int page) {
        if (!player.isAlive() || player.hasDisconnected()) {
            return;
        }
        SimpleContainer container = new SimpleContainer(54);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 54; i++) {
            container.setItem(i, GpItems.pane());
        }

        GpPetRegistry.PetDef equipped = GpOwnership.equippedPetDef(player.getUUID());
        List<GpPetRegistry.PetDef> owned = ownedSorted(player);

        int totalOwned = owned.size();
        int maxPage = Math.max(0, (totalOwned - 1) / PAGE_SIZE);
        int safePage = Math.min(page, maxPage);
        PAGE.put(player.getUUID(), safePage);

        container.setItem(0, GpItems.button(Items.BONE, "§6🐾 Pet của tôi",
                "§7Đã sở hữu: §f" + totalOwned + "/" + GpPetRegistry.count(),
                "§7Đang trang bị: §f" + (equipped == null ? "(không có)" : equipped.displayName()),
                "§eClick pet → GUI xác nhận → trang bị/tháo"));

        // ===== Nút Ẩn/Hiện Pet (ổn định mọi trang - luon o slot 6 hàng đầu) =====
        boolean petVisible = GpVisibilitySettings.isVisible(player.getUUID());
        container.setItem(6, visibilityButton(petVisible));
        actions.put(6, (p, b, t) -> {
            if (t != ClickType.PICKUP) {
                return;
            }
            boolean nowVisible = GpVisibilitySettings.isVisible(p.getUUID());
            boolean newVisible = !nowVisible;
            if (newVisible) {
                // HIỆN: bỏ cờ ẩn + sinh lại đúng pet đang trang bị (kèm trang bị config)
                GpPetController.showPet(p.getUUID());
            } else {
                // ẨN: thu hồi entity CHỈ phần hình ảnh - buff/dữ liệu giữ nguyên,
                // không unequip, không xóa pet (cơ chế chắc chắn, không phụ thuộc mixin)
                GpPetController.hidePet(p.getUUID());
            }
            // Cập nhật icon/tên/lore NGAY trong GUI đang mở - không cần đóng/mở lại
            container.setItem(6, visibilityButton(newVisible));
            // Thông báo xác nhận
            p.sendSystemMessage(Component.literal(newVisible
                    ? "§a🐾 Đã hiện lại Pet - buff và hiệu ứng vẫn hoạt động bình thường."
                    : "§7🐾 Đã ẩn Pet khỏi tầm nhìn của bạn - buff và hiệu ứng vẫn hoạt động."));
        });

        // ===== Slot "Đang trang bị" ở giữa hàng đầu =====
        if (equipped != null) {
            ItemStack equippedIcon = petIcon(player, equipped, true, true);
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

        // ===== Grid pet sở hữu (phân trang) =====
        int start = safePage * PAGE_SIZE;
        int end = Math.min(totalOwned, start + PAGE_SIZE);
        int slot = 9;
        for (int i = start; i < end; i++) {
            GpPetRegistry.PetDef def = owned.get(i);
            boolean isEquipped = equipped != null && equipped.typeId().equals(def.typeId());
            container.setItem(slot, petIcon(player, def, true, isEquipped));
            final GpPetRegistry.PetDef petDef = def;
            actions.put(slot, (p, button, type) -> {
                if (type == ClickType.PICKUP) {
                    // Mọi click đều qua GUI xác nhận - chống trượt tay
                    openConfirm(p, petDef, isEquipped);
                }
            });
            slot++;
        }
        if (totalOwned == 0) {
            container.setItem(22, GpItems.button(Items.GRAY_DYE, "§7Bạn chưa sở hữu pet nào",
                    "§7Mở §e/gacha§7 để quay Key Pet!"));
        }

        // ===== Hàng điều hướng =====
        // v3.1 NÚT LỌC (slot 47): xoay vòng Tất cả -> Thường -> Trung -> Thượng -> Tất cả;
        // loại đang chọn hiện XANH; thoát GUI mở lại = về Tất cả
        int filter = RARITY_FILTER.getOrDefault(player.getUUID(), 0);
        String[] filterNames = {"§aTẤT CẢ", "§eThường", "§bTrung Bình", "§cThượng Cổ"};
        int next = (filter + 1) % 4;
        List<String> fl = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            fl.add((i == filter ? "§a✔ §l" : "§8• ") + filterNames[i]);
        }
        fl.add(filter == 0 ? "§7Click để lọc sang §eThường"
                : filter == 1 ? "§7Click để lọc sang §bTrung Bình"
                : filter == 2 ? "§7Click để lọc sang §cThượng Cổ"
                : "§7Click để quay về §aTẤT CẢ");
        container.setItem(47, GpItems.button(Items.HOPPER,
                "§b⚑ LỌC: " + filterNames[filter], fl.toArray(String[]::new)));
        actions.put(47, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                RARITY_FILTER.put(p.getUUID(), next);
                open(p, 0, true); // về trang 1 để thấy danh sách mới
            }
        });
        if (safePage > 0) {
            container.setItem(45, GpItems.button(Items.ARROW, "§e◀ Trang trước",
                    "§7Về trang §f" + safePage));
            actions.put(45, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    open(p, safePage - 1, true);
                }
            });
        } else {
            container.setItem(45, GpItems.button(Items.GRAY_DYE, "§8(Đã là trang đầu)"));
        }
        String capLine = GpState.config().maxPerRarity <= 0
                ? "§7Giới hạn mỗi bậc: §aKHÔNG GIỚI HẠN"
                : "§7Bộ sưu tập đầy mỗi bậc: §f" + GpState.config().maxPerRarity;
        container.setItem(49, GpItems.button(Items.PAPER, "§eTrang " + (safePage + 1) + "/" + (maxPage + 1),
                "§7Sở hữu: §f" + totalOwned + "/" + GpPetRegistry.count() + " pet",
                capLine));
        if (safePage < maxPage) {
            container.setItem(51, GpItems.button(Items.ARROW, "§eTrang sau ▶",
                    "§7Tới trang §f" + (safePage + 2)));
            actions.put(51, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    open(p, safePage + 1, true);
                }
            });
        } else {
            container.setItem(51, GpItems.button(Items.GRAY_DYE, "§8(Hết trang)"));
        }
        container.setItem(53, GpItems.button(Items.BARRIER, "§c✖ Đóng"));
        actions.put(53, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                PAGE.remove(p.getUUID());
                p.closeContainer();
            }
        });

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 6, player.getUUID(), actions),
                Component.literal("§6🐾 Pet của tôi")));
    }

    /** Danh sách pet đã sở hữu: đang trang bị lên đầu, rồi theo cấp + tên. */
    private static List<GpPetRegistry.PetDef> ownedSorted(ServerPlayer player) {
        GpPetRegistry.PetDef equipped = GpOwnership.equippedPetDef(player.getUUID());
        int filter = RARITY_FILTER.getOrDefault(player.getUUID(), 0);
        GpPetRarity only = filter == 1 ? GpPetRarity.COMMON
                : filter == 2 ? GpPetRarity.UNCOMMON
                : filter == 3 ? GpPetRarity.RARE : null;
        List<GpPetRegistry.PetDef> out = new ArrayList<>();
        for (GpPetRarity rarity : GpPetRarity.values()) {
            if (only != null && rarity != only) {
                continue;
            }
            for (GpPetRegistry.PetDef def : GpPetRegistry.byRarity(rarity)) {
                if (GpOwnership.ownsType(player.getUUID(), def.coreTypeId())) {
                    out.add(def);
                }
            }
        }
        Comparator<GpPetRegistry.PetDef> byName = Comparator.comparing(GpPetRegistry.PetDef::displayName);
        out.sort((a, b) -> {
            boolean ea = equipped != null && equipped.typeId().equals(a.typeId());
            boolean eb = equipped != null && equipped.typeId().equals(b.typeId());
            if (ea != eb) {
                return ea ? -1 : 1;
            }
            int r = a.rarity().compareTo(b.rarity());
            return r != 0 ? r : byName.compare(a, b);
        });
        return out;
    }

    /**
     * Nút Ẩn/Hiện Pet: đang hiển thị -> nút "Ẩn Pet" (mắt đóng); đang ẩn -> "Hiện Pet"
     * (mắt mở). Ẩn CHỈ ẩn hình - pet vẫn equipped, buff/trang bị giữ nguyên.
     */
    private static ItemStack visibilityButton(boolean visible) {
        return visible
                ? GpItems.button(Items.SPYGLASS, "§cẨn Pet",
                        "§7Ẩn Pet khỏi tầm nhìn của bạn.",
                        "§aBuff và hiệu ứng Pet vẫn hoạt động.")
                : GpItems.button(Items.ENDER_EYE, "§aHiện Pet",
                        "§7Hiển thị lại Pet của bạn.",
                        "§aBuff và hiệu ứng Pet vẫn hoạt động.");
    }

    // ================= GUI xác nhận (chống trượt tay) =================

    private static void openConfirm(ServerPlayer player, GpPetRegistry.PetDef def, boolean currentlyEquipped) {
        SimpleContainer container = new SimpleContainer(27);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 27; i++) {
            container.setItem(i, GpItems.pane());
        }
        container.setItem(11, petIcon(player, def, true, currentlyEquipped));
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
            equipAsync(p, def, currentlyEquipped);
        });
        container.setItem(17, GpItems.button(Items.BARRIER, "§c✖ Huỷ"));
        actions.put(17, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                p.closeContainer();
                open(p, PAGE.getOrDefault(p.getUUID(), 0), true); // giữ bộ lọc khi quay lại
            }
        });

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 3, player.getUUID(), actions),
                Component.literal("§eXác nhận " + (currentlyEquipped ? "tháo" : "trang bị") + " pet")));
    }

    /**
     * Trang bị/tháo pet: ghi DB trên thread DB (không block server thread),
     * hiệu ứng/spawn pet về server thread xong mới mở lại GUI.
     */
    private static void equipAsync(ServerPlayer player, GpPetRegistry.PetDef def, boolean currentlyEquipped) {
        UUID uuid = player.getUUID();
        var db = RankQuestAPI.database();
        if (db == null || !db.isReady()) {
            player.sendSystemMessage(Component.literal("§cHệ thống chưa sẵn sàng, thử lại sau."));
            return;
        }
        db.async("gachapet.equip." + player.getName().getString(), () -> {
            boolean ok = currentlyEquipped
                    ? GpOwnership.deactivatePet(uuid)
                    : GpOwnership.activatePet(uuid, player.getName().getString(), def);
            var server = RankQuestAPI.server();
            Runnable ui = () -> {
                if (player.hasDisconnected()) {
                    return;
                }
                if (ok && currentlyEquipped) {
                    GpPetController.despawn(uuid);
                    // Gỡ đúng buff do pet cấp (không xoá effect từ nguồn khác)
                    GpPetEffect.clear(uuid);
                    player.sendSystemMessage(Component.literal("§7🐾 Đã tháo pet."));
                } else if (ok) {
                    GpPetEffect.announce(player, def);
                    GpPetEffect.apply(player, def);
                    GpPetController.spawn(player, def);
                } else {
                    player.sendSystemMessage(Component.literal(currentlyEquipped
                            ? "§cKhông tháo được." : "§cKhông trang bị được pet."));
                }
                open(player, PAGE.getOrDefault(player.getUUID(), 0), true); // giữ bộ lọc
            };
            if (server != null) {
                server.execute(ui);
            } else {
                ui.run();
            }
        });
    }

    // ================= Icon + lore =================

    private static ItemStack petIcon(ServerPlayer player, GpPetRegistry.PetDef def, boolean owned, boolean equipped) {
        if (!owned) {
            return GpItems.button(Items.GRAY_DYE, "§8???",
                    "§7Chưa sở hữu", "§7Quay Key " + def.rarity().displayName() + " để mở khóa");
        }
        ItemStack stack = mobIconItem(def);
        // v3: tên tuỳ chỉnh (Thẻ đổi tên Pet) theo UUID pet - ưu tiên hơn tên mặc định
        Pet instance = GpOwnership.ownedPetOfType(player.getUUID(), def.coreTypeId());
        String customName = instance == null ? null
                : instance.attributes().get(GpPetRoller.KEY_CUSTOM_NAME);
        String shown = customName != null && !customName.isBlank()
                ? customName + " §8(" + def.label() + "§8)"
                : def.label();
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(
                        (equipped ? "§6⭐ " : "") + shown)
                .withStyle(s -> s.withItalic(false)));
        if (equipped) {
            // Viền enchant = đang trang bị
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        List<String> lore = new ArrayList<>();
        lore.add("§7Bậc: " + def.rarity().color() + def.rarity().displayName());
        lore.add("§7Trạng thái: " + (equipped ? "§6⚡ ĐANG TRANG BỊ" : "§fChưa trang bị"));
        boolean rolled = instance != null && GpPetRoller.isRolled(instance.attributes());
        if (rolled) {
            // v3: chỉ số/buff RIÊNG của con pet này (random 1 lần khi nhận, lưu theo UUID)
            lore.add("§7Nhóm: " + GpPetEffect.groupDisplayName(
                    instance.attributes().getOrDefault(GpPetRoller.KEY_GROUP, "animal")));
        }
        lore.add("");
        if (rolled) {
            addBuffLoreAttrs(instance.attributes(), lore);
        } else {
            addBuffLore(def, lore);
        }
        String equipment = GpPetEquipment.describe(def);
        if (!equipment.isEmpty()) {
            lore.add("§7Trang bị: " + equipment);
        }
        lore.add("");
        if (rolled) {
            addStatLoreAttrs(instance.attributes(), lore);
        } else {
            addStatLore(def, lore);
        }
        lore.add("");
        lore.add(equipped ? "§eClick để THÁO (qua xác nhận)"
                : "§eClick để TRANG BỊ (qua xác nhận)");
        return GpItems.buttonWithLore(stack, lore);
    }

    /** Lore buff potion theo plan (đầy đủ buff trong GUI). */
    public static void addBuffLore(GpPetRegistry.PetDef def, List<String> lore) {
        var buffs = GpBuffPlan.plan(def.attributes(), def.rarity(),
                GpPetEffect.buffMin(def.rarity()), GpPetEffect.buffMax(def.rarity()),
                GpPetEffect.buffAmpMax(def.rarity()));
        if (buffs.isEmpty()) {
            lore.add("§7Buff: §8không có (pet Thường)");
            return;
        }
        StringBuilder line = new StringBuilder("§7Buff: ");
        for (int i = 0; i < buffs.size(); i++) {
            if (i > 0) {
                line.append("§7, ");
            }
            line.append("§e").append(GpPetEffect.vietnameseName(buffs.get(i).effectId()));
            if (buffs.get(i).amplifier() > 0) {
                line.append(" ").append(buffs.get(i).amplifier() + 1);
            }
        }
        lore.add(line.toString());
    }

    /** v3: lore buff theo attribute map của INSTANCE (kết quả random đã lưu theo UUID). */
    public static void addBuffLoreAttrs(java.util.Map<String, String> attrs, List<String> lore) {
        List<String> ids = new ArrayList<>();
        for (String k : attrs.keySet()) {
            if (k.startsWith("buff.")) {
                ids.add(k.substring("buff.".length()));
            }
        }
        if (ids.isEmpty()) {
            lore.add("§7Buff: §8không có");
            return;
        }
        StringBuilder line = new StringBuilder("§7Buff: ");
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) {
                line.append("§7, ");
            }
            int amp = 0;
            try {
                amp = Math.max(0, Math.min(4,
                        Integer.parseInt(attrs.get("buff." + ids.get(i)).trim())));
            } catch (RuntimeException ignored) {
                // sai format -> coi như mức I
            }
            line.append("§e").append(GpPetEffect.vietnameseName(ids.get(i)));
            if (amp > 0) {
                line.append(" ").append(amp + 1);
            }
        }
        lore.add(line.toString());
    }

    /** Lore chỉ số đầy đủ (dùng chung cho GUI + xác nhận). */
    public static void addStatLore(GpPetRegistry.PetDef def, List<String> lore) {
        addStatLoreAttrs(def.attributes(), lore);
    }

    /** v3: lore chỉ số theo attribute map (instance đã random hoặc def legacy). */
    public static void addStatLoreAttrs(java.util.Map<String, String> attrs, List<String> lore) {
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
        // v3: chỉ số random theo instance - áp lên CHỦ NHÂN qua attribute modifier
        double maxHealth = parseDouble(attrs.get(GpPetRoller.STAT_MAX_HEALTH));
        if (maxHealth > 0) {
            lore.add("§7– Máu tối đa: §a+" + trim1(maxHealth) + " ♥");
        }
        double atkDmg = parseDouble(attrs.get(GpPetRoller.STAT_ATTACK_DAMAGE));
        if (atkDmg > 0) {
            lore.add("§7– Sát thương: §c+" + trim1(atkDmg));
        }
        double armor = parseDouble(attrs.get(GpPetRoller.STAT_ARMOR));
        if (armor > 0) {
            lore.add("§7– Giáp: §b+" + trim1(armor));
        }
        double moveSpd = parseDouble(attrs.get(GpPetRoller.STAT_MOVE_SPEED));
        if (moveSpd > 0) {
            lore.add("§7– Tốc độ di chuyển: §b+" + trim1(moveSpd) + "%");
        }
        double atkSpd = parseDouble(attrs.get(GpPetRoller.STAT_ATTACK_SPEED));
        if (atkSpd > 0) {
            lore.add("§7– Tốc độ đánh: §e+" + trim1(atkSpd) + "%");
        }
    }

    /** Làm tròn 1 chữ số thập phân để lore gọn. */
    private static String trim1(double v) {
        return new java.math.BigDecimal(Double.toString(v))
                .setScale(1, java.math.RoundingMode.DOWN)
                .stripTrailingZeros().toPlainString();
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
        // Pet tuỳ chỉnh có thể khai báo icon riêng trong file JSON
        if (def.iconId() != null) {
            try {
                var id = net.minecraft.resources.Identifier.parse(def.iconId().toLowerCase(java.util.Locale.ROOT));
                Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
                if (item != null && item != Items.AIR) {
                    return item;
                }
            } catch (Exception ignored) {
                // icon sai id -> fallback theo mob / PAPER
            }
        }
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
