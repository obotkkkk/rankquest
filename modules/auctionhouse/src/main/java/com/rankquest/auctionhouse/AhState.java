package com.rankquest.auctionhouse;

/** Config dùng chung giữa repository / economy / gui (tránh truyền cfg qua từng hàm). */
public final class AhState {
    private static volatile AhConfig config = new AhConfig();

    private AhState() {}

    public static void set(AhConfig cfg) {
        config = cfg == null ? new AhConfig() : cfg;
    }

    public static AhConfig config() {
        return config;
    }
}
