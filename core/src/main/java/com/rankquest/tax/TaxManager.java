package com.rankquest.tax;

import com.rankquest.api.economy.EconomyService;
import com.rankquest.api.event.CoreEvents;
import com.rankquest.api.event.EventBus;
import com.rankquest.api.tax.TaxBracket;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxContext;
import com.rankquest.api.tax.TaxHistoryRow;
import com.rankquest.api.tax.TaxMode;
import com.rankquest.api.tax.TaxModifierProvider;
import com.rankquest.api.tax.TaxModifierService;
import com.rankquest.api.tax.TaxPolicy;
import com.rankquest.api.tax.TaxResult;
import com.rankquest.api.tax.TaxService;
import com.rankquest.api.tax.TaxSide;
import com.rankquest.api.tax.TaxStats;
import com.rankquest.db.DatabaseManager;
import com.rankquest.api.tax.IncomeSource;
import com.rankquest.api.tax.RoutingPolicy;
import com.rankquest.util.NameKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * TaxService tap trung: tinh thue server-authoritative, cho phep dieu chinh luc chay
 * va luu vao DB (khong mat khi restart).
 *
 * <p>Luong tinh thue: thue goc theo {@link TaxPolicy} -&gt; giam bang modifier (Pet) -&gt;
 * {@link RoutingPolicy} phan bo thue thuc thu vao quy server / burn.</p>
 */
public final class TaxManager implements TaxService {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private static final String KEY_ROUTING_BANK = "routing.bank_share";
    private static final String KEY_ROUTING_BURN = "routing.burn_share";
    private static final String KEY_PET_ENABLED = "pet_tax.enabled";
    private static final String KEY_PET_MAX = "pet_tax.max_reduction";
    private static final String KEY_PET_ACTIVE = "pet_tax.require_active_pet";
    private static final String KEY_PET_CATEGORIES = "pet_tax.categories";
    private static final String KEY_INCOME_BRACKETS = "income_tax.brackets";
    private static final String KEY_INCOME_SOURCES = "income_tax.sources";
    private static final String KEY_INCOME_INTERVAL = "income_tax.interval_days";

    private final DatabaseManager db;
    private final EventBus events;
    private final TaxRepository repository;
    private final Map<String, TaxPolicy> defaults = new ConcurrentHashMap<>();
    private final Map<String, TaxPolicy> effective = new ConcurrentHashMap<>();
    private final Set<String> overrideCategories = ConcurrentHashMap.newKeySet();
    private final Set<String> exemptPlayers = ConcurrentHashMap.newKeySet();
    private final Set<String> exemptPermissions = ConcurrentHashMap.newKeySet();
    private final TaxModifierManager modifiers = new TaxModifierManager();
    private final TaxRoutingPolicy routing = new TaxRoutingPolicy();
    private final Set<String> incomeSources = ConcurrentHashMap.newKeySet();
    private volatile List<TaxBracket> brackets = TaxBracket.defaultIncomeBrackets();
    private volatile int incomeIntervalDays = 3;
    private volatile TaxConfig config;
    private volatile boolean globallyEnabled;
    private volatile BiPredicate<String, String> permissionResolver = (player, permission) -> false;
    private volatile Function<String, UUID> playerIdResolver = name -> null;
    private volatile boolean loaded;

    public TaxManager(DatabaseManager db, EventBus events) {
        this(db, events, null);
    }

    /** Dung trong test: inject config khong doc file. */
    public TaxManager(DatabaseManager db, EventBus events, TaxConfig injected) {
        this.db = db;
        this.events = events;
        this.repository = db == null ? null : new TaxRepository(db);
        applyConfig(injected == null ? TaxConfig.load() : injected);
        reloadOverrides();
    }

    // ---------------- cau hinh ----------------

