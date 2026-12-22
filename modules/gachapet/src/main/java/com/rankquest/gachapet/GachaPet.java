package com.rankquest.gachapet;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.module.ModuleDescriptor;
import com.rankquest.api.pet.Pet;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

import java.util.List;
import java.util.Set;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Entrypoint module rankquest-gachapet. */
public final class GachaPet implements ModInitializer {

    public static final String MOD_ID = "rankquest-gachapet";
    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    @Override
    public void onInitialize() {
        // 1. Tick: pet đi theo + giữ buff (mỗi 10 ticks Controller tự phân kỳ)
        ServerTickEvents.END_SERVER_TICK.register(GachaPet::tick);

        // 2. Chuột phải Pet Key / Thẻ Point; chuột phải lên PET để cưỡi/xuống
        UseItemCallback.EVENT.register(GachaPet::onUseItem);
        GpNameCard.register(); // v3: Thẻ đổi tên Pet - bắt tên nhập qua chat
        net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.register(
                (player, world, hand, entity, hitResult) -> {
                    if (world.isClientSide() || !(player instanceof ServerPlayer sp)) {
                        return net.minecraft.world.InteractionResult.PASS;
                    }
                    // v3.1: resolve hitbox nhiều phần (rồng ender) -> thân rồng trước khi xử lý
                    net.minecraft.world.entity.Mob mob = GpPetController.resolveMob(entity);
                    if (mob == null) {
                        return net.minecraft.world.InteractionResult.PASS;
                    }
                    // v3: Thẻ đổi tên (Shift + chuột phải lên pet của mình) xử lý TRƯỚC cưỡi
                    if (GpNameCard.handleEntityClick(sp, mob, hand)) {
                        return net.minecraft.world.InteractionResult.SUCCESS;
                    }
                    return GpPetController.handleRideClick(sp, mob, hand)
                            ? net.minecraft.world.InteractionResult.SUCCESS
                            : net.minecraft.world.InteractionResult.PASS;
                });

        // 3. Đồng bộ khi join / quit / đổi dimension / respawn
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            // Nạp trạng thái Ẩn/Hiện ĐÃ LƯU TRƯỚC (theo UUID) để pet không chớp mắt
            GpVisibilitySettings.loadAsync(handler.player.getUUID(), () -> {
                if (handler.player.hasDisconnected()) {
                    return;
                }
                GpPetEffect.sync(handler.player);
                // Sau relog: đọc cache pet bat dong bo roi sinh lai pet đang trang bị
                // (sửa bug "buff còn nhưng không thấy pet" sau khi đăng nhập lại)
                GpOwnership.refreshAsync(handler.player.getUUID(), () -> {
                    if (handler.player.hasDisconnected()) {
                        return;
                    }
                    // Không sinh pet nếu chủ đang bật Ẩn Pet (trạng thái lưu theo UUID)
                    if (!GpVisibilitySettings.isVisible(handler.player.getUUID())) {
                        return;
                    }
                    GpPetRegistry.PetDef def = GpOwnership.equippedPetDef(handler.player.getUUID());
                    if (def != null) {
                        GpPetController.spawn(handler.player, def);
                    }
                });
            });
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            // v3.1 tự chữa: xoá pending nhập tên thẻ (nếu đang có) — không nuốt chat khi relog
            GpNameCard.clearPending(handler.player.getUUID());
            GpPetController.despawn(handler.player.getUUID());
            // Dọn trạng thái spin giữa chừng - tránh chặn lượt quay sau khi relog
            GpChestAnimation.clearPlaying(handler.player.getUUID());
            // TRAO THƯỞNG đang chờ (nếu disconnect giữa animation - không mất thưởng).
            // v3: nếu chưa trao được (player đang chết) -> GIỮ LẠI, trao khi join/respawn sau.
            GpChestAnimation.firePendingDelivery(handler.player.getUUID());
            // Dọn sổ buff pet + cache sở hữu + cache hiển thị (relog sẽ nap lai bat dong bo)
            GpBuffManager.forget(handler.player.getUUID());
            GpOwnership.forget(handler.player.getUUID());
            GpVisibilitySettings.forget(handler.player.getUUID());
        });
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, from, to) ->
                GpPetEffect.sync(player));
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register(
                (oldPlayer, newPlayer, alive) -> {
                    GpPetEffect.sync(newPlayer);
                    // v3 FIX "chết cùng lúc nhận quà": entity MỚI sau respawn - trao lại
                    // phần thưởng đang chờ (nếu trước đó trả false do player đang chết)
                    GpChestAnimation.firePendingDelivery(newPlayer.getUUID());
                });
        // v3: join lại cũng thử trao phần thưởng đang chờ (disconnect khi đang chết)
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                GpChestAnimation.firePendingDelivery(handler.player.getUUID()));

        // 4. Server ready: nạp config, đăng ký pet types + TaxModifierProvider
        ServerLifecycleEvents.SERVER_STARTED.register(GachaPet::bootstrap);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            GpPetController.clearAll();
            GpChestAnimation.clearAll();
            GpBuffManager.clearAll();
        });

        // 5. Lệnh
        registerCommands();
        LOGGER.info("[GachaPet] onInitialize xong.");
    }

    private static void bootstrap(MinecraftServer server) {
        try {
            // Dọn entity animation sót lại nếu server từng restart giữa lúc mở rương
            try {
                java.util.List<net.minecraft.server.level.ServerLevel> levels = new java.util.ArrayList<>();
                server.getAllLevels().forEach(levels::add);
                GpChestAnimation.sweepLeftovers(levels.toArray(new net.minecraft.server.level.ServerLevel[0]));
            } catch (Throwable ignored) {
                // không bao giờ chặn khởi động vì dọn dẹp
            }
            // Đăng ký migration bảng cài đặt Ẩn/Hiện Pet (theo UUID, append-only)
            GpVisibilitySettings.registerMigrations();
            GpState.set(GpConfig.load());
            // v3: đăng ký reset config (/rq reset gachapet) - chỉ config, không đụng dữ liệu
            com.rankquest.config.ConfigResetRegistry.register("gachapet", "Gacha Pet (giá rương, tỷ lệ, buff...)",
                    "/rankquest/gachapet.json",
                    () -> net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                            .resolve("rankquest/gachapet.json"),
                    () -> GpState.set(GpConfig.reload()));
            // Pet tuỳ chỉnh từ file JSON của admin (config/rankquest/pets.json + pets/*.json)
            GpPetFileLoader.loadDefaultLayout(
                    net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("rankquest"));
            // v3: pet tự sinh từ MỌI entity hợp lệ trong registry (động vật, dân làng,
            // quái, boss) - không ghi đè pet mặc định/admin, không xoá pet người chơi
            GpAutoPets.rebuild();
            GpPetRegistry.registerToCore();
            if (RankQuestAPI.isServiceReady() && RankQuestAPI.taxManager() != null) {
                RankQuestAPI.taxManager().modifiers().registerProvider(new GpTaxModifierProvider());
                LOGGER.info("[GachaPet] đã đăng ký TaxModifierProvider '{}'.",
                        GpTaxModifierProvider.PROVIDER_ID);
            }
            try {
                RankQuestAPI.modules().register(ModuleDescriptor.builder(MOD_ID, "1.1.0")
                        .requires("rankquest-core")
                        .build());
            } catch (RuntimeException ignored) {
                // đã đăng ký (reload)
            }
            LOGGER.info("[GachaPet] sẵn sàng: {} pet ({} mặc định + {} tuỳ chỉnh từ file JSON), "
                            + "rương 1/2/3 = {}/{}/{} Point.",
                    GpPetRegistry.count(),
                    GpPetRegistry.builtinCount(),
                    GpPetRegistry.count() - GpPetRegistry.builtinCount(),
                    GpState.config().chest1Price,
                    GpState.config().chest2Price,
                    GpState.config().chest3Price);
        } catch (Throwable t) {
            LOGGER.error("[GachaPet] bootstrap lỗi: {}", t.toString(), t);
        }
    }

    private static void tick(MinecraftServer server) {
        GpPetController.tick(server);
    }

    /** Chuột phải: Pet Key -> GUI quay; Thẻ Point -> cộng Point (trừ thuế TNCN). */
    private static InteractionResult onUseItem(net.minecraft.world.entity.player.Player entity,
                                               net.minecraft.world.level.Level level,
                                               InteractionHand hand) {
        if (!(entity instanceof ServerPlayer player) || level.isClientSide()) {
            return InteractionResult.PASS;
        }
        ItemStack stack = player.getItemInHand(hand);
        // v3: Thẻ đổi tên Pet - chuột phải để nhập tên (chưa tiêu thẻ)
        if (GpItems.isPetNameCard(stack)) {
            GpNameCard.handleUse(player, hand);
            return InteractionResult.SUCCESS;
        }
        if (GpItems.isKeySet(stack)) {
            player.closeContainer();
            if (player.isShiftKeyDown()) {
                // Shift + chuột phải: mở TOÀN BỘ key trong set (tổng hợp kết quả)
                KeyOpenGui.rollSet(player, stack, true);
            } else {
                // Chuột phải: mở 1 key trong set (random như thường)
                KeyOpenGui.rollSet(player, stack, false);
            }
            return InteractionResult.SUCCESS;
        }
        if (GpItems.isPetKey(stack)) {
            GpPetRarity rarity = GpItems.keyRarity(stack);
            if (rarity == null) {
                rarity = GpPetRarity.COMMON;
            }
            player.closeContainer();
            if (player.isShiftKeyDown()) {
                // Shift + chuột phải: mở GUI quay (xem tỷ lệ, sở hữu...)
                KeyOpenGui.open(player, rarity);
            } else {
                // Chuột phải: QUAY LUÔN (yêu cầu mới - không cần mở GUI)
                KeyOpenGui.rollDirect(player, rarity);
            }
            return InteractionResult.SUCCESS;
        }
        if (GpItems.isPointCard(stack)) {
            long points = GpItems.cardPoints(stack);
            if (points > 0) {
                long tax = GachaEngine.pointCardTax(GpState.config(), points);
                long net = points - tax;
                var wallet = com.rankquest.api.economy.AccountRef.playerWallet(
                        player.getName().getString());
                var request = com.rankquest.api.economy.TransactionRequest.builder()
                        .from(com.rankquest.api.economy.AccountRef.serverTreasury())
                        .to(wallet)
                        .amount(java.math.BigDecimal.valueOf(net))
                        .type(com.rankquest.api.economy.TransactionType.REWARD)
                        .taxCategory("none")
                        .reason("gacha-point-card")
                        .idempotencyKey("gp-card:" + stack.hashCode() + ":" + System.nanoTime())
                        .actor(player.getName().getString())
                        .meta("module", "gachapet")
                        .meta("tax", Long.toString(tax))
                        .build();
                RankQuestAPI.transactions().executeAsync(request, result -> {
                    if (result.ok()) {
                        stack.shrink(1);
                        player.sendSystemMessage(Component.literal(
                                "§b💎 Nhận §a" + net + " Point §7(thuế TNCN §e" + tax + "§7)."));
                    } else {
                        player.sendSystemMessage(Component.literal("§c" + result.error()));
                    }
                });
            }
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    // ================= Lệnh =================

    private static void registerCommands() {
        CommandRegistry.addPlayer(Commands.literal("gacha")
                .executes(ctx -> {
                    ServerPlayer p = player(ctx.getSource());
                    if (p != null) {
                        GachaChestGui.open(p);
                    }
                    return 1;
                }));
        CommandRegistry.addPlayer(Commands.literal("pet")
                .executes(ctx -> {
                    ServerPlayer p = player(ctx.getSource());
                    if (p != null) {
                        PetInventoryGui.open(p);
                    }
                    return 1;
                }));
        // TU-CỨU /rq clearchat: xoá pending nhập tên thẻ của chính người chơi
        com.rankquest.command.ChatPendingRegistry.register("gachapet",
                uuid -> GpNameCard.clearPendingOf(uuid));
        CommandRegistry.addRqGroup("gachapet", group -> group
                .then(Commands.literal("help").executes(ctx -> {
                    Message.line(ctx.getSource(), "§6§l✦ GACHA PET ✦");
                    Message.line(ctx.getSource(), "§e/gacha §7- mở rương quay (chuột phải Key = quay luôn, Shift = GUI)");
                    Message.line(ctx.getSource(), "§e/pet §7- danh sách Pet: trang bị/ẩn/hiện/thống kê");
                    Message.line(ctx.getSource(), "§e/rq gachapet givekey <COMMON|UNCOMMON|RARE> §7- admin đưa Key");
                    Message.line(ctx.getSource(), "§e/rq gachapet clearchests §7- admin: xoá rương animation kẹt");
                    Message.line(ctx.getSource(), "§e/rq gachapet reload §7- admin: nạp lại config + pet JSON");
                    Message.line(ctx.getSource(), "§7Pet: §fmỗi con có chỉ số + buff random RIÊNG (random 1 lần khi nhận, lưu theo UUID)");
                    Message.line(ctx.getSource(), "§7Nhóm: §aĐộng vật (0 buff) §7| §bQuái (1-2 buff) §7| §4Boss (3-4 buff, hiếm)");
                    Message.line(ctx.getSource(), "§7Lỗi thường gặp: báo Đang quay khi animation chưa xong (tự mở khoá sau ~12s nếu kẹt)");
                    return 1;
                }))
                .then(Commands.literal("clearpending")
                        .executes(ctx -> {
                            // TỰ-CỨU: người chơi tự xoá trạng thái "đang nhập tên thẻ" của mình
                            // (lệnh chạy qua đường command - không cần chat nên vẫn dùng được
                            // khi bị kẹt không chat được)
                            if (!(ctx.getSource().getEntity() instanceof ServerPlayer p)) {
                                Message.line(ctx.getSource(), "§cChỉ người chơi dùng được.");
                                return 1;
                            }
                            boolean had = GpNameCard.clearPendingOf(p.getUUID());
                            Message.line(ctx.getSource(), had
                                    ? "§a✔ Đã xoá trạng thái nhập tên - chat bình thường lại."
                                    : "§7Bạn không kẹt trạng thái nhập tên nào.");
                            return 1;
                        }))
                .then(Commands.literal("clearchests")
                        .executes(ctx -> {
                            if (!admin(ctx.getSource())) {
                                return Message.noPermission(ctx.getSource());
                            }
                            // v3: xoá rương/hiệu ứng animation bị kẹt hiển thị vĩnh viễn
                            java.util.List<net.minecraft.server.level.ServerLevel> levels =
                                    new java.util.ArrayList<>();
                            ctx.getSource().getServer().getAllLevels().forEach(levels::add);
                            int removed = GpChestAnimation.sweepLeftoversNow(
                                    levels.toArray(new net.minecraft.server.level.ServerLevel[0]));
                            int unlocked = GpChestAnimation.clearAllLocks();
                            Message.line(ctx.getSource(), "§aĐã xoá §f" + removed
                                    + "§a rương/hiệu ứng kẹt (mọi dimension), mở khoá §f"
                                    + unlocked + "§a lượt quay đang kẹt."
                                    + (removed == 0 && unlocked == 0 ? " §7Không có gì để dọn." : ""));
                            return 1;
                        }))
                .then(Commands.literal("clampall")
                        .executes(ctx -> {
                            if (!admin(ctx.getSource())) {
                                return Message.noPermission(ctx.getSource());
                            }
                            // v1.13.7 (hướng A đã chốt): kẹp dữ liệu pet CŨ trong DB về trần
                            // nhóm hiện tại + xoá buff ngoài pool (vd strength). Backup DB file
                            // trước; cập nhật trong 1 transaction - lỗi thì rollback nguyên vẹn.
                            return clampAll(ctx.getSource());
                        }))
                .then(Commands.literal("replacebuffs")
                        .executes(ctx -> {
                            if (!admin(ctx.getSource())) {
                                return Message.noPermission(ctx.getSource());
                            }
                            // v1.13.11: thay buff PvP bị xoá bằng buff an toàn KHÁC (cùng bậc).
                            // Pet không có buff PvP -> bỏ qua nguyên vẹn. Backup DB + transaction.
                            return replaceBuffs(ctx.getSource());
                        }))
                .then(Commands.literal("reload")
                        .executes(ctx -> {
                            if (!admin(ctx.getSource())) {
                                return Message.noPermission(ctx.getSource());
                            }
                            GpState.set(GpConfig.reload());
                            // Nạp lại cả pet tuỳ chỉnh từ file JSON (pet MỚI có hiệu lực ngay;
                            // việc XÓA pet cần restart vì Core không có API unregister)
                            var result = GpPetFileLoader.loadDefaultLayout(
                                    net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                                            .resolve("rankquest"));
                            GpAutoPets.rebuild();
                            GpPetRegistry.registerToCore();
                            Message.line(ctx.getSource(), "§aĐã nạp lại gachapet.json + pet tuỳ chỉnh + pet tự sinh: §f"
                                    + result.loaded() + "§a nạp, §e" + result.skippedFiles()
                                    + "§e bỏ qua." + (result.skippedFiles() > 0
                                    ? " §7(Xem log để biết file nào lỗi.)" : ""));
                            return 1;
                        }))
                .then(Commands.literal("givekey")
                        .then(Commands.argument("rarity", StringArgumentType.word())
                                .suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        new String[]{"COMMON", "UNCOMMON", "RARE"}, builder))
                                .executes(ctx -> {
                                    if (!admin(ctx.getSource())) {
                                        return Message.noPermission(ctx.getSource());
                                    }
                                    ServerPlayer p = player(ctx.getSource());
                                    if (p == null) {
                                        Message.line(ctx.getSource(), "§cChỉ người chơi dùng được.");
                                        return 1;
                                    }
                                    GpPetRarity rarity = GpPetRarity.parse(
                                            StringArgumentType.getString(ctx, "rarity"));
                                    giveKey(p, rarity);
                                    Message.line(ctx.getSource(), "§aĐã đưa Key Pet " + rarity.displayName());
                                    return 1;
                                }))));
    }

    private static void giveKey(ServerPlayer player, GpPetRarity rarity) {
        ItemStack key = GpItems.petKey(rarity);
        if (!player.getInventory().add(key)) {
            player.drop(key, false);
        }
        player.sendSystemMessage(Component.literal("§e🔑 Nhận §f" + GachaEngine.keyLabel(rarity)));
    }

    /**
     * v1.13.7 (hướng A): kẹp TOÀN BỘ pet đã random trong DB về trần nhóm hiện tại + xoá
     * buff ngoài pool (strength cũ...). Backup file DB trước; mọi cập nhật trong MỘT
     * transaction — lỗi thì rollback, không mất dữ liệu, không random lại (chỉ HẠ số
     * vượt trần, không tăng gì).
     */
    private static int replaceBuffs(CommandSourceStack source) {
        var db = RankQuestAPI.database();
        if (db == null || !db.isReady()) {
            Message.line(source, "§cDB chua san sang.");
            return 1;
        }
        GpConfig cfg = GpState.config();
        // Backup file DB truoc - cung luoi du phong nhu clampall
        java.nio.file.Path dbFile = net.fabricmc.loader.api.FabricLoader.getInstance()
                .getConfigDir().resolve("rankquest/rankquest.db");
        try {
            if (java.nio.file.Files.exists(dbFile)) {
                java.nio.file.Path backupDir = dbFile.getParent().resolve("backup");
                java.nio.file.Files.createDirectories(backupDir);
                long ts = System.currentTimeMillis();
                java.nio.file.Files.copy(dbFile, backupDir.resolve("rankquest.db.bak-replacebuff-" + ts),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            Message.line(source, "§cKhong backup duoc DB - HUY lenh: " + e);
            return 1;
        }
        db.async("gachapet.replacebuffs", () -> {
            int[] changed = {0, 0}; // [so pet sua, so buff thay]
            try {
                db.inTransaction(() -> {
                    for (Pet pet : RankQuestAPI.pets().getAllPets()) {
                        if (!GpPetRoller.isRolled(pet.attributes())) {
                            continue;
                        }
                        String group = pet.attributes().getOrDefault(GpPetRoller.KEY_GROUP, "animal");
                        GpConfig.GroupBalance g = cfg.group(group);
                        GpBuffReplace.Result r = GpBuffReplace.replace(pet.attributes(), g,
                                cfg.buffPoolFor(group));
                        if (!r.changed()) {
                            continue; // khong co buff PvP -> bo qua
                        }
                        RankQuestAPI.pets().updatePetAttributes(
                                pet.ownerUuid() == null ? null
                                        : java.util.UUID.fromString(pet.ownerUuid()),
                                pet.petId(), r.attributes());
                        changed[0]++;
                        changed[1] += r.replaced();
                    }
                    return null;
                });
            } catch (Exception e) {
                LOGGER.error("[GachaPet] replacebuffs loi - rollback: {}", e.toString(), e);
                var server = RankQuestAPI.server();
                if (server != null) {
                    server.execute(() -> Message.line(source,
                            "§c✖ replacebuffs LOI - da rollback, DB nguyen ven: " + e));
                }
                return;
            }
            var server = RankQuestAPI.server();
            if (server != null) {
                server.execute(() -> {
                    Message.line(source, "§a✔ replacebuffs hoan tat: §f" + changed[0]
                            + "§a pet duoc thay buff PvP bang buff khac (§f" + changed[1]
                            + "§a buff moi).");
                    Message.line(source, "§7Nguoi choi online se duoc ap lai buff moi o chu ky re-assert.");
                });
            }
        });
        return 1;
    }

    private static int clampAll(CommandSourceStack source) {
        var db = RankQuestAPI.database();
        if (db == null || !db.isReady()) {
            Message.line(source, "§cDB chưa sẵn sàng.");
            return 1;
        }
        GpConfig cfg = GpState.config();
        // v1.13.11: pool cho phép PHẢI loại buff PvP (strength/regen/resistance/speed...)
        // để clampall xoá hẳn buff PvP khỏi DB của pet cũ — GUI khớp gameplay.
        Set<String> allowed = new java.util.HashSet<>();
        for (String b : cfg.utilBuffPool) {
            if (b != null && !GpConfig.PVP_BUFF_DENYLIST.contains(b.toLowerCase(java.util.Locale.ROOT).trim())) {
                allowed.add(b);
            }
        }
        if (cfg.combatBuffPool != null) {
            for (String b : cfg.combatBuffPool) {
                if (b != null && !GpConfig.PVP_BUFF_DENYLIST.contains(b.toLowerCase(java.util.Locale.ROOT).trim())) {
                    allowed.add(b);
                }
            }
        }
        try {
            // Backup file DB (kèm wal nếu có) — an toàn tương đối, chỉ là lưới dự phòng
            java.nio.file.Path dbFile = net.fabricmc.loader.api.FabricLoader.getInstance()
                    .getConfigDir().resolve("rankquest/rankquest.db");
            if (java.nio.file.Files.exists(dbFile)) {
                java.nio.file.Path backupDir = dbFile.getParent().resolve("backup");
                java.nio.file.Files.createDirectories(backupDir);
                long ts = System.currentTimeMillis();
                java.nio.file.Files.copy(dbFile, backupDir.resolve("rankquest.db.bak-clamp-" + ts),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                java.nio.file.Path wal = dbFile.resolveSibling("rankquest.db-wal");
                if (java.nio.file.Files.exists(wal)) {
                    java.nio.file.Files.copy(wal, backupDir.resolve("rankquest.db-wal.bak-clamp-" + ts),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (Exception e) {
            Message.line(source, "§cKhông backup được DB — HỦY clamp (không rủi ro khi không có backup): " + e);
            return 1;
        }
        final Set<String> fAllowed = allowed;
        db.async("gachapet.clampall", () -> {
            int[] changed = {0, 0}; // [số pet sửa, số buff xoá]
            StringBuilder report = new StringBuilder();
            try {
                db.inTransaction(() -> {
                    for (Pet pet : RankQuestAPI.pets().getAllPets()) {
                        if (!GpPetRoller.isRolled(pet.attributes())) {
                            continue;
                        }
                        String group = pet.attributes().getOrDefault(GpPetRoller.KEY_GROUP, "animal");
                        GpPetClamp.Result r = GpPetClamp.clamp(pet.attributes(),
                                cfg.group(group), fAllowed);
                        if (!r.changed()) {
                            continue;
                        }
                        Pet updated = new Pet(pet.petId(), pet.ownerUuid(), pet.ownerName(),
                                pet.typeId(), pet.level(), pet.experience(), pet.rarity(), pet.active(),
                                r.clamped(), pet.abilities(), pet.metadata(), pet.createdAt(),
                                System.currentTimeMillis());
                        // ghi trực tiếp trên thread DB qua store (cùng transaction)
                        var storeField = RankQuestAPI.pets();
                        storeField.updatePetAttributes(pet.ownerUuid() == null ? null
                                : java.util.UUID.fromString(pet.ownerUuid()), pet.petId(), r.clamped());
                        changed[0]++;
                        changed[1] += r.removedBuffs();
                        report.append(String.format("§7- %s: %s (%s)§n", pet.ownerName(),
                                pet.typeId(), group));
                    }
                    return null;
                });
            } catch (Exception e) {
                LOGGER.error("[GachaPet] clampall lỗi - transaction đã rollback: {}", e.toString(), e);
                var server = RankQuestAPI.server();
                if (server != null) {
                    server.execute(() -> Message.line(source,
                            "§c✖ clampall LỖI - đã rollback, DB nguyên vẹn: " + e));
                }
                return;
            }
            var server = RankQuestAPI.server();
            if (server != null) {
                server.execute(() -> {
                    Message.line(source, "§a✔ clampall hoàn tất: §f" + changed[0]
                            + "§a pet được kẹp về trần nhóm, xoá §f" + changed[1] + "§a buff ngoài pool.");
                    Message.line(source, "§7Chi tiết trong log. Người chơi đang online sẽ được áp lại "
                            + "buff/chỉ số ở chu kỳ re-assert tiếp theo.");
                    LOGGER.info("[GachaPet] clampall: {} pet, xoá {} buff. Chi tiết:\n{}",
                            changed[0], changed[1], report);
                });
            }
        });
        return 1;
    }

    private static boolean admin(CommandSourceStack source) {
        return RankQuestAPI.permissions().isAdminOrConsole(
                source.getTextName(), source.getEntity() == null);
    }

    private static ServerPlayer player(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer sp ? sp : null;
    }
}
