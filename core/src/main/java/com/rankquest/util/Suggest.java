package com.rankquest.util;

import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;

import java.util.ArrayList;
import java.util.List;

/** Goi y ten nguoi choi (tab-completion) cho cac lenh can tham so ten. */
public final class Suggest {

    private Suggest() {
    }

    /** Tat ca nguoi dang online. */
    public static SuggestionProvider<CommandSourceStack> players() {
        return (ctx, builder) -> {
            List<String> names = new ArrayList<>();
            try {
                ctx.getSource().getServer().getPlayerList().getPlayers()
                        .forEach(p -> names.add(p.getScoreboardName()));
            } catch (RuntimeException ignored) {
                // server chua san sang
            }
            for (String name : names) {
                builder.suggest(name);
            }
            return builder.buildFuture();
        };
    }

    /** Goi y them danh sach ten cho truoc (vd. ten offline). */
    public static SuggestionProvider<CommandSourceStack> playersOr(List<String> extra) {
        return (ctx, builder) -> {
            List<String> names = new ArrayList<>(extra);
            try {
                ctx.getSource().getServer().getPlayerList().getPlayers()
                        .forEach(p -> names.add(p.getScoreboardName()));
            } catch (RuntimeException ignored) {
                // ignore
            }
            for (String name : names) {
                builder.suggest(name);
            }
            return builder.buildFuture();
        };
    }
}