    private void applyConfig(TaxConfig loaded) {
        TaxConfig cfg = loaded == null ? new TaxConfig() : loaded;
        cfg.normalize();
        this.config = cfg;
        this.globallyEnabled = cfg.enabled;
        defaults.clear();
        defaults.putAll(cfg.policies());
        for (String category : TaxCategory.defaults()) {
            if (TaxCategory.NONE.equals(category)) {
                continue;
            }
            defaults.computeIfAbsent(category, key -> TaxPolicy.disabled());
        }
        exemptPlayers.clear();
        cfg.exemptions.players.forEach(player -> exemptPlayers.add(NameKey.of(player)));
        exemptPermissions.clear();
        cfg.exemptions.permissions.forEach(permission -> exemptPermissions.add(permission.trim()));
        routing.setScale(cfg.currency.decimals);
        routing.setShares(BigDecimal.valueOf(cfg.routing.server_bank_percent / 100.0),
                BigDecimal.valueOf(cfg.routing.burn_percent / 100.0), "config");
        modifiers.setEnabled(cfg.pet_tax.enabled, "config");
        modifiers.setMaximumReduction(
                BigDecimal.valueOf(cfg.pet_tax.maximum_reduction / 100.0), "config");
        modifiers.setRequireActivePet(cfg.pet_tax.require_active_pet, "config");
        modifiers.setAllowedCategories(cfg.pet_tax.allow_categories, "config");
        brackets = cfg.brackets();
        incomeIntervalDays = cfg.income_tax.interval_days;
        incomeSources.clear();
        cfg.income_tax.sources.forEach(source -> incomeSources.add(IncomeSource.normalize(source)));
        rebuildEffective();
    }

    private synchronized void rebuildEffective() {
        effective.clear();
        effective.putAll(defaults);
        if (db != null && db.isReady() && repository != null) {
            try {
                Map<String, TaxPolicy> overrides = repository.loadOverrides();
                effective.putAll(overrides);
                overrideCategories.clear();
                overrideCategories.addAll(overrides.keySet());
            } catch (Exception e) {
                LOGGER.warn("[RankQuest] khong doc duoc tax overrides: {}", e.toString());
            }
            applyStoredSettings();
        }
    }

