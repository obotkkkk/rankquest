package com.rankquest.tax;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxMode;
import com.rankquest.api.tax.TaxPolicy;
import com.rankquest.api.tax.TaxSide;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * config/rankquest/tax.json - cau hinh thue mac dinh cua Core.
 *
 * <p>Thay doi luc chay (set/increase/decrease/...) duoc luu o bang core_tax_overrides
 * va de len file nay; {@code reset} xoa phan de va quay ve file.</p>
 */
public final class TaxConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/tax.json";

    public int version = 1;
    public boolean enabled = false;
    public String rounding = "HALF_UP";
    public Price currency = new Price();
    public Map<String, Rule> defaults = new LinkedHashMap<>();
    public Exemptions exemptions = new Exemptions();

    public static final class Price {
        public String id = "point";
        public String name = "Point";
        public int decimals = 2;
    }

    public static final class Rule {
        public boolean enabled = true;
        public String mode = "percentage";
        public double rate = 0.0;
        public String fixed = "0";
        public String min_tax = "0";
        public String max_tax = "0";
        public boolean per_item = false;
        public String tax_side = "payer";

        public Rule() {
        }

        public Rule(boolean enabled, String mode, double rate, String fixed, String minTax,
                    String maxTax, boolean perItem, String side) {
            this.enabled = enabled;
            this.mode = mode;
            this.rate = rate;
            this.fixed = fixed;
            this.min_tax = minTax;
            this.max_tax = maxTax;
            this.per_item = perItem;
            this.tax_side = side;
        }

        public TaxPolicy toPolicy() {
            return new TaxPolicy(enabled, TaxMode.parse(mode), BigDecimal.valueOf(rate),
                    dec(fixed), dec(min_tax), dec(max_tax), per_item, TaxSide.parse(tax_side));
        }

        public static Rule of(TaxPolicy policy) {
            return new Rule(policy.enabled(), policy.mode().name().toLowerCase(java.util.Locale.ROOT),
                    policy.rate().doubleValue(), policy.fixed().toPlainString(),
                    policy.minTax().toPlainString(), policy.maxTax().toPlainString(),
                    policy.perItem(), policy.side().name().toLowerCase(java.util.Locale.ROOT));
        }

        private static BigDecimal dec(String raw) {
            if (raw == null || raw.isBlank()) {
                return BigDecimal.ZERO;
            }
            try {
                BigDecimal value = new BigDecimal(raw.trim());
                return value.signum() < 0 ? BigDecimal.ZERO : value;
            } catch (NumberFormatException e) {
                return BigDecimal.ZERO;
            }
        }
    }

    public static final class Exemptions {
        public List<String> permissions = new ArrayList<>();
        public List<String> players = new ArrayList<>();
    }

    public RoundingMode roundingMode() {
        try {
            return RoundingMode.valueOf(rounding == null ? "HALF_UP"
                    : rounding.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return RoundingMode.HALF_UP;
        }
    }

    public TaxPolicy policy(String category) {
        Rule rule = defaults.get(TaxCategory.normalize(category));
        return rule == null ? TaxPolicy.disabled() : rule.toPolicy();
    }

    public void normalize() {
        if (rounding == null || rounding.isBlank()) {
            rounding = "HALF_UP";
        }
        if (currency == null) {
            currency = new Price();
        }
        if (currency.id == null || currency.id.isBlank()) {
            currency.id = "point";
        }
        if (currency.name == null || currency.name.isBlank()) {
            currency.name = "Point";
        }
        currency.decimals = Math.max(0, Math.min(6, currency.decimals));
        if (defaults == null) {
            defaults = new LinkedHashMap<>();
        }
        // Bo sung danh muc con thieu voi chinh sach tat de khong bat thue ngoai y muon.
        for (String category : TaxCategory.defaults()) {
            if (TaxCategory.NONE.equals(category)) {
                continue;
            }
            defaults.computeIfAbsent(category, key -> new Rule(false, "percentage", 0.0,
                    "0", "0", "0", false, "payer"));
        }
        if (exemptions == null) {
            exemptions = new Exemptions();
        }
        if (exemptions.permissions == null) {
            exemptions.permissions = new ArrayList<>();
        }
        if (exemptions.players == null) {
            exemptions.players = new ArrayList<>();
        }
    }

    public Map<String, TaxPolicy> policies() {
        Map<String, TaxPolicy> out = new LinkedHashMap<>();
        defaults.forEach((category, rule) -> out.put(category, rule.toPolicy()));
        return out;
    }

    public static TaxConfig get() {
        return load();
    }

    public static TaxConfig load() {
        Path dir;
        try {
            dir = FabricLoader.getInstance().getConfigDir().resolve("rankquest");
        } catch (Throwable t) {
            TaxConfig fallback = new TaxConfig();
            fallback.normalize();
            return fallback; // khong co game (unit test)
        }
        Path file = dir.resolve("tax.json");
        try {
            Files.createDirectories(dir);
            if (Files.notExists(file)) {
                try (InputStream in = TaxConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[RankQuest] tao tax.json mac dinh: {}", file);
                    }
                }
            }
            if (Files.exists(file)) {
                TaxConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        TaxConfig.class);
                if (parsed != null) {
                    parsed.normalize();
                    return parsed;
                }
            }
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi doc tax.json: {}, dung mac dinh", e.toString());
        }
        TaxConfig fallback = new TaxConfig();
        fallback.normalize();
        return fallback;
    }
}
