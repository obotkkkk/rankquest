package com.rankquest.cosmetic;

import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import net.fabricmc.api.ModInitializer;
import net.minecraft.commands.Commands;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** rankquest-cosmetic: Skin vu khi (kiem), skin giap, kill message, magic shop. */
public final class RankQuestCosmetic implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    @Override
    public void onInitialize() {
        CommandRegistry.addPlayer(Commands.literal("magicshop")
                .executes(ctx -> Message.soon(ctx.getSource(), "/magicshop", "P6")));
        CommandRegistry.addRqGroup("test", group -> {
            var give = Commands.literal("give");
            for (SkinCatalog.Skin skin : SkinCatalog.all()) {
                give.then(Commands.literal(skin.id()).executes(ctx -> giveSkin(ctx.getSource(), skin)));
            }
            group.then(give);
            group.then(Commands.literal("skins").executes(ctx -> listSkins(ctx.getSource())));
        });

        LOGGER.info("[RankQuest] module cosmetic da nap");
    }

    private static int giveSkin(net.minecraft.commands.CommandSourceStack source, SkinCatalog.Skin skin) {
        Message.line(source, "§7Nhận skin (P6 sẽ tự động hoá):");
        Message.line(source, "§e" + skin.giveCommand());
        Message.line(source, "§8Không thấy đổi hình? Chưa cài RankQuest_ResourcePack.zip.");
        return 1;
    }

    private static int listSkins(net.minecraft.commands.CommandSourceStack source) {
        Message.line(source, "§6§lRankQuest §7- danh sách skin (" + SkinCatalog.all().size() + ")");
        for (SkinCatalog.Skin skin : SkinCatalog.all()) {
            Message.line(source, "§e" + skin.id() + " §7- §f" + skin.name() + " §8(" + skin.type().label() + ")");
        }
        return 1;
    }
}