    /** Cau hinh mo rong (routing / pet / TNCN) da luu trong DB de len file. */
    private void applyStoredSettings() {
        if (repository == null) {
            return;
        }
        Map<String, String> settings;
        try {
            settings = repository.loadSettings();
        } catch (Exception e) {
            LOGGER.warn("[RankQuest] khong doc duoc tax settings: {}", e.toString());
            return;
        }
        if (settings.isEmpty()) {
            return;
        }
        try {
            String bank = settings.get(KEY_ROUTING_BANK);
            String burn = settings.get(KEY_ROUTING_BURN);
            if (bank != null && burn != null) {
                routing.setShares(new BigDecimal(bank), new BigDecimal(burn), "db");
            }
            if (settings.containsKey(KEY_PET_ENABLED)) {
                modifiers.setEnabled(Boolean.parseBoolean(settings.get(KEY_PET_ENABLED)), "db");
            }
            if (settings.containsKey(KEY_PET_MAX)) {
                modifiers.setMaximumReduction(new BigDecimal(settings.get(KEY_PET_MAX)), "db");
            }
            if (settings.containsKey(KEY_PET_ACTIVE)) {
                modifiers.setRequireActivePet(Boolean.parseBoolean(settings.get(KEY_PET_ACTIVE)),
                        "db");
            }
            String categories = settings.get(KEY_PET_CATEGORIES);
            if (categories != null) {
                modifiers.setAllowedCategories(TaxRepository.split(categories), "db");
            }
            String stored = settings.get(KEY_INCOME_BRACKETS);
            if (stored != null && !stored.isBlank()) {
                List<TaxBracket> parsed = parseBrackets(stored);
                if (!parsed.isEmpty()) {
                    brackets = parsed;
                }
            }
            String sources = settings.get(KEY_INCOME_SOURCES);
            if (sources != null) {
                incomeSources.clear();
                for (String source : TaxRepository.split(sources)) {
                    incomeSources.add(IncomeSource.normalize(source));
                }
            }
            String interval = settings.get(KEY_INCOME_INTERVAL);
            if (interval != null && !interval.isBlank()) {
                incomeIntervalDays = Math.max(1, Integer.parseInt(interval.trim()));
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[RankQuest] tax settings khong hop le: {}", e.toString());
        }
    }

    private void reloadOverrides() {
        rebuildEffective();
        if (db != null && db.isReady() && repository != null) {
            try {
                Set<String> players = repository.loadExemptions("player");
                for (String player : players) {
                    exemptPlayers.add(NameKey.of(player));
                }
                Set<String> permissions = repository.loadExemptions("permission");
                for (String permission : permissions) {
                    if (!permission.isBlank()) {
                        exemptPermissions.add(permission.trim());
                    }
                }
            } catch (Exception e) {
                LOGGER.warn("[RankQuest] khong doc duoc tax exemptions: {}", e.toString());
            }
        }
        loaded = true;
    }

    @Override
    public synchronized void reload() {
        applyConfig(TaxConfig.load());
        reloadOverrides();
        LOGGER.info("[RankQuest] da nap lai tax.json ({} danh muc, thue {}), {} override, {} mien thue",
                effective.size(), globallyEnabled ? "BAT" : "TAT", overrideCategories.size(),
                exemptPlayers.size());
    }

    public boolean loaded() {
        return loaded;
    }

    public void setPlayerIdResolver(Function<String, UUID> resolver) {
        this.playerIdResolver = resolver == null ? name -> null : resolver;
    }

    // ---------------- tinh thue ----------------

    @Override
    public TaxResult calculate(TaxContext context) {
        return doCalculate(context, true);
    }

    @Override
    public TaxResult calculateBase(TaxContext context) {
        return doCalculate(context, false);
    }

    @Override
    public TaxResult calculateWithModifiers(UUID playerId, BigDecimal amount, String category,
                                            IncomeSource source) {
        String incomeSource = source == null ? IncomeSource.NONE
                : IncomeSource.normalize(source.toString());
        TaxContext ctx = new TaxContext(category, amount, 1, null, null, incomeSource, null,
                Map.of());
        return doCalculate(ctx, true, playerId);
    }

    private TaxResult doCalculate(TaxContext context, boolean withModifiers) {
        UUID playerId = null;
        if (context.playerName() != null) {
            try {
                playerId = playerIdResolver.apply(context.playerName());
            } catch (RuntimeException e) {
                playerId = null;
            }
        }
        return doCalculate(context, withModifiers, playerId);
    }

    private TaxResult doCalculate(TaxContext context, boolean withModifiers, UUID playerId) {
        TaxContext ctx = context == null ? TaxContext.of(TaxCategory.NONE, BigDecimal.ZERO) : context;
        CoreEvents.BeforeTaxCalculationEvent pre = events.post(
                new CoreEvents.BeforeTaxCalculationEvent(ctx));
        if (pre.cancelled()) {
            return TaxResult.none(ctx.category(), ctx.baseAmount());
        }
        boolean incomeCategory = TaxCategory.INCOME_TAX.equals(ctx.category());
        String incomeSource = meta(ctx, "income_source");
        // Chi chan khi ro nguon thu nhap va nguon do khong nam trong danh sach chiu TNCN.
        // TNCN dinh ky tren so du khong gan nguon nen van duoc tinh binh thuong.
        boolean explicitSource = incomeSource != null
                && !IncomeSource.NONE.equals(IncomeSource.normalize(incomeSource));
        if (incomeCategory && explicitSource && !incomeTaxAppliesTo(incomeSource)) {
            return TaxResult.none(ctx.category(), ctx.baseAmount());
        }
        if (!globallyEnabled) {
            return TaxResult.none(ctx.category(), ctx.baseAmount());
        }
        TaxPolicy policy = effective.get(ctx.category());
        if (policy == null || !policy.enabled()) {
            return TaxResult.none(ctx.category(), ctx.baseAmount());
        }
        if (TaxSide.NONE == policy.side()) {
            return TaxResult.none(ctx.category(), ctx.baseAmount());
        }
        String exemption = exemptionReason(ctx.playerName());
        if (exemption != null) {
            events.post(new CoreEvents.TaxExemptedEvent(ctx.category(), ctx.playerName(), exemption));
            TaxResult exempt = new TaxResult(ctx.category(), ctx.baseAmount(), BigDecimal.ZERO,
                    policy.mode(), policy.side(), BigDecimal.ZERO, ctx.baseAmount(), false, true,
                    exemption, BigDecimal.ZERO, BigDecimal.ZERO, List.of(), incomeSource);
            events.post(new CoreEvents.TaxCalculatedEvent(ctx, exempt));
            return exempt;
        }

        int scale = config.currency.decimals;
        RoundingMode rounding = config.roundingMode();
        BigDecimal base = ctx.baseAmount().max(BigDecimal.ZERO);
        // Nguong toi thieu: /pay duoi 500.000 khong chiu thue.
        if (policy.minimumAmount().signum() > 0
                && base.compareTo(policy.minimumAmount()) < 0) {
            TaxResult below = new TaxResult(ctx.category(), base, policy.rate(), policy.mode(),
                    policy.side(), BigDecimal.ZERO, base, false, false, null, BigDecimal.ZERO,
                    BigDecimal.ZERO, List.of(), incomeSource);
            events.post(new CoreEvents.TaxCalculatedEvent(ctx, below));
            return below;
        }
        int quantity = Math.max(1, ctx.quantity());
        BigDecimal raw;
        if (policy.mode() == TaxMode.PROGRESSIVE) {
            raw = TaxBracket.progressiveTax(brackets, base, scale, rounding);
        } else if (policy.mode() == TaxMode.FIXED) {
            raw = policy.fixed().multiply(BigDecimal.valueOf(policy.perItem() ? quantity : 1));
        } else if (policy.rate().signum() <= 0) {
            raw = BigDecimal.ZERO;
        } else if (policy.perItem() && quantity > 1) {
            BigDecimal unit = base.divide(BigDecimal.valueOf(quantity), scale + 4, rounding);
            BigDecimal unitTax = unit.multiply(policy.rate()).divide(BigDecimal.valueOf(100), scale, rounding);
            raw = unitTax.multiply(BigDecimal.valueOf(quantity));
        } else {
            raw = base.multiply(policy.rate()).divide(BigDecimal.valueOf(100), scale, rounding);
        }
        BigDecimal tax = raw.setScale(scale, rounding);
        if (policy.minTax().signum() > 0 && tax.compareTo(policy.minTax()) < 0) {
            tax = policy.minTax().setScale(scale, rounding);
        }
        if (policy.maxTax().signum() > 0 && tax.compareTo(policy.maxTax()) > 0) {
            tax = policy.maxTax().setScale(scale, rounding);
        }
        if (tax.signum() < 0) {
            tax = BigDecimal.ZERO;
        }
        if (policy.side() == TaxSide.RECEIVER && tax.compareTo(base) > 0) {
            tax = base;
        }
        BigDecimal originalTax = tax;
        BigDecimal reduction = BigDecimal.ZERO;
        List<String> sources = List.of();
        if (withModifiers && tax.signum() > 0) {
            TaxModifierService.Reduction result = modifiers.reductionFor(playerId,
                    ctx.playerName(), ctx.category(), tax);
            if (result.applied()) {
                reduction = result.amount();
                tax = result.finalTax();
                sources = result.sourceIds();
                events.post(new CoreEvents.TaxModifierAppliedEvent(ctx.playerName(), ctx.category(),
                        originalTax, tax, sources));
            }
        }
        BigDecimal finalAmount = switch (policy.side()) {
            case PAYER -> base.add(tax);
            case RECEIVER -> base.subtract(tax);
            case NONE -> base;
        };
        TaxResult result = new TaxResult(ctx.category(), base, policy.rate(), policy.mode(),
                policy.side(), tax, finalAmount, tax.signum() > 0, false, null, originalTax,
                reduction, sources, incomeSource);
        events.post(new CoreEvents.TaxCalculatedEvent(ctx, result));
        return result;
    }

    private static String meta(TaxContext ctx, String key) {
        if (ctx.metadata() == null) {
            return null;
        }
        return ctx.metadata().get(key);
    }

    private boolean incomeTaxAppliesTo(String incomeSource) {
        if (incomeSources.isEmpty()) {
            return false;
        }
        String source = IncomeSource.normalize(incomeSource);
        return incomeSources.contains(source) || incomeSources.contains(IncomeSource.CUSTOM_SOURCE);
    }

    @Override
    public boolean incomeTaxAppliesToSource(String incomeSource) {
        return incomeTaxAppliesTo(incomeSource);
    }

    private String exemptionReason(String playerName) {
        String key = NameKey.of(playerName);
        if (!key.isEmpty() && exemptPlayers.contains(key)) {
            return "player:" + key;
        }
        if (!key.isEmpty()) {
            for (String permission : exemptPermissions) {
                try {
                    if (permissionResolver.test(key, permission)) {
                        return "permission:" + permission;
                    }
                } catch (RuntimeException e) {
                    LOGGER.warn("[RankQuest] permission resolver loi ('{}'): {}", permission, e.toString());
                }
            }
        }
        return null;
    }

    // ---------------- truy van ----------------

    @Override
    public TaxPolicy policy(String category) {
        return effective.getOrDefault(TaxCategory.normalize(category), TaxPolicy.disabled());
    }

    @Override
    public Map<String, TaxPolicy> policies() {
        return Map.copyOf(effective);
    }

    @Override
    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", globallyEnabled);
        out.put("rounding", config.roundingMode().name());
        out.put("currency", config.currency.id + " (" + config.currency.name + ", "
                + config.currency.decimals + " decimals)");
        out.put("categories", effective.size());
        out.put("overrides", Set.copyOf(overrideCategories));
        out.put("exemptPlayers", Set.copyOf(exemptPlayers));
        out.put("exemptPermissions", Set.copyOf(exemptPermissions));
        out.put("routing", routing.serverBankShare() + " / " + routing.burnShare());
        out.put("petTax", modifiers.describe());
        out.put("incomeBrackets", brackets);
        out.put("incomeSources", Set.copyOf(incomeSources));
        out.put("incomeIntervalDays", incomeIntervalDays);
        return out;
    }

