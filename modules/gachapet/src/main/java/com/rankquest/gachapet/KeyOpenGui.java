package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import com.rankquest.gui.CoreMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * GUI mở Pet Key (chuột phải key): quay trong pool CÙNG BẬC, đã loại pet sở hữu
 * (chống trùng tuyệt đối). Full 20/20 → ô kính xanh "Chúc mừng..." + KHÔNG tiêu Key.
 *
 * <p><b>Luồng an toàn dữ liệu (không mất Key/Pet khi có sự cố):</b></p>
 * <ol>
 *   <li>Kiểm tra đang animation + full pool (không tiêu Key khi full).</li>
 *   <li>Tiêu 1 Key đúng bậc trong túi (server thread).</li>
 *   <li>Trên thread DB: đọc lại pool sở hữu (chống race spam), quay tỷ lệ nhận Pet mới
 *       theo cấp Key (config), chọn pet còn thiếu, tạo pet lưu DB NGAY (transaction).</li>
 *   <li>Quay lại server thread: nếu tạo thất bại → hoàn trả Key; ngược lại chạy
 *       animation 8 rương (thuần hình ảnh) rồi thông báo kết quả.</li>
 * </ol>
 * Phần thưởng đã được lưu DB trước animation → animation bị gián đoạn (disconnect,
 * restart, chết, di chuyển xa) không làm mất phần thưởng và không nhân đôi.
 */
public final class KeyOpenGui {

    private KeyOpenGui() {
    }

    public static void open(ServerPlayer player, GpPetRarity rarity) {
        // Đọc cache bất đồng bộ rồi mới mở GUI (không query DB trên server thread)
        GpOwnership.refreshAsync(player.getUUID(), () -> openNow(player, rarity));
    }

    private static void openNow(ServerPlayer player, GpPetRarity rarity) {
        if (!player.isAlive() || player.hasDisconnected()) {
            return;
        }
        SimpleContainer container = new SimpleContainer(27);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 27; i++) {
            container.setItem(i, GpItems.pane());
        }

        int owned = GpOwnership.countByRarity(player.getUUID(), rarity);
        int total = GpPetRegistry.byRarity(rarity).size();
        boolean full = owned >= GpOwnership.rarityCapGacha(rarity);

