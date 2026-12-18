package com.rankquest.tax;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.rankquest.api.tax.TaxBracket;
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
 *
 * <p>File cung chua: routing (quy server / burn), pet_tax (giam thue bang Pet),
 * income_tax (bieu thue TNCN + chu ky thu tren so du).</p>
 */
public final class TaxConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/tax.json";

    /**
     * Phien ban cau hinh:
     * 2 = them tx/transfer/income + routing + pet_tax;
     * 3 = ap muc thue chuan 0,5% (Shop 2 chieu, Tai Xiu loi nhuan rong, /pay tu 500.000)
     *     va bat thue cho file cu.
     */
    public static final int CONFIG_VERSION = 3;

    public int version = CONFIG_VERSION;
    public boolean enabled = true;
    public String rounding = "HALF_UP";
    public Price currency = new Price();
    public Map<String, Rule> defaults = new LinkedHashMap<>();
    public Exemptions exemptions = new Exemptions();
    public Routing routing = new Routing();
    public PetTax pet_tax = new PetTax();
    public IncomeTax income_tax = new IncomeTax();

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
        /** Duoi muc nay khong thu thue (0 = luon thu). */
        public String minimum_amount = "0";

        public Rule() {
        }

        public Rule(boolean enabled, String mode, double rate, String fixed, String minTax,
                    String maxTax, boolean perItem, String side) {
            this(enabled, mode, rate, fixed, minTax, maxTax, perItem, side, "0");
        }

        public Rule(boolean enabled, String mode, double rate, String fixed, String minTax,
                    String maxTax, boolean perItem, String side, String minimumAmount) {
            this.enabled = enabled;
            this.mode = mode;
            this.rate = rate;
            this.fixed = fixed;
            this.min_tax = minTax;
            this.max_tax = maxTax;
            this.per_item = perItem;
            this.tax_side = side;
            this.minimum_amount = minimumAmount;
        }

        public TaxPolicy toPolicy() {
            return new TaxPolicy(enabled, TaxMode.parse(mode), BigDecimal.valueOf(rate),
                    dec(fixed), dec(min_tax), dec(max_tax), per_item, TaxSide.parse(tax_side),
                    dec(minimum_amount));
        }

        public static Rule of(TaxPolicy policy) {
            return new Rule(policy.enabled(), policy.mode().name().toLowerCase(java.util.Locale.ROOT),
                    policy.rate().doubleValue(), policy.fixed().toPlainString(),
                    policy.minTax().toPlainString(), policy.maxTax().toPlainString(),
                    policy.perItem(), policy.side().name().toLowerCase(java.util.Locale.ROOT),
                    policy.minimumAmount().toPlainString());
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

    /** Phan bo thue thuc thu: quy server + burn (tong = 1). */
    public static final class Routing {
        public double server_bank_percent = 70.0;
        public double burn_percent = 30.0;
    }

    /** Giam thue bang Pet/Modifier. */
    public static final class PetTax {
        public boolean enabled = true;
        public double maximum_reduction = 50.0;
        public boolean require_active_pet = true;
        public List<String> allow_categories = new ArrayList<>(List.of(
                TaxCategory.INCOME_TAX,
                TaxCategory.SHOP_BUY_TAX,
                TaxCategory.SHOP_SELL_TAX,
                TaxCategory.TX_TAX,
                TaxCategory.LOTTERY_TAX,
                TaxCategory.TRANSFER_TAX,
                TaxCategory.BANK_TRANSFER_TAX,
                TaxCategory.WEALTH_TAX,
                TaxCategory.CUSTOM_TAX));
    }

    /** Thue thu nhap ca nhan: bieu luy tien + chu ky thu tren so du. */
    public static final class IncomeTax {
        public boolean enabled = true;
        /** So ngay giua hai lan thu tren so du (mac dinh 3 ngay ngoai doi). */
        public int interval_days = 3;
        /** Chi thu khi so du tu muc nay tro len. */
        public String minimum_balance = "500000";
        /** Nguon thu nhap chiu TNCN tu dong (rong = khong danh tu dong). */
        public List<String> sources = new ArrayList<>();
        public List<Bracket> brackets = new ArrayList<>(List.of(
                Bracket.of(500_000L, 0.0),
                Bracket.of(1_000_000L, 5.0),
                Bracket.of(2_500_000L, 12.0),
                new Bracket(0L, 18.0)));
    }

    public static final class Bracket {
        /** 0 = khong co tran (bac cuoi). */
        public long up_to;
        public double rate;

        public Bracket() {
        }

        public Bracket(long upTo, double rate) {
            this.up_to = upTo;
            this.rate = rate;
        }

        public static Bracket of(long upTo, double rate) {
            return new Bracket(upTo, rate);
        }

        public TaxBracket toTaxBracket() {
            return new TaxBracket(up_to <= 0 ? null : BigDecimal.valueOf(up_to),
                    BigDecimal.valueOf(rate));
        }

        public static Bracket of(TaxBracket bracket) {
            return new Bracket(bracket.unbounded() ? 0L : bracket.upTo().longValue(),
                    bracket.ratePercent().doubleValue());
        }

        public String describe() {
            String limit = up_to <= 0 ? "tren" : String.valueOf(up_to);
            return limit + "=" + rate + "%";
        }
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

    public List<TaxBracket> brackets() {
        List<TaxBracket> out = new ArrayList<>();
        for (Bracket bracket : income_tax.brackets) {
            out.add(bracket.toTaxBracket());
        }
        return List.copyOf(out);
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
        // Chuan hoa khoa danh muc (alias cu -> id chuan, vd shop_buy -> shop_buy_tax).
        Map<String, Rule> canonical = new LinkedHashMap<>();
        defaults.forEach((key, rule) -> {
            if (rule != null) {
                canonical.put(TaxCategory.normalize(key), rule);
            }
        });
        defaults = canonical;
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
        if (routing == null) {
            routing = new Routing();
        }
        if (routing.server_bank_percent < 0 || routing.burn_percent < 0) {
            routing.server_bank_percent = 70.0;
            routing.burn_percent = 30.0;
        }
        double total = routing.server_bank_percent + routing.burn_percent;
        if (Math.abs(total - 100.0) > 0.001) {
            if (total <= 0) {
                routing.server_bank_percent = 70.0;
                routing.burn_percent = 30.0;
            } else {
                routing.server_bank_percent = routing.server_bank_percent * 100.0 / total;
                routing.burn_percent = 100.0 - routing.server_bank_percent;
            }
        }
        if (pet_tax == null) {
            pet_tax = new PetTax();
        }
        if (pet_tax.allow_categories == null) {
            pet_tax.allow_categories = new ArrayList<>();
        }
        pet_tax.maximum_reduction = Math.max(0.0, Math.min(100.0, pet_tax.maximum_reduction));
        if (income_tax == null) {
            income_tax = new IncomeTax();
        }
        income_tax.interval_days = Math.max(1, Math.min(365, income_tax.interval_days));
        if (income_tax.brackets == null || income_tax.brackets.isEmpty()) {
            income_tax.brackets = new ArrayList<>(List.of(
                    Bracket.of(500_000L, 0.0),
                    Bracket.of(1_000_000L, 5.0),
                    Bracket.of(2_500_000L, 12.0),
                    new Bracket(0L, 18.0)));
        }
        income_tax.brackets.sort(java.util.Comparator.comparingLong(
                b -> b.up_to <= 0 ? Long.MAX_VALUE : b.up_to));
        if (income_tax.sources == null) {
            income_tax.sources = new ArrayList<>();
        }
        if (version < CONFIG_VERSION) {
            version = CONFIG_VERSION;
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

    /** Cau hinh dong goi kem jar (de merge khi nang cap file cu). */
    public static TaxConfig bundled() {
        try (InputStream in = TaxConfig.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                TaxConfig fallback = new TaxConfig();
                fallback.normalize();
                return fallback;
            }
            TaxConfig parsed = GSON.fromJson(new String(in.readAllBytes(), StandardCharsets.UTF_8),
                    TaxConfig.class);
            if (parsed == null) {
                parsed = new TaxConfig();
            }
            parsed.normalize();
            return parsed;
        } catch (Exception e) {
            TaxConfig fallback = new TaxConfig();
            fallback.normalize();
            return fallback;
        }
    }

    public static TaxConfig load() {
        Path dir;
        try {
            dir = FabricLoader.getInstance().getConfigDir().resolve("rankquest");
        } catch (Throwable t) {
            return bundled(); // khong co game (unit test)
        }
        return load(dir);
    }

    /** Nap cau hinh tu thu muc chi dinh (dung cho test nang cap file). */
    public static TaxConfig load(Path dir) {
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
                    int version = parsed.version;
                    // Merge TRUOC normalize de danh muc moi nhan gia tri thuc tu ban dong goi
                    // (sau normalize, danh muc thieu da bi them voi trang thai tat).
                    TaxConfig bundledConfig = version < CONFIG_VERSION ? bundled() : null;
                    parsed.normalize();
                    if (bundledConfig != null) {
                        int added = parsed.mergeMissing(bundledConfig);
                        if (version < 3) {
                            parsed.applySpecDefaults(bundledConfig);
                            // Chinh sach thue moi (0,5%) bat dau hieu luc ngay khi nang cap.
                            parsed.enabled = true;
                        }
                        parsed.version = CONFIG_VERSION;
                        LOGGER.info("[RankQuest] tax.json nang cap v{} -> v{} ({} muc moi, "
                                        + "thue toan cuc {})",
                                version, CONFIG_VERSION, added, parsed.enabled ? "BAT" : "TAT");
                        try {
                            Files.writeString(file, GSON.toJson(parsed), StandardCharsets.UTF_8);
                        } catch (Exception e) {
                            LOGGER.warn("[RankQuest] khong ghi duoc tax.json: {}", e.toString());
                        }
                    }
                    return parsed;
                }
            }
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi doc tax.json: {}, dung mac dinh", e.toString());
        }
        return bundled();
    }

    /**
     * Ap muc thue chuan cua giao dich cho file cu (v1): Shop 0,5% hai chieu,
     * Tai Xiu 0,5% loi nhuan rong, /pay 0,5% tu 500.000, ve so 0,5%.
     */
    public void applySpecDefaults(TaxConfig bundled) {
        if (bundled == null) {
            return;
        }
        for (String category : List.of(TaxCategory.SHOP_BUY_TAX, TaxCategory.SHOP_SELL_TAX,
                TaxCategory.TX_TAX, TaxCategory.TRANSFER_TAX, TaxCategory.LOTTERY_TAX)) {
            Rule standard = bundled.defaults.get(category);
            if (standard != null) {
                defaults.put(category, standard);
            }
        }
    }

    /**
     * Bo sung danh muc con thieu tu ban dong goi (giu nguyen gia tri admin da dat).
     *
     * @return so muc duoc them
     */
    public int mergeMissing(TaxConfig other) {
        int added = 0;
        if (other == null) {
            return 0;
        }
        for (Map.Entry<String, Rule> entry : other.defaults.entrySet()) {
            if (!defaults.containsKey(entry.getKey())) {
                defaults.put(entry.getKey(), entry.getValue());
                added++;
            }
        }
        return added;
    }
}