    @Override
    public boolean globallyEnabled() {
        return globallyEnabled;
    }

    @Override
    public Set<String> categories() {
        return Set.copyOf(effective.keySet());
    }

    @Override
    public Set<String> exemptPlayers() {
        return Set.copyOf(exemptPlayers);
    }

    @Override
    public Set<String> exemptPermissions() {
        return Set.copyOf(exemptPermissions);
    }

    @Override
    public EconomyService.Currency currency() {
        return new EconomyService.Currency(config.currency.id, config.currency.name,
                config.currency.decimals);
    }

    @Override
    public void setPermissionResolver(BiPredicate<String, String> resolver) {
        this.permissionResolver = resolver == null ? (player, permission) -> false : resolver;
    }

    // ---------------- Pet modifier / routing / TNCN ----------------

    @Override
    public TaxModifierService modifiers() {
        return modifiers;
    }

    /** Ban day du de Core/command dung (provider ids, allowed categories...). */
    public TaxModifierManager modifierManager() {
        return modifiers;
    }

    @Override
    public void registerModifierProvider(String providerId, TaxModifierProvider provider) {
        modifiers.registerProvider(providerId, provider);
    }

    @Override
    public void unregisterModifierProvider(String providerId) {
        modifiers.unregisterProvider(providerId);
    }