        if (full) {
            // Full pool: cả 9 ô giữa là kính xanh + thông điệp
            for (int i = 9; i <= 17; i++) {
                container.setItem(i, GpItems.greenPane());
            }
            container.setItem(13, GpItems.button(Items.LIME_STAINED_GLASS,
                    "§a✔ Chúc mừng bạn đã sở hữu toàn bộ pet bậc " + rarity.displayName() + "!",
                    "§7Sở hữu: §f" + owned + "/" + total,
                    "§7Mở Key sẽ §ckhông tiêu Key§7 và không nhận được pet mới."));
            container.setItem(26, GpItems.button(Items.BARRIER, "§c✖ Đóng"));
            actions.put(26, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    p.closeContainer();
                }
            });
        } else {
            GpConfig cfg = GpState.config();
            container.setItem(4, GpItems.button(Items.NETHER_STAR,
                    "§e🔑 Quay Pet " + rarity.color() + rarity.displayName(),
                    "§7Sở hữu: §f" + owned + "/" + total + " §7bậc này",
                    "§7Pet đã có sẽ bị §cloại khỏi pool§7 (không trùng)",
                    String.format("§7Tỷ lệ nhận Pet mới: §e%.0f%%", GachaEngine.petSuccessPercent(cfg, rarity))));
            container.setItem(11, GpItems.button(Items.AMETHYST_SHARD, "§d✨ BẮT ĐẦU QUAY",
                    "§7Kết quả có thể là:",
                    "§7– §aPet mới §7(mở khóa vào /pet)",
                    "§7– §fItem linh tinh",
                    "§7– §cRỗng"));
            actions.put(11, (p, button, type) -> {
                if (type == ClickType.PICKUP) {
                    rollDirect(p, rarity);
                }
            });
            container.setItem(15, GpItems.button(Items.BARRIER, "§c✖ Đóng"));
            actions.put(15, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    p.closeContainer();
                }
            });
        }

        // Gộp key (cả nhánh full pool - gộp xong để dành sau)
        int looseKeys = countLooseKeys(player, rarity);
        container.setItem(20, GpItems.button(Items.BUNDLE,
                "§e🧩 GỘP KEY THÀNH 1 SET",
                "§7Gộp TOÀN BỘ Key " + rarity.color() + rarity.displayName()
                        + " §7trong túi (§f" + looseKeys + " key§7)",
                "§7thành §f1 Key Set§7 - mở lần nào cũng §f1 key§7,",
                "§7kết quả vẫn §frandom như thường§7.",
                "§8Shift + chuột phải Key Set = mở toàn bộ set"));
        actions.put(20, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                mergeKeys(p, rarity);
            }
        });

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 3, player.getUUID(), actions),
                Component.literal("§e🔑 Quay Pet " + rarity.displayName())));
    }

    // ================= Key Set: gộp + mở =================

    private static int countLooseKeys(ServerPlayer player, GpPetRarity rarity) {
        var inventory = player.getInventory();
        int n = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (GpItems.isPetKey(stack) && GpItems.keyRarity(stack) == rarity) {
                n += stack.getCount();
            }
        }
        return n;
    }

    /** Gộp toàn bộ key cùng bậc trong túi (+ Key Set cùng bậc sẵn có) thành 1 Key Set.
     *  Chỉ gộp khi có >= 2 key - không bao giờ mất key khi gộp thất bại. */
    public static void mergeKeys(ServerPlayer player, GpPetRarity rarity) {
        var inventory = player.getInventory();
        int loose = 0;
        int fromSets = 0;
        List<Integer> setSlots = new java.util.ArrayList<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (GpItems.isPetKey(stack) && GpItems.keyRarity(stack) == rarity) {
                loose += stack.getCount();
            } else if (GpItems.isKeySet(stack) && GpItems.keySetRarity(stack) == rarity) {
                fromSets += GpItems.keySetCount(stack);
                setSlots.add(i);
            }
        }
        int total = loose + fromSets;
        if (total < 2) {
            player.sendSystemMessage(Component.literal("§cCần ít nhất §e2 Key§c cùng bậc trong túi để gộp (hiện có §f"
                    + total + "§c)."));
            return;
        }
        // ĐÃ hợp lệ - mới xoá thật (không mất key khi thất bại)
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (GpItems.isPetKey(stack) && GpItems.keyRarity(stack) == rarity) {
                stack.setCount(0);
            }
        }
        for (int slot : setSlots) {
            inventory.getItem(slot).setCount(0);
        }
        ItemStack set = GpItems.petKeySet(rarity, total);
        if (!inventory.add(set)) {
            player.drop(set, false);
        }
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.MASTER, 0.5f, 1.6f);
        player.sendSystemMessage(Component.literal("§a🧩 Đã gộp §e" + total + " Key " + rarity.displayName()
                + "§a thành §f1 Key Set§a (mở lần nào = 1 key, random như thường)."));
        if (player.containerMenu != null) {
            open(player, rarity); // mở lại GUI cập nhật số key
        }
    }

    /** Mở Key Set: openAll=false mở 1 key; true mở TOÀN BỘ (tổng hợp kết quả).
     *  Mỗi lần mở tiêu ĐÚNG 1 key, kết quả random đúng engine cũ - không nhân bản. */
    public static void rollSet(ServerPlayer player, ItemStack setStack, boolean openAll) {
        if (!GpItems.isKeySet(setStack)) {
            return;
        }
        GpPetRarity rarity = GpItems.keySetRarity(setStack);
        if (rarity == null) {
            return;
        }
        UUID uuid = player.getUUID();
        if (GpChestAnimation.isPlaying(uuid)) {
            player.sendSystemMessage(Component.literal("§cĐang quay, chờ xong nhé!"));
            return;
        }
        GpConfig cfg = GpState.config();
        if (GpOwnership.isFullPool(uuid, rarity)) {
            player.sendSystemMessage(Component.literal("§eBạn đã sở hữu đủ pet bậc " + rarity.displayName()
                    + "§e - không tiêu Key. Không thể nhận pet trùng!"));
            return;
        }
        int times = openAll ? GpItems.keySetCount(setStack) : 1;
        if (times <= 0) {
            return;
        }
        // Tiêu key TRƯỚC (chống nhân bản); bỏ qua giữa chừng sẽ hoàn lại vào set
        int remaining = GpItems.keySetCount(setStack);
        for (int i = 0; i < times; i++) {
            GpItems.keySetConsumeOne(setStack);
        }
        GpChestAnimation.markPlaying(uuid);
        player.closeContainer();
        String playerName = player.getName().getString();
        var db = RankQuestAPI.database();
        if (db == null || !db.isReady()) {
            GpChestAnimation.clearPlaying(uuid);
            // hoàn lại nguyên set đã tiêu
            ItemStack back = GpItems.petKeySet(rarity, times);
            if (!player.getInventory().add(back)) {
                player.drop(back, false);
            }
            player.sendSystemMessage(Component.literal("§cHệ thống chưa sẵn sàng - đã hoàn lại Key."));
            return;
        }
        final int fTimes = times;
        final int fBeforeCount = remaining;
        db.async("gachapet.openkeyset." + playerName, () -> {
            boolean[] anySaved = { false };
            try {
                var pets = RankQuestAPI.pets();
                Set<String> owned = new java.util.HashSet<>();
                for (Pet pet : pets.getPlayerPets(uuid)) {
                    owned.add(pet.typeId());
                }
                GpOwnership.refresh(uuid);
                List<GpPetRegistry.PetDef> pool = GpPetRegistry.byRarityGacha(rarity);
                List<GpPetRegistry.PetDef> wonPets = new java.util.ArrayList<>();
                Map<String, Integer> fillerCounts = new java.util.LinkedHashMap<>();
                int empties = 0;
                int skipped = 0; // full pool giữa chừng -> hoàn key
                String firstCreatedPetId = null;
                for (int i = 0; i < fTimes; i++) {
                    int cap = GpOwnership.rarityCapGacha(rarity);
                    boolean poolFullNow = cap > 0 && countOwnedIn(owned, rarity) >= cap;
                    if (poolFullNow) {
                        skipped++;
                        continue;
                    }
                    GpPetRegistry.PetDef won = null;
                    if (GachaEngine.rollPetSuccess(cfg, rarity)) {
                        won = GpPetRegistry.pickMissingPetWeighted(pool, owned,
                                cfg.groupAnimal.gachaWeight, cfg.groupMonster.gachaWeight,
                                cfg.groupBoss.gachaWeight);
                    }
                    if (won != null) {
                        Pet created = GpPetGrants.grantRolledPet(uuid, playerName, won);
                        if (created != null) {
                            anySaved[0] = true;
                            owned.add(won.typeId());
                            wonPets.add(won);
                            if (firstCreatedPetId == null) {
                                firstCreatedPetId = created.petId();
                                if (pets.getActivePet(uuid).isEmpty()
                                        && pets.setActivePet(uuid, created.petId())) {
                                    pets.updatePetData(uuid, created.petId(), GpOwnership.EQUIP_FLAG, "1");
                                }
                            }
                            continue; // pet đã lưu - key của lượt này đã tiêu chính đáng
                        }
                        // grant thất bại (đầy giới hạn Core) -> hoàn key lượt này
                        skipped++;
                        continue;
                    }
                    // Trượt pet: 50% nhận item linh tinh
                    if (!cfg.fillerItems.isEmpty()
                            && java.util.concurrent.ThreadLocalRandom.current().nextBoolean()) {
                        GachaEngine.Roll filler = GachaEngine.rollFiller(cfg);
                        if (filler.oreItem() != null) {
                            fillerCounts.merge(filler.oreItem(), 1, Integer::sum);
                            continue;
                        }
                    }
                    empties++;
                }
                final List<GpPetRegistry.PetDef> fWon = List.copyOf(wonPets);
                final Map<String, Integer> fFillers = Map.copyOf(fillerCounts);
                final int fEmpty = empties;
                final int fSkip = skipped;
                final String fFirstCreated = firstCreatedPetId;
                var server = RankQuestAPI.server();
                Runnable ui = () -> {
                    try {
                        ServerPlayer p = server == null ? null
                                : server.getPlayerList().getPlayer(uuid);
                        if (p == null) {
                            GpChestAnimation.clearPlaying(uuid);
                            return;
                        }
                        // Hoàn key của lượt bị bỏ qua (đủ pool / grant fail)
                        if (fSkip > 0) {
                            boolean refunded = false;
                            var inv = p.getInventory();
                            for (int i = 0; i < inv.getContainerSize() && !refunded; i++) {
                                ItemStack s = inv.getItem(i);
                                if (GpItems.isKeySet(s) && GpItems.keySetRarity(s) == rarity) {
                                    var data = s.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
                                    if (data != null) {
                                        var tag = data.copyTag();
                                        tag.putInt(GpItems.TAG_SET_COUNT,
                                                tag.getInt(GpItems.TAG_SET_COUNT).orElse(0) + fSkip);
                                        s.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                                                CustomData.of(tag));
                                        if (s.getCount() == 0) {
                                            s.setCount(1);
                                        }
                                        refunded = true;
                                    }
                                }
                            }
                            if (!refunded) {
                                ItemStack back = GpItems.petKeySet(rarity, fSkip);
                                if (!inv.add(back)) {
                                    p.drop(back, false);
                                }
                            }
                        }
                        ItemStack icon = !fWon.isEmpty() ? petIconItem(fWon.get(0))
                                : (!fFillers.isEmpty()
                                        ? itemIconOf(fFillers.keySet().iterator().next())
                                        : new ItemStack(Items.BARRIER));
                        GpChestAnimation.play(p, chestKindOf(rarity), icon, () -> {
                            GpChestAnimation.clearPlaying(uuid);
                            p.sendSystemMessage(Component.literal("§6§l✦ KẾT QUẢ MỞ §e" + (fTimes - fSkip)
                                    + " KEY §6§l(" + rarity.displayName() + ") ✦"));
                            if (!fWon.isEmpty()) {
                                Map<String, Integer> byLabel = new java.util.LinkedHashMap<>();
                                for (GpPetRegistry.PetDef d : fWon) {
                                    byLabel.merge(d.label(), 1, Integer::sum);
                                }
                                for (var e : byLabel.entrySet()) {
                                    p.sendSystemMessage(Component.literal("§a🎉 " + e.getKey()
                                            + (e.getValue() > 1 ? " §a×" + e.getValue() : "")));
                                }
                                if (GpOwnership.activePetCached(uuid).map(Pet::petId)
                                        .map(id -> fWon.stream().anyMatch(d -> d.typeId().equals(id)))
                                        .orElse(false)) {
                                    GpPetController.spawn(p, fWon.get(0));
                                }
                            }
                            int fillerRolls = 0;
                            for (var e : fFillers.entrySet()) {
                                for (int i = 0; i < e.getValue(); i++) {
                                    giveOrDefer(uuid, e.getKey(), cfg.fillerMinCount);
                                    fillerRolls++;
                                }
                            }
                            if (fillerRolls > 0) {
                                p.sendSystemMessage(Component.literal("§7Hụt pet - nhận item linh tinh: §f"
                                        + fillerRolls + " lượt"));
                            }
                            if (fEmpty > 0) {
                                p.sendSystemMessage(Component.literal("§7Rỗng: §f" + fEmpty + " lượt"));
                            }
                            if (fSkip > 0) {
                                p.sendSystemMessage(Component.literal("§eBỏ qua " + fSkip
                                        + " lượt (đủ pool) - đã hoàn lại Key."));
                            }
                            if (fWon.isEmpty() && fFillers.isEmpty() && fEmpty == 0 && fSkip == fTimes) {
                                p.sendSystemMessage(Component.literal("§cKhông mở được lượt nào."));
                            }
                        });
                    } catch (RuntimeException e) {
                        GpChestAnimation.clearPlaying(uuid);
                        GachaPet.LOGGER.error("[GachaPet] rollSet ui lỗi: {}", e.toString(), e);
                    }
                };
                if (server != null) {
                    server.execute(ui);
                } else {
                    GpChestAnimation.clearPlaying(uuid);
                }
            } catch (Throwable t) {
                GpChestAnimation.clearPlaying(uuid);
                GachaPet.LOGGER.error("[GachaPet] rollSet lỗi: {}", t.toString(), t);
            }
        });
    }

    /** Quay 1 lần bằng key: kết quả chốt + lưu DB TRƯỚC, animation chỉ là hình ảnh.
     *  PUBLIC - chuột phải key quay luôn (không cần mở GUI). */
    public static void rollDirect(ServerPlayer player, GpPetRarity rarity) {
        UUID uuid = player.getUUID();
        if (GpChestAnimation.isPlaying(uuid)) {
            player.sendSystemMessage(Component.literal("§cĐang quay, chờ xong nhé! (tự mở sau §e"
                    + (GpChestAnimation.lockRemainingMs(uuid) / 1000 + 1) + "s§c nếu kẹt)"));
            return;
        }
        GpConfig cfg = GpState.config();
        // Full pool -> KHÔNG tiêu Key (bảo vệ người chơi, kiểm tra lại tại thời điểm quay)
        if (GpOwnership.isFullPool(uuid, rarity)) {
            player.sendSystemMessage(Component.literal(
                    "§eBạn đã sở hữu đủ " + GpOwnership.rarityCapGacha(rarity)
                            + " pet bậc " + rarity.displayName()
                            + "§e - Key không bị tiêu. Không thể nhận pet trùng!"));
            return;
        }
        // 1. Tiêu 1 key đúng bậc (trước khi random - chống nhân bản kết quả)
        if (!consumeKey(player, rarity)) {
            player.sendSystemMessage(Component.literal("§cBạn không có Key Pet bậc này!"));
            return;
        }
        GpChestAnimation.markPlaying(uuid);
        player.closeContainer();
        String playerName = player.getName().getString();
        var db = RankQuestAPI.database();
        if (db == null || !db.isReady()) {
            GpChestAnimation.clearPlaying(uuid);
            refundKey(player, rarity);
            player.sendSystemMessage(Component.literal("§cHệ thống chưa sẵn sàng - đã hoàn lại Key."));
            return;
        }
        db.async("gachapet.openkey." + playerName, () -> {
            // v3 BUG GUARD (sửa "kẹt Đang quay"): mọi exception trong luồng quay đều phải
            // mở khoá cờ + hoàn Key khi cần. Trước đây exception làm cờ kẹt vĩnh viễn ->
            // lần quay sau luôn báo "bạn đang quay". petSaved chống hoàn Key khi pet
            // ĐÃ lưu thành công (không nhân đôi/không mất thưởng).
            boolean[] petSaved = { false };
            try {
            // ---- Thread DB: đọc lại pool sở hữu FRESH (chống race spam) + chốt kết quả ----
            var pets = RankQuestAPI.pets();
            Set<String> owned = new java.util.HashSet<>();
            for (Pet pet : pets.getPlayerPets(uuid)) {
                owned.add(pet.typeId());
            }
            GpOwnership.refresh(uuid); // cập nhật cache từ dữ liệu vừa đọc

            GpPetRegistry.PetDef won = null;
            // Pool gacha = pet ĐƯỢC PHÉP gacha của bậc (không còn trần cứng 20/rarity);
            // trọng số theo nhóm: animal > monster > boss (boss hiếm hơn đáng kể).
            List<GpPetRegistry.PetDef> pool = GpPetRegistry.byRarityGacha(rarity);
            boolean poolFullNow = countOwnedIn(owned, rarity) >= GpOwnership.rarityCapGacha(rarity);
            String fillerId = null;
            boolean successRoll = GachaEngine.rollPetSuccess(cfg, rarity);
            if (!poolFullNow && successRoll) {
                won = GpPetRegistry.pickMissingPetWeighted(pool, owned,
                        cfg.groupAnimal.gachaWeight, cfg.groupMonster.gachaWeight,
                        cfg.groupBoss.gachaWeight);
            }
            if (won == null) {
                // Trượt pet: có thể nhận item linh tinh (không quá giá trị)
                if (!cfg.fillerItems.isEmpty()
                        && java.util.concurrent.ThreadLocalRandom.current().nextBoolean()) {
                    GachaEngine.Roll filler = GachaEngine.rollFiller(cfg);
                    if (filler.oreItem() != null) {
                        fillerId = filler.oreItem();
                    }
                }
            }
            String createdPetId = null;
            if (won != null) {
                // Lưu transaction NGAY trên thread DB - animation sau đó chỉ là hình ảnh.
                // Random chỉ số + buff chạy TRONG cùng transaction tạo pet (một lần duy nhất).
                Pet created = GpPetGrants.grantRolledPet(uuid, playerName, won);
                if (created != null) {
                    createdPetId = created.petId();
                    petSaved[0] = true;
                    // Pet đầu tiên (chưa có pet active) -> trang bị luôn
                    if (pets.getActivePet(uuid).isEmpty()) {
                        if (pets.setActivePet(uuid, createdPetId)) {
                            pets.updatePetData(uuid, createdPetId, GpOwnership.EQUIP_FLAG, "1");
                        }
                    }
                    GpOwnership.refresh(uuid);
                }
            }
            final GpPetRegistry.PetDef fWon = won;
            final String fFiller = fillerId;
            final String fCreatedPetId = createdPetId;
            final boolean fPoolFull = poolFullNow;
            // ---- Quay lại server thread: hoàn Key nếu lỗi, chạy animation ----
            var server = RankQuestAPI.server();
            Runnable ui = () -> {
                try {
                ServerPlayer p = server == null ? null
                        : server.getPlayerList().getPlayer(uuid);
                if (p == null) {
                    // Người chơi đã thoát: pet (nếu trúng) đã lưu DB an toàn, không cần hoàn Key
                    GpChestAnimation.clearPlaying(uuid);
                    return;
                }
                if (fWon != null && fCreatedPetId == null) {
                    // Tạo pet thất bại (đầy giới hạn Core...) -> hoàn trả Key, không mất gì.
                    // v3: nói rõ NGUYÊN NHÂN + cách sửa (max_pets_per_player trong pets.json).
                    refundKey(p, rarity);
                    GpChestAnimation.clearPlaying(uuid);
                    p.sendSystemMessage(Component.literal(
                            "§cKhông thể nhận pet mới - bạn đã đạt giới hạn số pet của Core."));
                    p.sendSystemMessage(Component.literal(
                            "§7Key đã được hoàn lại. Admin sửa §fconfig/rankquest/pets.json§7:"
                                    + " §e\"max_pets_per_player\": 0§7 (không giới hạn) rồi restart."));
                    return;
                }
                ItemStack icon = fWon != null ? petIconItem(fWon)
                        : (fFiller != null ? itemIconOf(fFiller)
                        : new ItemStack(Items.BARRIER));
                GpChestAnimation.play(p, chestKindOf(rarity), icon, () -> {
                    GpChestAnimation.clearPlaying(uuid);
                    if (fWon != null) {
                        boolean activated = fCreatedPetId != null
                                && GpOwnership.activePetCached(uuid).map(Pet::petId)
                                .map(fCreatedPetId::equals).orElse(false);
                        p.sendSystemMessage(Component.literal(
                                "§a🎉 CHÚC MỪNG! Bạn mở khóa " + fWon.label() + "§a!"));
                        if (activated) {
                            GpPetEffect.announce(p, fWon);
                            GpPetEffect.apply(p, fWon);
                            GpPetController.spawn(p, fWon);
                        } else {
                            p.sendSystemMessage(Component.literal(
                                    "§7Đã lưu vào §f/pet §7- chuột phải để trang bị."));
                        }
                    } else if (fPoolFull) {
                        p.sendSystemMessage(Component.literal(
                                "§eBạn đã sở hữu đủ pet bậc này - không thể nhận pet trùng."));
                    } else if (fFiller != null) {
                        // v3: player đang chết/respawn thì giữ item lại trao sau (không mất)
                        giveOrDefer(uuid, fFiller, cfg.fillerMinCount);
                        p.sendSystemMessage(Component.literal("§7Hụt pet - nhận vài item linh tinh."));
                    } else {
                        p.sendSystemMessage(Component.literal("§cHụt rồi! Chúc may mắn lần sau."));
                    }
                });
                } catch (Throwable t) {
                    // Lỗi trong lúc hiển thị kết quả: mở khoá, thưởng đã lưu DB an toàn
                    GachaPet.LOGGER.error("[GachaPet] loi hien thi ket qua gacha: {}", t.toString(), t);
                    GpChestAnimation.clearPlaying(uuid);
                }
            };
            if (server != null) {
                server.execute(ui);
            } else {
                ui.run();
            }
            } catch (Throwable t) {
                GachaPet.LOGGER.error("[GachaPet] loi luong quay gacha - ket thuc an toan: {}",
                        t.toString(), t);
                var server = RankQuestAPI.server();
                Runnable safety = () -> {
                    GpChestAnimation.clearPlaying(uuid);
                    ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(uuid);
                    if (p != null) {
                        if (!petSaved[0]) {
                            // Pet chưa tạo -> hoàn Key, không mất gì
                            refundKey(p, rarity);
                            p.sendSystemMessage(Component.literal(
                                    "§cCó lỗi khi quay - đã hoàn lại Key. Vui lòng thử lại."));
                        } else {
                            // Pet đã lưu DB an toàn - chỉ hiển thị lỗi, KHÔNG hoàn Key (tránh nhân đôi)
                            p.sendSystemMessage(Component.literal(
                                    "§eCó lỗi khi hiển thị - phần thưởng đã lưu an toàn, xem /pet."));
                        }
                    }
                };
                if (server != null) {
                    server.execute(safety);
                } else {
                    safety.run();
                }
            }
        });
    }

    private static int countOwnedIn(Set<String> ownedCoreTypeIds, GpPetRarity rarity) {
        int count = 0;
        for (GpPetRegistry.PetDef def : GpPetRegistry.byRarityGacha(rarity)) {
            if (ownedCoreTypeIds.contains(def.coreTypeId())) {
                count++;
            }
        }
        return count;
    }

    /** Loại rương hiển thị theo cấp Key: Thường=Chest, Trung Bình=Shulker, Thượng Cổ=Ender. */
    private static GpChestAnimation.ChestKind chestKindOf(GpPetRarity rarity) {
        return switch (rarity) {
            case UNCOMMON -> GpChestAnimation.ChestKind.SHULKER;
            case RARE -> GpChestAnimation.ChestKind.ENDER;
            default -> GpChestAnimation.ChestKind.CHEST;
        };
    }

    /** Hoàn trả 1 Key đúng bậc (khi không thể sử dụng - không làm mất tài sản người chơi). */
    private static void refundKey(ServerPlayer player, GpPetRarity rarity) {
        ItemStack key = GpItems.petKey(rarity);
        if (!player.getInventory().add(key)) {
            player.drop(key, false);
        }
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

    /**
     * v3: trao item ngay nếu player còn sống; nếu đang chết/respawn/offline thì đăng ký
     * trao SAU (respawn/join) - chết đúng lúc nhận quà không còn mất item.
     */
    private static void giveOrDefer(java.util.UUID playerId, String itemId, int count) {
        ServerPlayer now = GpChestAnimation.onlineAlive(playerId);
        if (now != null) {
            giveItem(now, itemId, count);
            return;
        }
        GpChestAnimation.registerPendingDelivery(playerId, () -> {
            ServerPlayer q = GpChestAnimation.onlineAlive(playerId);
            if (q == null) {
                return false;
            }
            giveItem(q, itemId, count);
            q.sendSystemMessage(Component.literal(
                    "§aPhần thưởng gacha đã được trao sau khi bạn hồi sinh."));
            return true;
        });
    }

    private static void giveItem(ServerPlayer player, String itemId, int count) {
        try {
            var id = net.minecraft.resources.Identifier.parse(itemId);
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
            ItemStack stack = new ItemStack(item, Math.max(1, count));
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
        } catch (Exception ignored) {
        }
    }
}
