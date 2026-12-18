package com.rankquest.gachapet;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEndEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Entrypoint của module rankquest-gachapet – gacha rương + pet entity + /pet gui + /gacha gui. */
public final class GachaPet implements ModInitializer {

    public static final String MOD_ID = "rankquest-gachapet";
    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Tên item Key Pet (soulbound, chống đổi tên). */
    public static final String ITEM_PET_KEY = "pet_key";

    /** Tên item Thẻ Point (chống đổi tên). */
    public static final String ITEM_POINT_CARD = "point_card";

    @Override
    public void onInitialize() {
        // 1. Đăng ký custom items
        GpItems.register();

        // 2. Đăng ký pet types mặc định (60 con vanilla)
        try {
            GpPetRegistry.registerDefaults();
            LOGGER.info("[RankQuest-GachaPet] đã đăng ký {} loại pet mặc định.",
                    GpPetRegistry.defaultCount());
        } catch (Throwable t) {
            LOGGER.error("[RankQuest-GachaPet] lỗi đăng ký pet: {}", t.toString());
        }

        // 3. Tải cấu hình gacha
        GpConfig.load();

        // 4. Lắng nghe lifecycle & sự kiện player
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            LOGGER.info("[RankQuest-GachaPet] server ready.");
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            LOGGER.info("[RankQuest-GachaPet] server stopping, giải phóng entity factory.");
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldP, newP, alive) -> syncActivePetBuff(newP));
        ServerPlayerEvents.CLONE.register((oldP, newP, alive, dimChange) -> syncActivePetBuff(newP));
        ServerPlayerEvents.PLAYERSYNCED.register(player -> syncActivePetBuff(player));
        ServerEntityCombatEndEvents.INSTANCE.register(
                (entity, attacker) -> {
                    if (entity instanceof GpPetEntity pet && pet.isInvulnerable()) {
                        pet.setHealth(pet.getMaxHealth());
                        return false; // don't kill
                    }
                    return false;
                });

        // 4b. Đăng ký TaxModifierProvider cho pet giảm thuế
        try {
            var modSvc = RankQuestAPI.isServiceReady() ? RankQuestAPI.modules() : null;
            if (modSvc != null && modSvc.isRegistered(GachaPet.MOD_ID)) {
                RankQuestAPI.taxManager().modifiers().registerProvider(new GpTaxModifierProvider());
                LOGGER.info("[RankQuest-GachaPet] đã đăng ký TaxModifierProvider '{}'.", GpTaxModifierProvider.PROVIDER_ID);
            }
        } catch (Throwable t) {
            LOGGER.warn("[RankQuest-GachaPet] không đăng ký được TaxModifierProvider: {}", t.toString());
        }

        // 5. Đăng ký lệnh
        registerCommands();
    }

    private static void registerCommands() {
        // --- /gacha ---
        CommandRegistry.addPlayer(Commands.literal("gacha")
                .executes(ctx -> openGachaMenu(ctx.getSource()))
                .then(Commands.literal("buy")
                        .then(Commands.argument("chest", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        new String[]{"1", "2", "3"}, b))
                                .executes(ctx -> buyChest(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "chest"))))));

        // --- /pet ---
        CommandRegistry.addPlayer(Commands.literal("pet")
                .executes(ctx -> openPetGui(ctx.getSource())));

        // --- Admin ---
        CommandRegistry.addRqGroup("gachapet", group -> group
                .then(Commands.literal("reload")
                        .executes(ctx -> reloadConfig(ctx.getSource())))
                .then(Commands.literal("givekey")
                        .then(Commands.argument("player", StringArgumentType.player())
                                .then(Commands.argument("rarity", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                                new String[]{"COMMON", "UNCOMMON", "RARE"}, b))
                                        .executes(ctx -> giveKey(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "rarity")))))
                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                                new String[]{"givekey <player> <rarity>"}, b)))
                .then(Commands.literal("resetpool")
                        .executes(ctx -> resetPool(ctx.getSource()))));
    }

    private static int openGachaMenu(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới mở được /gacha.");
            return 1;
        }
        GachaChestGui.open(player);
        return 1;
    }

    private static int buyChest(CommandSourceStack source, String chestNum) {
        if (!(source.getEntity() instanceof ServerPlayer player)) return 1;
        GachaChestGui.buyChest(player, chestNum);
        return 1;
    }

    private static int openPetGui(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới mở được /pet.");
            return 1;
        }
        PetInventoryGui.open(player);
        return 1;
    }

    private static int reloadConfig(CommandSourceStack source) {
        boolean console = source.getEntity() == null;
        if (!RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(), console)) {
            return Message.noPermission(source);
        }
        GpConfig.reload();
        GpPetRegistry.reloadDefaults();
        Message.line(source, "§aĐã tải lại cấu hình gachapet.");
        return 1;
    }

    private static int giveKey(CommandSourceStack source, String playerName, String rarityStr) {
        boolean console = source.getEntity() == null;
        if (!RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(), console)) {
            return Message.noPermission(source);
        }
        GpPetRarity rarity;
        try {
            rarity = GpPetRarity.valueOf(rarityStr.toUpperCase());
        } catch (Exception e) {
            Message.line(source, "§cBậc không hợp lệ: COMMON, UNCOMMON, RARE.");
            return 1;
        }
        com.rankquest.util.Suggest.findPlayer(source, playerName, target -> {
            if (target == null) {
                Message.line(source, "§cKhông tìm thấy người chơi: " + playerName);
                return;
            }
            var keyItem = GpItems.petKey(GpItems.keyId(target.getUUID(), rarity));
            if (target.getInventory().add(keyItem)) {
                Message.tell(target, "§b[Admin] nhận được §ePet Key §7(bậc §f" + rarity.name() + "§7).");
            } else {
                Message.tell(target, "§cTúi đồ đầy! Không thể nhận Pet Key.");
            }
        });
        return 1;
    }

    private static int resetPool(CommandSourceStack source) {
        boolean console = source.getEntity() == null;
        if (!RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(), console)) {
            return Message.noPermission(source);
        }
        GpPetRegistry.clearAllOwnership();
        Message.line(source, "§aĐã reset toàn bộ trạng thái sở hữu pet (test mode).");
        return 1;
    }

    /** Đồng bộ buff từ pet đang active khi relog / đổi chiều không gian. */
    private static void syncActivePetBuff(ServerPlayer player) {
        GpPetEffect.onPlayerJoinOrDimensionChange(player);
    }
}