    @Override
    public RoutingPolicy routing() {
        return routing;
    }

    @Override
    public List<TaxBracket> incomeBrackets() {
        return brackets;
    }

    @Override
    public void setIncomeBrackets(List<TaxBracket> values, String actor) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("bieu thue khong duoc rong");
        }
        List<TaxBracket> copy = new ArrayList<>(values);
        this.brackets = List.copyOf(copy);
        persistSetting(KEY_INCOME_BRACKETS, describeBrackets(copy), actor);
        LOGGER.info("[RankQuest] bieu thue TNCN cap nhat boi {}: {}", actor,
                describeBrackets(copy));
    }

    @Override
    public Set<String> taxableIncomeSources() {
        return Set.copyOf(incomeSources);
    }

    @Override
    public void setTaxableIncomeSources(List<String> sources, String actor) {
        incomeSources.clear();
        if (sources != null) {
            for (String source : sources) {
                incomeSources.add(IncomeSource.normalize(source));
            }
        }
        persistSetting(KEY_INCOME_SOURCES, TaxRepository.join(new ArrayList<>(incomeSources)), actor);
        LOGGER.info("[RankQuest] nguon chiu TNCN: {} boi {}", incomeSources, actor);
    }

    @Override
    public int incomeTaxIntervalDays() {
        return incomeIntervalDays;
    }

    @Override
    public void setIncomeTaxIntervalDays(int days, String actor) {
        if (days < 1 || days > 365) {
            throw new IllegalArgumentException("chu ky TNCN phai trong khoang 1..365 ngay");
        }
        this.incomeIntervalDays = days;
        persistSetting(KEY_INCOME_INTERVAL, String.valueOf(days), actor);
        LOGGER.info("[RankQuest] chu ky TNCN = {} ngay boi {}", days, actor);
    }

    /** Doi ty le phan bo thue (admin) - luu DB. */
    public void setRoutingShares(BigDecimal bankPercent, BigDecimal burnPercent, String actor) {
        routing.setShares(bankPercent, burnPercent, actor);
        persistSetting(KEY_ROUTING_BANK, routing.serverBankShare().toPlainString(), actor);
        persistSetting(KEY_ROUTING_BURN, routing.burnShare().toPlainString(), actor);
    }

    public void setModifierEnabled(boolean value, String actor) {
        modifiers.setEnabled(value, actor);
        persistSetting(KEY_PET_ENABLED, String.valueOf(value), actor);
    }

    public void setModifierMaximumReduction(BigDecimal percent, String actor) {
        modifiers.setMaximumReduction(percent, actor);
        persistSetting(KEY_PET_MAX, modifiers.maximumReduction().toPlainString(), actor);
    }

    private String describeBrackets(List<TaxBracket> values) {
        List<String> parts = new ArrayList<>();
        for (TaxBracket bracket : values) {
            parts.add((bracket.unbounded() ? "0" : bracket.upTo().toPlainString()) + ":"
                    + bracket.ratePercent().toPlainString());
        }
        return String.join(",", parts);
    }

    private List<TaxBracket> parseBrackets(String raw) {
        List<TaxBracket> out = new ArrayList<>();
        for (String part : raw.split(",")) {
            String[] bits = part.split(":");
            if (bits.length != 2) {
                continue;
            }
            long upTo = Long.parseLong(bits[0].trim());
            BigDecimal rate = new BigDecimal(bits[1].trim());
            out.add(new TaxBracket(upTo <= 0 ? null : BigDecimal.valueOf(upTo), rate));
        }
        return out;
    }

    // ---------------- dieu chinh luc chay ----------------

    @Override
    public void setGloballyEnabled(boolean enabled, String actor) {
        this.globallyEnabled = enabled;
        LOGGER.info("[RankQuest] thue toan cuc {} boi {}", enabled ? "BAT" : "TAT", actor);
    }

    @Override
    public void setEnabled(String category, boolean enabled, String actor) {
        mutate(category, policy -> policy.withEnabled(enabled), actor);
    }

    @Override
    public void setMode(String category, TaxMode mode, String actor) {
        mutate(category, policy -> policy.withMode(mode == null ? TaxMode.PERCENTAGE : mode), actor);
    }

    @Override
    public void setRate(String category, BigDecimal rate, String actor) {
        BigDecimal value = sanitize(rate, "rate");
        mutate(category, policy -> policy.withRate(value), actor);
    }

    @Override
    public void setFixed(String category, BigDecimal fixed, String actor) {
        BigDecimal value = sanitize(fixed, "fixed");
        mutate(category, policy -> policy.withFixed(value), actor);
    }

    @Override
    public void increase(String category, BigDecimal delta, String actor) {
        BigDecimal value = sanitize(delta, "delta");
        mutate(category, policy -> policy.mode() == TaxMode.FIXED
                ? policy.withFixed(policy.fixed().add(value))
                : policy.withRate(policy.rate().add(value)), actor);
    }

    @Override
    public void decrease(String category, BigDecimal delta, String actor) {
        BigDecimal value = sanitize(delta, "delta");
        mutate(category, policy -> {
            if (policy.mode() == TaxMode.FIXED) {
                BigDecimal next = policy.fixed().subtract(value);
                return policy.withFixed(next.signum() < 0 ? BigDecimal.ZERO : next);
            }
            BigDecimal next = policy.rate().subtract(value);
            return policy.withRate(next.signum() < 0 ? BigDecimal.ZERO : next);
        }, actor);
    }

    @Override
    public void setLimits(String category, BigDecimal min, BigDecimal max, String actor) {
        BigDecimal minValue = sanitize(min, "min");
        BigDecimal maxValue = sanitize(max, "max");
        if (maxValue.signum() > 0 && minValue.compareTo(maxValue) > 0) {
            throw new IllegalArgumentException("min_tax khong duoc lon hon max_tax");
        }
        mutate(category, policy -> policy.withLimits(minValue, maxValue), actor);
    }

    @Override
    public void setPerItem(String category, boolean perItem, String actor) {
        mutate(category, policy -> policy.withPerItem(perItem), actor);
    }

    @Override
    public void setSide(String category, TaxSide side, String actor) {
        mutate(category, policy -> policy.withSide(side == null ? TaxSide.PAYER : side), actor);
    }

    @Override
    public void setMinimumAmount(String category, BigDecimal minimum, String actor) {
        BigDecimal value = sanitize(minimum, "minimum");
        mutate(category, policy -> policy.withMinimumAmount(value), actor);
    }

    @Override
    public synchronized void reset(String category, String actor) {
        String key = requireCategory(category);
        overrideCategories.remove(key);
        TaxPolicy before = effective.getOrDefault(key, TaxPolicy.disabled());
        TaxPolicy after = defaults.getOrDefault(key, TaxPolicy.disabled());
        effective.put(key, after);
        if (repository != null && db != null && db.isReady()) {
            db.async("core.tax.reset", () -> {
                try {
                    repository.deleteOverride(key);
                } catch (Exception e) {
                    LOGGER.warn("[RankQuest] khong xoa duoc tax override '{}': {}", key, e.toString());
                }
            });
        }
        events.post(new CoreEvents.TaxRateChangedEvent(key, before, after, actor));
        LOGGER.info("[RankQuest] thue '{}' reset ve mac dinh boi {}", key, actor);
    }

    @Override
    public String registerCategory(String category, String actor) {
        String id = TaxCategory.registerCustom(category);
        defaults.putIfAbsent(id, TaxPolicy.disabled());
        effective.putIfAbsent(id, TaxPolicy.disabled());
        LOGGER.info("[RankQuest] dang ky tax category '{}' boi {}", id, actor);
        return id;
    }

    @Override
    public void addExemption(String playerName, String actor) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            throw new IllegalArgumentException("ten nguoi choi khong hop le");
        }
        exemptPlayers.add(key);
        persistExemption("player", key);
        LOGGER.info("[RankQuest] mien thue cho {} boi {}", key, actor);
    }

    @Override
    public void removeExemption(String playerName, String actor) {
        String key = NameKey.of(playerName);
        exemptPlayers.remove(key);
        if (repository != null && db != null && db.isReady()) {
            db.async("core.tax.exempt.remove", () -> {
                try {
                    repository.removeExemption("player", key);
                } catch (Exception e) {
                    LOGGER.warn("[RankQuest] khong xoa duoc mien thue '{}': {}", key, e.toString());
                }
            });
        }
        LOGGER.info("[RankQuest] bo mien thue cho {} boi {}", key, actor);
    }

    @Override
    public void addPermissionExemption(String permission, String actor) {
        if (permission == null || permission.isBlank()) {
            throw new IllegalArgumentException("permission khong hop le");
        }
        String node = permission.trim();
        exemptPermissions.add(node);
        persistExemption("permission", node);
        LOGGER.info("[RankQuest] mien thue theo quyen '{}' boi {}", node, actor);
    }

    @Override
    public void removePermissionExemption(String permission, String actor) {
        if (permission == null || permission.isBlank()) {
            return;
        }
        String node = permission.trim();
        exemptPermissions.remove(node);
        if (repository != null && db != null && db.isReady()) {
            db.async("core.tax.exempt.remove", () -> {
                try {
                    repository.removeExemption("permission", node);
                } catch (Exception e) {
                    LOGGER.warn("[RankQuest] khong xoa duoc mien thue '{}': {}", node, e.toString());
                }
            });
        }
    }

    // ---------------- thong ke ----------------

    @Override
    public TaxStats stats(String playerName, int days) {
        String scope = playerName == null ? null : NameKey.of(playerName);
        if (repository == null || db == null) {
            return TaxStats.empty(scope == null ? "server" : scope, days);
        }
        try {
            return db.sync(() -> repository.stats(scope, days));
        } catch (Exception e) {
            LOGGER.warn("[RankQuest] khong doc duoc thong ke thue: {}", e.toString());
            return TaxStats.empty(scope == null ? "server" : scope, days);
        }
    }

    @Override
    public List<TaxHistoryRow> recentTaxes(String playerName, int limit) {
        String scope = playerName == null ? null : NameKey.of(playerName);
        if (repository == null || db == null) {
            return List.of();
        }
        try {
            return db.sync(() -> repository.recent(scope, limit));
        } catch (Exception e) {
            LOGGER.warn("[RankQuest] khong doc duoc lich su thue: {}", e.toString());
            return List.of();
        }
    }

    // ---------------- noi bo ----------------

    private void persistExemption(String scope, String value) {
        if (repository == null || db == null || db.isReady() == false) {
            return;
        }
        db.async("core.tax.exempt.add", () -> {
            try {
                repository.addExemption(scope, value);
            } catch (Exception e) {
                LOGGER.warn("[RankQuest] khong luu duoc mien thue '{}': {}", value, e.toString());
            }
        });
    }

    private void persistSetting(String key, String value, String actor) {
        if (repository == null || db == null || !db.isReady()) {
            return;
        }
        db.async("core.tax.setting", () -> {
            try {
                repository.saveSetting(key, value, actor);
            } catch (Exception e) {
                LOGGER.warn("[RankQuest] khong luu duoc tax setting '{}': {}", key, e.toString());
            }
        });
    }

    private synchronized void mutate(String category, java.util.function.UnaryOperator<TaxPolicy> change,
                                     String actor) {
        String key = requireCategory(category);
        TaxPolicy before = effective.getOrDefault(key, TaxPolicy.disabled());
        TaxPolicy after = change.apply(before);
        effective.put(key, after);
        overrideCategories.add(key);
        if (repository != null && db != null && db.isReady()) {
            db.async("core.tax.save", () -> {
                try {
                    repository.saveOverride(key, after, actor);
                } catch (Exception e) {
                    LOGGER.warn("[RankQuest] khong luu duoc tax override '{}': {}", key, e.toString());
                }
            });
        }
        events.post(new CoreEvents.TaxRateChangedEvent(key, before, after, actor));
        LOGGER.info("[RankQuest] thue '{}': {} -> {} boi {}", key, describe(before), describe(after), actor);
    }

    private String requireCategory(String category) {
        String id = TaxCategory.normalize(category);
        if (!TaxCategory.isKnown(id) || TaxCategory.NONE.equals(id)) {
            throw new IllegalArgumentException("tax category khong hop le: " + category);
        }
        return id;
    }

    private static BigDecimal sanitize(BigDecimal value, String name) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException(name + " khong duoc am");
        }
        return value;
    }

    private static String describe(TaxPolicy policy) {
        if (!policy.enabled()) {
            return "off";
        }
        return switch (policy.mode()) {
            case FIXED -> "fixed " + policy.fixed().toPlainString();
            case PROGRESSIVE -> "luy tien";
            default -> policy.rate().toPlainString() + "%";
        };
    }

    /** Danh sach danh muc thue da cau hinh (dung cho tab completion). */
    public Set<String> knownCategories() {
        Set<String> out = new LinkedHashSet<>(effective.keySet());
        out.addAll(TaxCategory.custom());
        return out;
    }
}
