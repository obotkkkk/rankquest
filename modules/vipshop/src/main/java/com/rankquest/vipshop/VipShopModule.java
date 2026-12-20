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

        // v1.13.3: ĐÃ XÓA lệnh /vipshop - Thẻ Đổi Tên Pet bán trong /shopvip.
        // (GUI + luồng mua của VipShopGui vẫn dùng cho sản phẩm đăng ký qua VipRankShop.)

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
            // v1.13.7 (chốt cuối): Thẻ Đổi Tên Pet bán trong /shopvip (Shop VIP bán vé rank)
            registerCardInVipRankShop(cfg);
            // Reset config (/rq reset vipshop) - chỉ config, không đụng dữ liệu
            com.rankquest.config.ConfigResetRegistry.register("vipshop", "Shop VIP (sản phẩm, giá)",
                    "/rankquest/vipshop.json", VipShopConfig::configPath, VipShopConfig::reload);
            try {
                // v1.13.6: bỏ requires("rankquest-shop") — fabric.mod.json đã đảm bảo dep;
                // requires ở đây chạy TRƯỚC khi shop tự đăng ký descriptor -> lỗi "thiếu
                // dependency" mỗi lần khởi động (log ERROR đáng lẽ không có).
                RankQuestAPI.modules().register(ModuleDescriptor.builder("rankquest-vipshop", "1.0.0")
                        .requires("rankquest-core")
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

    /** v1.13.7: đăng ký Thẻ Đổi Tên Pet vào GUI /shopvip (VipRankShop bán vé rank). */
    private static void registerCardInVipRankShop(VipShopConfig cfg) {
        try {
            VipShopConfig.VipItem card = cfg.itemById("pet_name_change_card");
            if (card == null) {
                LOGGER.info("[VipShop] vipshop.json không có 'pet_name_change_card' - bỏ qua bán trong /shopvip.");
                return;
            }
            com.rankquest.shop.VipRankShop.registerSpecialProduct(
                    new com.rankquest.shop.VipRankShop.SpecialProduct(
                            card.id,
                            () -> VipShopItems.displayIcon(card),
                            card.price,
                            card.lore.isEmpty()
                                    ? java.util.List.of("§7Dùng để đổi tên Pet của bạn.")
                                    : card.lore.stream()
                                            .map(VipShopItems::color)
                                            .collect(java.util.stream.Collectors.toList()),
                            sp -> VipShopGui.buyById(sp, card.id)));
            LOGGER.info("[VipShop] Thẻ Đổi Tên Pet đã vào /shopvip (giá {}).", card.price);
        } catch (Throwable t) {
            LOGGER.error("[VipShop] lỗi đăng ký sản phẩm vào /shopvip: {}", t.toString(), t);
        }
    }

    private static boolean isAdmin(net.minecraft.commands.CommandSourceStack source) {
        return RankQuestAPI.permissions().isAdminOrConsole(
                source.getTextName(), source.getEntity() == null);
    }
}
