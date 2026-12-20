package com.rankquest.bothi;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * rankquest-bothi: /bothi <player> <point> - chuyển Point cho người chơi khác
 * (EconomyCoreApi, ATOMIC), broadcast toàn server khi thành công.
 */
public final class BoThiModule implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    @Override
    public void onInitialize() {
        BoThiCommands.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(
                server -> {
                    BoThiConfig cfg = BoThiConfig.load();
                    // Reset config (/rq reset bothi) - chỉ config, không đụng dữ liệu
                    com.rankquest.config.ConfigResetRegistry.register("bothi", "Bố thí (giới hạn, broadcast)",
                            "/rankquest/bothi.json", BoThiConfig::configPath, BoThiConfig::reload);
                    LOGGER.info("[BoThi] sẵn sàng: min={}, max={}, broadcast={}",
                            cfg.minPoint, cfg.maxPoint, cfg.broadcastEnabled);
                });
    }
}
