package com.rankquest.vipshop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.module.ModuleDescriptor;
import com.rankquest.command.CommandRegistry;
import com.rankquest.shop.ShopEntry;
import com.rankquest.shop.ShopRegistry;
import com.rankquest.util.Message;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * rankquest-vipshop: Shop VIP trong Hub /shopgui (slot 5) - bán vật phẩm đặc biệt
 * bằng Point (EconomyCoreApi). Sản phẩm thêm bằng JSON: config/rankquest/vipshop.json.
 *
 * <p>Sản phẩm đầu tiên: Thẻ Đổi Tên Pet (định danh custom_data trùng với module
 * gachapet nên dùng xuyên suốt: mua ở Shop VIP, dùng lên Pet).</p>
 */
public final class VipShopModule implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    public static final String SHOP_ID = "vip-item-shop";
    /** v1.13.1: KHÔNG còn chiếm ô Hub — Thẻ Đổi Tên Pet bán trong Shop VIP (bán vé rank),
     *  ô cuối Hub dành cho module /ah. Vẫn mở được bằng /vipshop. */
    public static final int CARD_DEFAULT_PRICE = 1000;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> bootstrap());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> LOGGER.info("[VipShop] dừng."));

        CommandRegistry.addPlayer(Commands.literal("vipshop")
                .executes(ctx -> {
                    if (ctx.getSource().getEntity() instanceof ServerPlayer player) {
                        VipShopGui.open(player);
                        return 1;
                    }
                    return 0;
                })
                .then(Commands.literal("help").executes(ctx -> {
                    Message.line(ctx.getSource(), "§d§l✦ SHOP VIP ✦");
                    Message.line(ctx.getSource(), "§e/vipshop §7- mở Shop VIP bán vật phẩm đặc biệt");
                    Message.line(ctx.getSource(), "§7Thanh toán: §ePoint §7qua EconomyCoreApi - không có currency mới");
                    Message.line(ctx.getSource(), "§7Sản phẩm: thêm/sửa bằng JSON §fconfig/rankquest/vipshop.json§7 rồi §f/rq vipshop reload");
                    Message.line(ctx.getSource(), "§7Sản phẩm mẫu: §6Thẻ Đổi Tên Pet §7- mua về, chuột phải nhập tên, §eShift + chuột phải vào Pet§7 để áp dụng");
                    Message.line(ctx.getSource(), "§8Lưu ý: Shop VIP bán vé đổi rank (/shopvip) là shop khác - không bán thẻ pet.");
                    Message.line(ctx.getSource(), "§7Lỗi thường gặp: không đủ Point, sản phẩm disabled trong JSON, đạt maxPurchase");
                    return 1;
                })));

        CommandRegistry.addRqGroup("vipshop", group -> group
                .then(Commands.literal("reload").executes(ctx -> {
                    if (!isAdmin(ctx.getSource())) {
                        return Message.noPermission(ctx.getSource());
                    }
                    VipShopConfig cfg = VipShopConfig.reload();
                    Message.line(ctx.getSource(), "§aĐã nạp lại vipshop.json: §f"
                            + cfg.items.size() + "§a sản phẩm"
                            + (cfg.enabled ? "" : " §e(shop đang TẮT)"));
                    return 1;
                })));
        LOGGER.info("[VipShop] onInitialize xong.");
    }

    private static void bootstrap() {
        try {
            VipShopConfig cfg = VipShopConfig.load();
            // v1.13.2 (feedback): Thẻ Đổi Tên Pet KHÔNG bán trong Shop VIP bán vé rank nữa
            // (shop đó chỉ bán vé đổi rank) - bán riêng ở /vipshop.
            com.rankquest.shop.VipRankShop.unregisterSpecialProduct("pet_name_change_card");
            // Reset config (/rq reset vipshop) - chỉ config, không đụng dữ liệu
            com.rankquest.config.ConfigResetRegistry.register("vipshop", "Shop VIP (sản phẩm, giá)",
                    "/rankquest/vipshop.json", VipShopConfig::configPath, VipShopConfig::reload);
            try {
                RankQuestAPI.modules().register(ModuleDescriptor.builder("rankquest-vipshop", "1.0.0")
                        .requires("rankquest-core")
                        .requires("rankquest-shop")
                        .build());
            } catch (RuntimeException ignored) {
                // đã đăng ký (reload)
            }
            LOGGER.info("[VipShop] sẵn sàng: {} sản phẩm (enabled={}).",
                    cfg.items.size(), cfg.enabled);
        } catch (Throwable t) {
            LOGGER.error("[VipShop] bootstrap lỗi: {}", t.toString(), t);
        }
    }

    // (đã bỏ - feedback 1.13.2: Shop VIP bán vé rank không bán Thẻ Đổi Tên Pet;
    //  VipRankShop.SpecialProduct API giữ lại cho module khác dùng khi cần.)

    /** Cầu nối sang rankquest-shop (cùng classloader, gọi trực tiếp). */
    private static final class RankQuestShopBridge {
        static ShopRegistry registry() {
            try {
                return com.rankquest.shop.RankQuestShop.getRegistry();
            } catch (RuntimeException e) {
                return null;
            }
        }
    }

    private static boolean isAdmin(net.minecraft.commands.CommandSourceStack source) {
        return RankQuestAPI.permissions().isAdminOrConsole(
                source.getTextName(), source.getEntity() == null);
    }
}
