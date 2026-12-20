package com.rankquest.antrom;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * rankquest-antrom: /antrom - móc Point từ người chơi gần nhất.
 * Thất bại là chủ đạo (mặc định 10% thành công) và thất bại bị broadcast toàn server.
 * Giao dịch ATOMIC qua EconomyCoreApi - không tạo Point từ hư không.
 */
public final class AnTromModule implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    @Override
    public void onInitialize() {
        AnTromCommands.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(
                server -> {
                    AnTromConfig cfg = AnTromConfig.load();
                    // Reset config (/rq reset antrom) - chỉ config, không đụng dữ liệu
                    com.rankquest.config.ConfigResetRegistry.register("antrom", "Ăn trộm (xác suất, cooldown, cấm vùng)",
                            "/rankquest/antrom.json", AnTromConfig::configPath, AnTromConfig::reload);
                    LOGGER.info("[AnTrom] sẵn sàng: xác suất {}%, cooldown {}s, giới hạn {}/ngày",
                            cfg.successChance, cfg.cooldownSeconds, cfg.dailyLimit);
                });
    }
}
