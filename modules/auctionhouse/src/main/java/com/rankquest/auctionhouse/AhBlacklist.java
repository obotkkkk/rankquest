package com.rankquest.auctionhouse;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Blacklist item + adapter cho module khác đăng ký quy tắc (spec XIV).
 *
 * <p>Component-based: đổi tên/lore KHÔNG thể lách vì custom data component
 * không bị mất khi rename (Pet Key, Point Card của gachapet mang key {@code gp:item_type}).</p>
 */
public final class AhBlacklist {

    /** Quy tắc do module khác đăng ký (id, mo ta, ham kiem tra). */
    public interface TradeRule {
        String ruleId();

        /** true = TỪ CHỐI bán item này. */
        boolean blocks(ItemStack stack);
    }

    private final AhConfig cfg;
    private final List<TradeRule> externalRules = new ArrayList<>();

    public AhBlacklist(AhConfig cfg) {
        this.cfg = cfg;
    }

    /** Adapter cho module khác (gachapet, pet...): đăng ký quy tắc cấm giao dịch. */
    public synchronized void registerRule(TradeRule rule) {
        if (rule != null && rule.ruleId() != null && externalRules.stream().noneMatch(r -> r.ruleId().equals(rule.ruleId()))) {
            externalRules.add(rule);
        }
    }

    public synchronized void unregisterRule(String ruleId) {
        externalRules.removeIf(r -> r.ruleId().equals(ruleId));
    }

    public synchronized List<String> externalRuleIds() {
        return externalRules.stream().map(TradeRule::ruleId).toList();
    }

    /** Kiem tra server-side TRUOC khi nhan item va TRUOC khi giao item. */
    public BlockReason check(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new BlockReason("empty", "Không có vật phẩm");
        }
        String id = itemId(stack);
        if (cfg.block_admin_items && id.endsWith("command_block")) {
            return new BlockReason("admin", "Vật phẩm quản trị bị cấm");
        }
        for (String blocked : cfg.blocked_item_ids) {
            if (id.equalsIgnoreCase(blocked.trim())) {
                return new BlockReason("item_id", "Loại vật phẩm này bị cấm bán");
            }
        }
        var customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData != null) {
            CompoundTag tag = customData.copyTag();
            for (String key : cfg.blocked_components) {
                if (tag.contains(key)) {
                    return new BlockReason("component:" + key,
                            "Vật phẩm soulbound / khóa - không thể giao dịch");
                }
            }
            // UUID-locked: bat ky custom tag chua "owner"/"uuid" value dang UUID
            if (cfg.blocked_uuid_locked && hasOwnerUuidTag(tag)) {
                return new BlockReason("uuid_locked", "Vật phẩm khóa theo người chơi - không thể giao dịch");
            }
        }
        String name = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
        for (String keyword : cfg.blocked_name_keywords) {
            if (keyword != null && !keyword.isBlank() && name.contains(keyword.toLowerCase(Locale.ROOT))) {
                return new BlockReason("keyword", "Tên vật phẩm nằm trong danh sách cấm");
            }
        }
        for (TradeRule rule : externalRules) {
            try {
                if (rule.blocks(stack)) {
                    return new BlockReason("rule:" + rule.ruleId(), "Bị chặn bởi quy tắc module");
                }
            } catch (RuntimeException ignored) {
            }
        }
        return null;
    }

    private static boolean hasOwnerUuidTag(CompoundTag tag) {
        for (String key : tag.keySet()) {
            String lower = key.toLowerCase(Locale.ROOT);
            String value = tag.getString(key).orElse("");
            if ((lower.contains("owner") || lower.contains("uuid")) && value.length() == 36) {
                return true;
            }
        }
        return false;
    }

    public static String itemId(ItemStack stack) {
        Identifier id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id == null ? "unknown" : id.toString();
    }

    public record BlockReason(String rule, String message) {}
}
