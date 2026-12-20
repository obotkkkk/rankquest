package com.rankquest.anxin;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.api.tax.IncomeSource;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.gui.CoreMenu;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>GUI cho nhanh (chốt 1C):</b> người cho cúi (Shift) + chuột phải vào người ĐANG
 * ăn xin → GUI chọn mệnh giá → click = bố thí ngay qua EconomyCoreApi (TRANSFER +
 * thuế chuyển tiền như /bothi — ATOMIC, idempotent, không tạo Point từ hư không).
 *
 * <p>Chống spam: 1 giao dịch mỗi lần cho mỗi người cho (cờ BUSY); chỉ cho người
 * đang có phiên ăn xin còn hiệu lực; không cho chính mình.</p>
 */
public final class AnXinGiveGui {

    /** Giver đang chờ kết quả giao dịch. */
    private static final Map<UUID, Boolean> BUSY = new ConcurrentHashMap<>();

    private AnXinGiveGui() {
    }

    public static void open(ServerPlayer giver, ServerPlayer beggar) {
        AnXinConfig cfg = AnXinConfig.get();
        SimpleContainer container = new SimpleContainer(27);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 27; i++) {
            container.setItem(i, pane());
        }

        container.setItem(4, button(Items.PAPER, cfg.messages.donateTitle
                        .replace("{player}", beggar.getName().getString()),
                "§7Chọn mệnh giá muốn bố thí.",
                "§7Giao dịch qua hệ thống Point (EconomyCoreApi).",
                "§7Có thể trừ thuế chuyển tiền như /bothi."));

        List<Long> presets = cfg.donatePresets;
        Item[] icons = {Items.COPPER_INGOT, Items.IRON_INGOT, Items.GOLD_INGOT,
                Items.DIAMOND, Items.EMERALD, Items.NETHERITE_INGOT};
        int slot = 11;
        for (int i = 0; i < presets.size() && slot <= 15; i++, slot++) {
            long amount = presets.get(i);
            container.setItem(slot, button(icons[i % icons.length],
                    "§e✦ " + amount + " Point",
                    "§eClick để bố thí NGAY."));
            final long amt = amount;
            final UUID beggarId = beggar.getUUID();
            final String beggarName = beggar.getName().getString();
            actions.put(slot, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    donate(p, beggarId, beggarName, amt);
                }
            });
        }

        container.setItem(22, button(Items.BARRIER, "§c✖ Đóng"));
        actions.put(22, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                p.closeContainer();
            }
        });

        giver.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 3, giver.getUUID(), actions),
                Component.literal(cfg.messages.donateTitle
                        .replace("{player}", beggar.getName().getString()))));
    }

    /** Bố thí 1 mệnh giá qua EconomyCoreApi (bất đồng bộ, idempotent). */
    private static void donate(ServerPlayer giver, UUID beggarId, String beggarName, long amount) {
        UUID giverId = giver.getUUID();
        if (beggarId.equals(giverId)) {
            return; // không tự cho mình
        }
        if (BUSY.containsKey(giverId)) {
            giver.sendSystemMessage(Component.literal("§cĐang xử lý giao dịch trước - chờ chút!"));
            return;
        }
        // Người nhận phải vẫn online (không cho người offline)
        MinecraftServer server = RankQuestAPI.server();
        ServerPlayer beggar = server == null ? null
                : server.getPlayerList().getPlayer(beggarId);
        if (beggar == null) {
            giver.sendSystemMessage(Component.literal("§cNgười này đã rời server."));
            return;
        }
        BUSY.put(giverId, Boolean.TRUE);
        String giverName = giver.getName().getString();
        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.playerWallet(giverName))
                .to(AccountRef.playerWallet(beggarName))
                .amount(BigDecimal.valueOf(amount))
                .type(TransactionType.TRANSFER)
                .taxCategory(TaxCategory.TRANSFER_TAX)
                .reason("anxin.donate")
                .idempotencyKey("anxin:" + giverId + ":" + beggarId + ":" + UUID.randomUUID())
                .actor(giverName)
                .meta("income_source", IncomeSource.PLAYER_PAY)
                .meta("module", "anxin")
                .build();
        RankQuestAPI.transactions().executeAsync(request, (TransactionResult result) -> {
            try {
                AnXinConfig cfg = AnXinConfig.get();
                if (!result.ok()) {
                    giver.sendSystemMessage(Component.literal(cfg.messages.donateFailed
                            .replace("{error}", result.error() == null ? "?" : result.error())));
                    return;
                }
                giver.sendSystemMessage(Component.literal(cfg.messages.donateSuccess
                        .replace("{point}", String.valueOf(amount))
                        .replace("{player}", beggarName)));
                beggar.sendSystemMessage(Component.literal(cfg.messages.donateReceived
                        .replace("{giver}", giverName)
                        .replace("{point}", String.valueOf(amount))));
                giver.level().playSound(null, giver.getX(), giver.getY(), giver.getZ(),
                        SoundEvents.PLAYER_LEVELUP, SoundSource.MASTER, 0.6f, 1.5f);
                beggar.level().playSound(null, beggar.getX(), beggar.getY(), beggar.getZ(),
                        SoundEvents.PLAYER_LEVELUP, SoundSource.MASTER, 0.6f, 1.3f);
            } finally {
                BUSY.remove(giverId);
            }
        });
    }

    // ================= Helpers =================

    private static ItemStack pane() {
        return button(Items.GRAY_STAINED_GLASS_PANE, "§r");
    }

    private static ItemStack button(Item item, String... lore) {
        ItemStack stack = new ItemStack(item);
        if (lore.length > 0) {
            stack.set(DataComponents.CUSTOM_NAME, Component.literal(lore[0])
                    .withStyle(s -> s.withItalic(false)));
        }
        if (lore.length > 1) {
            List<Component> lines = new ArrayList<>();
            for (int i = 1; i < lore.length; i++) {
                lines.add(Component.literal(lore[i]));
            }
            stack.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(lines));
        }
        return stack;
    }
}
