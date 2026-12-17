package com.rankquest.economyshop;

import com.rankquest.util.PointAmount;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Lập kế hoạch bán vật phẩm bên trong Shulker Box mà không sửa ItemStack gốc.
 *
 * <ul>
 *   <li>Chỉ bán ItemStack con "sạch" có giá bán &gt; 0 trong cấu hình.</li>
 *   <li>Mọi vật phẩm không bán được được giữ nguyên, kể cả Data Components.</li>
 *   <li>Bản thân Shulker Box (kể cả lồng bên trong) không bao giờ bị bán/xóa.</li>
 *   <li>Shulker Box lồng nhau xử lý đệ quy tối đa {@link #MAX_NESTING_DEPTH} lớp.</li>
 * </ul>
 */
public final class ShulkerSellEngine {
    public static final int MAX_NESTING_DEPTH = 8;
    private static final int CONTAINER_SLOTS = 27;

    private final EconomyShopConfig config;

    public ShulkerSellEngine(EconomyShopConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    public record Plan(boolean valid, String error, BigDecimal total, int soldCount,
                       Map<String, Integer> soldByItem, ItemStack updatedShulker) {
        public boolean hasSale() {
            return valid && soldCount > 0 && total.signum() > 0;
        }

        public static Plan invalid(String error) {
            return new Plan(false, error, BigDecimal.ZERO, 0, Map.of(), null);
        }
    }

    private static final class ContentPlan {
        BigDecimal total = BigDecimal.ZERO;
        int soldCount;
        final Map<String, Integer> soldByItem = new LinkedHashMap<>();
        final List<ItemStack> remainingSlots = new ArrayList<>(CONTAINER_SLOTS);
        boolean changed;
    }

    public Plan plan(ItemStack shulker) {
        if (shulker == null || shulker.isEmpty() || shulker.getCount() <= 0) {
            return Plan.invalid("Shulker box không hợp lệ.");
        }
        if (!SellSupport.isShulker(shulker)) {
            return Plan.invalid("Vật phẩm không phải Shulker Box.");
        }
        try {
            ItemStack updated = shulker.copy();
            ContentPlan content = processContainer(updated, 0);
            if (content.changed) {
                applyContents(updated, content.remainingSlots);
            }
            return new Plan(true, null, PointAmount.normalize(content.total),
                    content.soldCount,
                    Collections.unmodifiableMap(new LinkedHashMap<>(content.soldByItem)),
                    updated);
        } catch (Throwable t) {
            return Plan.invalid("Dữ liệu Shulker Box không hợp lệ.");
        }
    }

    private ContentPlan processContainer(ItemStack shulker, int depth) {
        ContentPlan result = new ContentPlan();
        ItemContainerContents contents = shulker.get(DataComponents.CONTAINER);
        if (contents == null) {
            return result;
        }
        NonNullList<ItemStack> slots = NonNullList.withSize(CONTAINER_SLOTS, ItemStack.EMPTY);
        contents.copyInto(slots);
        for (int i = 0; i < CONTAINER_SLOTS; i++) {
            ItemStack inner = slots.get(i);
            if (inner == null || inner.isEmpty() || inner.getCount() <= 0) {
                result.remainingSlots.add(ItemStack.EMPTY);
                continue;
            }
            if (SellSupport.isShulker(inner)) {
                ItemStack nested = inner.copy();
                if (depth + 1 < MAX_NESTING_DEPTH) {
                    ContentPlan nestedPlan = processContainer(nested, depth + 1);
                    if (nestedPlan.changed) {
                        applyContents(nested, nestedPlan.remainingSlots);
                        merge(result, nestedPlan);
                        result.changed = true;
                    }
                }
                // Không bao giờ bán hoặc xóa bản thân Shulker Box lồng nhau.
                result.remainingSlots.add(nested);
                continue;
            }

            BigDecimal price = config.sellPriceForShulkerContent(inner);
            if (price != null && price.signum() > 0) {
                int count = inner.getCount();
                result.total = result.total.add(price.multiply(BigDecimal.valueOf(count)));
                result.soldCount += count;
                result.soldByItem.merge(SellSupport.registryId(inner), count, Integer::sum);
                result.remainingSlots.add(ItemStack.EMPTY);
                result.changed = true;
            } else {
                result.remainingSlots.add(inner.copy());
            }
        }
        return result;
    }

    private static void merge(ContentPlan target, ContentPlan child) {
        target.total = target.total.add(child.total);
        target.soldCount += child.soldCount;
        for (Map.Entry<String, Integer> entry : child.soldByItem.entrySet()) {
            target.soldByItem.merge(entry.getKey(), entry.getValue(), Integer::sum);
        }
    }

    private static void applyContents(ItemStack shulker, List<ItemStack> remainingSlots) {
        List<ItemStack> copy = new ArrayList<>(CONTAINER_SLOTS);
        for (int i = 0; i < CONTAINER_SLOTS; i++) {
            ItemStack stack = i < remainingSlots.size() ? remainingSlots.get(i) : ItemStack.EMPTY;
            copy.add(stack == null ? ItemStack.EMPTY : stack.copy());
        }
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(copy));
    }
}
