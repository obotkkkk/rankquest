package com.rankquest.rank;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.Locale;

/**
 * Hien rank canh ten nguoi choi (tab list + tren dau) bang SCOREBOARD TEAM.
 *
 * Day la cach duy nhat chay 100% phia server (vanilla client van thay), vi 1.21.11
 * khong con cho dat ten hien thi rieng cua player.
 */
public final class Nametag {

    private static final String TEAM_PREFIX = "rq_";

    private Nametag() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 40 != 0) {
                return;
            }
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                refresh(server, player);
            }
        });
    }

    /** Cap nhat team (=> prefix truoc ten) cho 1 nguoi choi. */
    public static void refresh(MinecraftServer server, ServerPlayer player) {
        if (server == null) {
            return;
        }
        String name = player.getScoreboardName();
        String prefix = "";
        try {
            prefix = RankQuestRank.manager().displayPrefix(name);
        } catch (RuntimeException ignored) {
            // core chua san sang
        }
        if (prefix == null) {
            prefix = "";
        }
        prefix = catNgan(prefix, 24);
        Scoreboard board = server.getScoreboard();
        String wanted = prefix.isBlank() ? null : teamNameFor(prefix);

        PlayerTeam current = board.getPlayersTeam(name);
        if (wanted == null) {
            if (current != null) {
                board.removePlayerFromTeam(name, current);
            }
            return;
        }
        if (current != null && current.getName().equals(wanted)) {
            return;
        }
        PlayerTeam team = board.getPlayerTeam(wanted);
        if (team == null) {
            team = board.addPlayerTeam(wanted);
            team.setPlayerPrefix(Component.literal(prefix));
            team.setNameTagVisibility(net.minecraft.world.scores.Team.Visibility.ALWAYS);
        }
        if (current != null) {
            board.removePlayerFromTeam(name, current);
        }
        board.addPlayerToTeam(name, team);
    }

    /** Team prefix toi da 24 ky tu (du cho dang "[Ten Rank]" + ma mau). */
    private static String catNgan(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length() && sb.length() < max - 2; i++) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < text.length()) {
                if (sb.length() + 2 > max - 2) {
                    break;
                }
                sb.append(c).append(text.charAt(++i));
                continue;
            }
            sb.append(c);
        }
        return sb + "§r";
    }

    /** Ten team <= 16 ky tu, on dinh theo prefix. */
    private static String teamNameFor(String prefix) {
        String hash = Integer.toHexString(prefix.hashCode()).toLowerCase(Locale.ROOT);
        String name = TEAM_PREFIX + hash;
        return name.length() > 16 ? name.substring(0, 16) : name;
    }
}
