package com.rankquest.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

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
    private static boolean installed = false;

    private CommandRegistry() {
    }

    public static void addPlayer(LiteralArgumentBuilder<CommandSourceStack> node) {
        PLAYER.add(node);
    }

    public static void addRqGroup(String name, Consumer<LiteralArgumentBuilder<CommandSourceStack>> filler) {
        RQ_GROUPS.computeIfAbsent(name, k -> new ArrayList<>()).add(filler);
    }

    public static synchronized void install(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (installed) {
            return;
        }
        installed = true;

        for (LiteralArgumentBuilder<CommandSourceStack> node : PLAYER) {
            dispatcher.register(node);
        }

        LiteralArgumentBuilder<CommandSourceStack> rq = Commands.literal("rq");
        RQ_GROUPS.forEach((name, fillers) -> {
            LiteralArgumentBuilder<CommandSourceStack> group = Commands.literal(name);
            for (Consumer<LiteralArgumentBuilder<CommandSourceStack>> filler : fillers) {
                filler.accept(group);
            }
            rq.then(group);
        });
        dispatcher.register(rq);
    }
}
