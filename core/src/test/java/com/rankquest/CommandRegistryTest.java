package com.rankquest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.rankquest.command.CommandRegistry;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandRegistryTest {

    @Test
    void haiDispatcherLienTiepKhongLapNode() {
        CommandDispatcher<CommandSourceStack> first = new CommandDispatcher<>();
        CommandDispatcher<CommandSourceStack> second = new CommandDispatcher<>();

        CommandRegistry.addPlayer(LiteralArgumentBuilder.literal("rqtest_balance"));
        CommandRegistry.addRqGroup("test",
                group -> group.then(LiteralArgumentBuilder.literal("one")));
        CommandRegistry.install(first);
        CommandRegistry.install(second);

        assertTrue(first.getRoot().getChild("rqtest_balance") != null);
        assertTrue(second.getRoot().getChild("rqtest_balance") != null);
        assertTrue(second.getRoot().getChild("rq") != null);
        assertTrue(second.getRoot().getChild("rq").getChild("test") != null);
    }
}
