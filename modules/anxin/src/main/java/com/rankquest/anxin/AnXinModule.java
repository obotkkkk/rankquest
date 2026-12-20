package com.rankquest.anxin;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * rankquest-anxin: /anxin - kêu xin Point tới người chơi trong bán kính config.
 *
 * <p>CHƯA có cơ chế giao dịch (đúng spec - chờ admin chốt cách quyên góp);
 * người cho dùng /bothi để chuyển Point thẳng. Không tự tạo Point.</p>
 */
public final class AnXinModule implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    @Override
    public void onInitialize() {
        AnXinCommands commands = new AnXinCommands();
        commands.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(
                server -> {
                    AnXinConfig cfg = AnXinConfig.load();
                    // Reset config (/rq reset anxin) - chỉ config, không đụng dữ liệu
                    com.rankquest.config.ConfigResetRegistry.register("anxin", "Ăn xin (bán kính, cooldown)",
                            "/rankquest/anxin.json", AnXinConfig::configPath, AnXinConfig::reload);
                    LOGGER.info("[AnXin] sẵn sàng: bán kính {}, cooldown {}s, giới hạn {}/ngày"
                            + " (chỉ thông báo - chưa có giao dịch tự động)",
                            cfg.notifyRadius, cfg.cooldownSeconds, cfg.dailyLimit);
                });
    }
}
