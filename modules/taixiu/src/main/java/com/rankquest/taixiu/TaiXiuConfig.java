package com.rankquest.taixiu;

import com.rankquest.util.NameKey;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public final class TaiXiuConfig {

    public boolean enabled = true;
    public String timezone = "Asia/Ho_Chi_Minh";
    public Session session = new Session();
    public Bet bet = new Bet();
    public Rules rules = new Rules();
    public Bank bank = new Bank();
    public Limits limits = new Limits();
    public Fairness fairness = new Fairness();

    public void validate() {
        if (session == null || bet == null || rules == null || bank == null || limits == null) {
            throw new IllegalArgumentException("Cac nhom cau hinh khong duoc rong");
        }
        if (fairness == null) {
            fairness = new Fairness();
        }
        if (timezone == null || timezone.isBlank()) {
            throw new IllegalArgumentException("timezone khong duoc rong");
        }
        try {
            ZoneId.of(timezone.trim());
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("timezone khong hop le", e);
        }
        if (session.durationSeconds < 10 || session.durationSeconds > 604_800) {
            throw new IllegalArgumentException("session.durationSeconds phai trong khoang 10..604800");
        }
        if (session.lockBeforeEndSeconds < 0
                || session.lockBeforeEndSeconds >= session.durationSeconds) {
            throw new IllegalArgumentException("session.lockBeforeEndSeconds khong hop le");
        }
        if (session.emptyNoticeMinutes < 1 || session.emptyNoticeMinutes > 10_080) {
            throw new IllegalArgumentException("session.emptyNoticeMinutes phai trong khoang 1..10080");
        }
        if (session.nextSessionDelaySeconds < 0 || session.nextSessionDelaySeconds > 604_800) {
            throw new IllegalArgumentException(
                    "session.nextSessionDelaySeconds phai trong khoang 0..604800");
        }
        if (bet.min < 1 || bet.max < bet.min || bet.max > 1_000_000_000L) {
            throw new IllegalArgumentException("bet.min/max khong hop le");
        }
        if (bet.maxSessionPool < bet.min) {
            throw new IllegalArgumentException("bet.maxSessionPool phai >= bet.min");
        }
        if (bet.attemptCooldownMs < 0 || bet.attemptCooldownMs > 86_400_000L) {
            throw new IllegalArgumentException("bet.attemptCooldownMs phai trong khoang 0..86400000");
        }
        if (rules.taxPercent < 0 || rules.taxPercent > 100) {
            throw new IllegalArgumentException("rules.taxPercent phai trong khoang 0..100");
        }
        if (rules.taxBypass == null) {
            rules.taxBypass = new ArrayList<>();
        }
        LinkedHashSet<String> taxBypass = new LinkedHashSet<>();
        for (String name : rules.taxBypass) {
            String key = NameKey.of(name);
            if (!key.isEmpty()) {
                taxBypass.add(key);
            }
        }
        rules.taxBypass = new ArrayList<>(taxBypass);
        if (bank.initial < 0 || bank.minOpenBalance < 0) {
            throw new IllegalArgumentException("bank amounts khong duoc am");
        }
        if (limits.dailyLossLimit < 0 || limits.alertBet < 0) {
            throw new IllegalArgumentException("limits khong duoc am");
        }
    }

    public static final class Session {
        public int durationSeconds = 60;
        public int lockBeforeEndSeconds = 5;
        public boolean autoStart = true;
        public int emptyNoticeMinutes = 10;
        public int nextSessionDelaySeconds = 15;
    }

    public static final class Bet {
        public int min = 100;
        public int max = 1_000_000;
        public long maxSessionPool = 50_000_000L;
        public long attemptCooldownMs = 1_500L;
    }

    public static final class Rules {
        public int taxPercent = 0;
        public List<String> taxBypass = new ArrayList<>();
        public boolean disableSpecial = false;
    }

    public static final class Bank {
        public long initial = 10_000_000L;
        public long minOpenBalance = 1L;
    }

    public static final class Limits {
        public long dailyLossLimit = 0L;
        public long alertBet = 5_000_000L;
    }

    /** Mac dinh an seed hoan toan voi nguoi choi. */
    public static final class Fairness {
        public boolean exposeSeed = false;
    }
}
