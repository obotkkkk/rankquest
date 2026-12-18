package com.rankquest.tax;

import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxModifier;
import com.rankquest.api.tax.TaxModifierProvider;
import com.rankquest.api.tax.TaxModifierService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Quan ly modifier giam thue (Pet Module, rank, buff...).
 *
 * <p>Core khong biet Pet la gi: Pet chi dang ky mot {@link TaxModifierProvider}.
 * Moi du lieu deu do server tinh, client khong gui duoc phan tram giam.</p>
 */
public final class TaxModifierManager implements TaxModifierService {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final BigDecimal ONE = BigDecimal.ONE;

    private final Map<String, TaxModifierProvider> providers = new ConcurrentHashMap<>();
    private volatile boolean enabled = true;
    private volatile BigDecimal maximumReduction = new BigDecimal("0.50");
    private volatile boolean requireActivePet = true;
    private final Set<String> allowedCategories = ConcurrentHashMap.newKeySet();
    private volatile Function<UUID, String> activePetResolver = uuid -> null;

    public TaxModifierManager() {
    }

    // ---------------- cau hinh ----------------

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public void setEnabled(boolean value, String actor) {
        this.enabled = value;
        LOGGER.info("[RankQuest] pet tax modifier {} boi {}", value ? "BAT" : "TAT", actor);
    }

    @Override
    public BigDecimal maximumReduction() {
        return maximumReduction;
    }

    @Override
    public void setMaximumReduction(BigDecimal value, String actor) {
        BigDecimal next = value == null ? BigDecimal.ZERO : value;
        if (next.signum() < 0) {
            throw new IllegalArgumentException("maximum-reduction khong duoc am");
        }
        if (next.compareTo(ONE) > 0) {
            next = next.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
        }
        this.maximumReduction = next;
        LOGGER.info("[RankQuest] tran giam thue = {}% boi {}", percentText(next), actor);
    }

    @Override
    public boolean categoryAllowed(String category) {
        if (allowedCategories.isEmpty()) {
            return true;
        }
        return allowedCategories.contains(TaxCategory.normalize(category));
    }

    @Override
    public void setAllowedCategories(List<String> categories, String actor) {
        allowedCategories.clear();
        if (categories != null) {
            for (String category : categories) {
                String id = TaxCategory.normalize(category);
                if (!TaxCategory.NONE.equals(id)) {
                    allowedCategories.add(id);
                }
            }
        }
        LOGGER.info("[RankQuest] danh muc duoc Pet giam thue: {} boi {}", allowedCategories, actor);
    }

    @Override
    public boolean requireActivePet() {
        return requireActivePet;
    }

    @Override
    public void setRequireActivePet(boolean value, String actor) {
        this.requireActivePet = value;
        LOGGER.info("[RankQuest] require-active-pet = {} boi {}", value, actor);
    }

    public Set<String> allowedCategories() {
        return Set.copyOf(allowedCategories);
    }

    @Override
    public void setActivePetResolver(Function<UUID, String> resolver) {
        this.activePetResolver = resolver == null ? uuid -> null : resolver;
    }

    // ---------------- provider ----------------

