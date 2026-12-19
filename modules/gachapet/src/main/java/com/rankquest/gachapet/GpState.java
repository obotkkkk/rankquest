package com.rankquest.gachapet;

/** Config dùng chung giữa các class (nạp 1 lần, reload thay instance). */
public final class GpState {
    private static volatile GpConfig config = new GpConfig();

    private GpState() {
    }

    public static void set(GpConfig cfg) {
        config = cfg == null ? new GpConfig() : cfg;
    }

    public static GpConfig config() {
        return config;
    }
}
