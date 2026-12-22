package com.rankquest.code;

import com.rankquest.api.RankQuestAPI;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Lưu/trả ItemStack qua SNBT (cùng cơ chế AuctionNbt của module shop) — item trong
 * code sống qua restart (lưu DB).
 */
public final class CodeItems {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private CodeItems() {
    }

    private static RegistryAccess registryAccess() {
        var server = RankQuestAPI.server();
        if (server == null) {
            throw new IllegalStateException("Server chưa sẵn sàng");
        }
        return server.registryAccess();
    }

    /** Danh sách item -> chuỗi SNBT (mỗi item 1 dòng, giữ nguyên thứ tự). */
    public static String encodeAll(List<ItemStack> items) {
        if (items == null || items.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try {
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registryAccess());
            for (ItemStack stack : items) {
                if (stack == null || stack.isEmpty()) {
                    continue;
                }
                Tag tag = ItemStack.CODEC.encodeStart(ops, stack)
                        .getOrThrow(error -> new IllegalArgumentException(error));
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(tag.toString());
            }
        } catch (RuntimeException e) {
            LOGGER.error("[Code] encode item lỗi: {}", e.toString());
        }
        return sb.toString();
    }

    /** Chuỗi SNBT -> danh sách item (dòng lỗi bị bỏ qua + cảnh báo, không crash). */
    public static List<ItemStack> decodeAll(String snbt) {
        List<ItemStack> out = new ArrayList<>();
        if (snbt == null || snbt.isBlank()) {
            return out;
        }
        try {
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registryAccess());
            for (String line : snbt.split("\n")) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    Tag tag = TagParser.parseCompoundFully(line);
                    ItemStack stack = ItemStack.CODEC.parse(ops, tag)
                            .getOrThrow(error -> new IllegalArgumentException(error));
                    if (!stack.isEmpty()) {
                        out.add(stack);
                    }
                } catch (Exception e) {
                    LOGGER.warn("[Code] bỏ qua 1 dòng item hỏng: {}", e.toString());
                }
            }
        } catch (RuntimeException e) {
            LOGGER.error("[Code] decode item lỗi: {}", e.toString());
        }
        return out;
    }
}