    @Override
    public void registerProvider(TaxModifierProvider provider) {
        if (provider == null) {
            throw new IllegalArgumentException("provider khong duoc null");
        }
        String id = provider.providerId();
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("provider phai co providerId");
        }
        providers.put(id, provider);
        LOGGER.info("[RankQuest] dang ky TaxModifierProvider '{}'", id);
    }

    @Override
    public void registerProvider(String providerId, TaxModifierProvider provider) {
        if (provider == null) {
            throw new IllegalArgumentException("provider khong duoc null");
        }
        String id = providerId == null || providerId.isBlank() ? provider.providerId() : providerId;
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("providerId khong hop le");
        }
        providers.put(id, provider);
        LOGGER.info("[RankQuest] dang ky TaxModifierProvider '{}'", id);
    }

    @Override
    public void unregisterProvider(String providerId) {
        if (providerId == null) {
            return;
        }
        if (providers.remove(providerId) != null) {
            LOGGER.info("[RankQuest] go TaxModifierProvider '{}'", providerId);
        }
    }

    @Override
    public Set<String> providerIds() {
        return Set.copyOf(providers.keySet());
    }

    // ---------------- tinh toan ----------------

    @Override
    public Reduction reductionFor(UUID playerId, String playerName, String category,
                                  BigDecimal taxAmount) {
        BigDecimal tax = taxAmount == null ? BigDecimal.ZERO : taxAmount;
        if (tax.signum() <= 0 || !enabled) {
            return Reduction.none(tax);
        }
        String normalized = TaxCategory.normalize(category);
        if (TaxCategory.NONE.equals(normalized) || TaxCategory.isFee(normalized)
                || !categoryAllowed(normalized)) {
            return Reduction.none(tax);
        }
        if (providers.isEmpty()) {
            return Reduction.none(tax);
        }
        List<TaxModifier> candidates = new ArrayList<>();
        for (Map.Entry<String, TaxModifierProvider> entry : providers.entrySet()) {
            Collection<TaxModifier> modifiers;
            try {
                modifiers = entry.getValue().getModifiers(playerName, playerId);
            } catch (RuntimeException e) {
                LOGGER.warn("[RankQuest] provider '{}' loi khi lay tax modifier: {}",
                        entry.getKey(), e.toString());
                continue;
            }
            if (modifiers == null) {
                continue;
            }
            for (TaxModifier modifier : modifiers) {
                if (valid(modifier, normalized, playerId)) {
                    candidates.add(modifier);
                }
            }
        }
        if (candidates.isEmpty()) {
            return Reduction.none(tax);
        }
        // dedupe theo (category|modifierId) - giu modifier giam nhieu nhat
        Map<String, TaxModifier> unique = new LinkedHashMap<>();
        for (TaxModifier modifier : candidates) {
            TaxModifier existing = unique.get(modifier.key());
            if (existing == null
                    || modifier.reductionPercent().compareTo(existing.reductionPercent()) > 0) {
                unique.put(modifier.key(), modifier);
            }
        }
        List<TaxModifier> ordered = new ArrayList<>(unique.values());
        ordered.sort(Comparator
                .comparingInt(TaxModifier::priority).reversed()
                .thenComparing(TaxModifier::reductionPercent, Comparator.reverseOrder())
                .thenComparing(TaxModifier::modifierId));

        BigDecimal cap = maximumReduction.max(BigDecimal.ZERO).min(ONE);
        BigDecimal cumulative = BigDecimal.ZERO;
        List<TaxModifier> applied = new ArrayList<>();
        for (TaxModifier modifier : ordered) {
            if (cumulative.compareTo(cap) >= 0) {
                break;
            }
            BigDecimal remaining = cap.subtract(cumulative);
            BigDecimal take = modifier.reductionPercent().min(remaining);
            if (take.signum() <= 0) {
                continue;
            }
            cumulative = cumulative.add(take);
            applied.add(take.compareTo(modifier.reductionPercent()) == 0
                    ? modifier
                    : new TaxModifier(modifier.modifierId(), modifier.category(), take,
                    modifier.priority(), modifier.source(), modifier.active(), modifier.petId(),
                    modifier.requiresActivePet()));
        }
        if (applied.isEmpty()) {
            return Reduction.none(tax);
        }
        BigDecimal reduction = tax.multiply(cumulative).setScale(2, RoundingMode.HALF_UP);
        if (reduction.compareTo(tax) > 0) {
            reduction = tax;
        }
        BigDecimal finalTax = tax.subtract(reduction);
        if (finalTax.signum() < 0) {
            finalTax = BigDecimal.ZERO;
        }
        return new Reduction(cumulative, reduction, finalTax, List.copyOf(applied));
    }

    private boolean valid(TaxModifier modifier, String normalizedCategory, UUID playerId) {
        if (modifier == null || !modifier.active()) {
            return false;
        }
        if (!normalizedCategory.equals(TaxCategory.normalize(modifier.category()))) {
            return false;
        }
        if (modifier.reductionPercent().signum() <= 0) {
            return false;
        }
        if (modifier.requiresActivePet() && requireActivePet && modifier.petId() != null) {
            String active;
            try {
                active = activePetResolver.apply(playerId);
            } catch (RuntimeException e) {
                LOGGER.warn("[RankQuest] khong kiem tra duoc pet active: {}", e.toString());
                return false;
            }
            if (active == null || !active.equals(modifier.petId())) {
                return false;
            }
        }
        return true;
    }

    private static String percentText(BigDecimal value) {
        return value.multiply(BigDecimal.valueOf(100)).stripTrailingZeros().toPlainString();
    }

    /** Danh sach thu tu uu tien (chi de log/test). */
    public List<String> describe() {
        List<String> out = new ArrayList<>();
        out.add("enabled=" + enabled);
        out.add("max=" + percentText(maximumReduction) + "%");
        out.add("require_active_pet=" + requireActivePet);
        out.add("providers=" + new LinkedHashSet<>(providers.keySet()));
        out.add("categories=" + new LinkedHashSet<>(allowedCategories));
        return out;
    }
}
