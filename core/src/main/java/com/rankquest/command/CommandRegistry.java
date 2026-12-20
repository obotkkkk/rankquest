package com.rankquest.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.lang.ref.WeakReference;

/**
 * Cho phep nhieu mod cung gop lenh vao mot root ma khong dang ky trung.
 *
 * - Lenh nguoi choi: addPlayer(...)  -> /me, /quest, /top, /rank, /gacha, /ticket, /magicshop...
 * - Lenh quan tri:  addRqGroup("admin", b -> b.then(...)) -> gop duoc tu nhieu module.
 *
 * Moi module goi trong onInitialize() cua no; core install() khi server dang ky command.
 */
public final class CommandRegistry {

    private static final List<LiteralArgumentBuilder<CommandSourceStack>> PLAYER = new ArrayList<>();
    private static final Map<String, List<Consumer<LiteralArgumentBuilder<CommandSourceStack>>>> RQ_GROUPS =
            new LinkedHashMap<>();
    private static WeakReference<CommandDispatcher<CommandSourceStack>> LAST_DISPATCHER =
            new WeakReference<>(null);

    private CommandRegistry() {
    }

    public static void addPlayer(LiteralArgumentBuilder<CommandSourceStack> node) {
        String literal = node.getLiteral();
        boolean exists = PLAYER.stream().anyMatch(existing -> literal.equals(existing.getLiteral()));
        if (!exists) {
            PLAYER.add(node);
        }
    }

    public static void addRqGroup(String name, Consumer<LiteralArgumentBuilder<CommandSourceStack>> filler) {
        RQ_GROUPS.computeIfAbsent(name, k -> new ArrayList<>()).add(filler);
    }

    /** Tên các nhóm lệnh ĐÃ đăng ký (thứ tự đăng ký) - dùng cho /rq help tổng. */
    public static synchronized java.util.List<String> groupNames() {
        return List.copyOf(RQ_GROUPS.keySet());
    }

    public static synchronized void install(CommandDispatcher<CommandSourceStack> dispatcher) {
        CommandDispatcher<CommandSourceStack> last = LAST_DISPATCHER.get();
        if (dispatcher == last) {
            return;
        }
        LAST_DISPATCHER = new WeakReference<>(dispatcher);

        for (LiteralArgumentBuilder<CommandSourceStack> node : PLAYER) {
            dispatcher.register(node);
        }

        LiteralArgumentBuilder<CommandSourceStack> rq =
                LiteralArgumentBuilder.literal("rq");
        RQ_GROUPS.forEach((name, fillers) -> {
            LiteralArgumentBuilder<CommandSourceStack> group =
                    LiteralArgumentBuilder.literal(name);
            for (Consumer<LiteralArgumentBuilder<CommandSourceStack>> filler : fillers) {
                filler.accept(group);
            }
            rq.then(group);
        });
        dispatcher.register(rq);
    }
}
