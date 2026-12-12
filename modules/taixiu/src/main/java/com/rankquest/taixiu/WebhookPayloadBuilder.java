package com.rankquest.taixiu;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

public final class WebhookPayloadBuilder implements TaiXiuEventPublisher {

    public static final int MAX_PAYLOAD_BYTES = 16 * 1024;
    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .serializeNulls()
            .create();

    private final Supplier<WebhookConfig> configSupplier;

    public WebhookPayloadBuilder(Supplier<WebhookConfig> configSupplier) {
        this.configSupplier = Objects.requireNonNull(configSupplier);
    }

    @Override
    public boolean enabledFor(String event) {
        WebhookConfig config = validConfig();
        return config.enabled && config.events.contains(eventKey(event));
    }

    public String testPayload(String eventId, long sentAt) {
        JsonObject root = new JsonObject();
        WebhookConfig config = validConfig();
        if ("discord".equals(config.format)) {
            root.addProperty("username", truncate(config.username, 80));
            root.addProperty("content", "RankQuest Tai Xiu webhook test");
            JsonObject allowedMentions = new JsonObject();
            allowedMentions.add("parse", new JsonArray());
            root.add("allowed_mentions", allowedMentions);
        } else {
            root.addProperty("message", "RankQuest Tai Xiu webhook test");
            root.addProperty("schema", 1);
            root.addProperty("event", "test");
            root.addProperty("eventId", eventId);
            root.addProperty("sentAt", sentAt);
        }
        return checkedSize(GSON.toJson(root));
    }

    private static JsonObject jsonSession(String event,
                                          TaiXiuRepository.SessionRecord session,
                                          List<TaiXiuRepository.BetRecord> bets,
                                          WebhookConfig config) {
        JsonObject value = new JsonObject();
        value.addProperty("id", session.id());
        value.addProperty("state", session.state());
        value.addProperty("seedHash", session.seedHash());
        if ("session.opened".equals(event)) {
            value.add("seedRevealed", null);
            value.addProperty("openedAt", session.createdAt());
            return value;
        }
        if ("session.voided".equals(event)) {
            return value;
        }
        if (!"session.settled".equals(event) || !"SETTLED".equals(session.state())
                || session.seedRevealed() == null) {
            throw new IllegalArgumentException("Invalid settled webhook session");
        }

        JsonArray dice = new JsonArray();
        dice.add(session.dice1());
        dice.add(session.dice2());
        dice.add(session.dice3());
        value.add("dice", dice);
        value.addProperty("total", session.total());
        value.addProperty("outcome", session.result());
        value.addProperty("seedRevealed", session.seedRevealed());
        value.addProperty("adminOverride", session.adminOverride());
        value.addProperty("openedAt", session.createdAt());
        value.addProperty("resultedAt", session.resultedAt());
        value.addProperty("settledAt", session.settledAt());

        if (config.includePools) {
            List<TaiXiuRepository.BetRecord> tai = bets.stream()
                    .filter(bet -> "TAI".equals(bet.side()))
                    .toList();
            List<TaiXiuRepository.BetRecord> xiu = bets.stream()
                    .filter(bet -> "XIU".equals(bet.side()))
                    .toList();
            value.addProperty("betCountTai", tai.size());
            value.addProperty("betCountXiu", xiu.size());
            value.addProperty("poolTai", sumAmounts(tai));
            value.addProperty("poolXiu", sumAmounts(xiu));
        }
        if (config.includeWinners) {
            JsonArray winners = new JsonArray();
            bets.stream()
                    .filter(bet -> "PAID".equals(bet.status()) && bet.payout() > 0)
                    .sorted(Comparator.comparingLong(TaiXiuRepository.BetRecord::payout).reversed()
                            .thenComparing(TaiXiuRepository.BetRecord::playerName,
                                    String.CASE_INSENSITIVE_ORDER))
                    .limit(5)
                    .forEach(bet -> {
                        JsonObject winner = new JsonObject();
                        winner.addProperty("name", bet.playerName());
                        winner.addProperty("payout", bet.payout());
                        winners.add(winner);
                    });
            value.add("winners", winners);
        }
        return value;
    }

    private static JsonObject discordSession(String event,
                                             TaiXiuRepository.SessionRecord session,
                                             List<TaiXiuRepository.BetRecord> bets,
                                             WebhookConfig config) {
        JsonObject root = new JsonObject();
        root.addProperty("username", truncate(config.username, 80));
        JsonObject allowedMentions = new JsonObject();
        allowedMentions.add("parse", new JsonArray());
        root.add("allowed_mentions", allowedMentions);

        JsonObject embed = new JsonObject();
        embed.addProperty("title", truncate("Phiên #" + session.id(), 256));
        JsonArray fields = new JsonArray();
        if ("session.opened".equals(event)) {
            embed.addProperty("description", "Phiên mới đã mở.");
            addField(fields, "Seed hash", code(session.seedHash()), false);
        } else if ("session.voided".equals(event)) {
            embed.addProperty("description", "Phiên đã hủy.");
            addField(fields, "Trạng thái", "VOID", true);
            addField(fields, "Seed hash", code(session.seedHash()), false);
        } else if ("session.settled".equals(event) && "SETTLED".equals(session.state())
                && session.seedRevealed() != null) {
            embed.addProperty("description", truncate(
                    "Kết quả: " + outcomeVietnamese(session.result()) + " — "
                            + session.dice1() + ", " + session.dice2() + ", " + session.dice3()
                            + " (tổng " + session.total() + ")",
                    4_096));
            addField(fields, "Seed hash", code(session.seedHash()), false);
            addField(fields, "Seed đã công bố", code(session.seedRevealed()), false);
            if (session.adminOverride()) {
                addField(fields, "Ghi chú", "CAN THIỆP ADMIN", false);
            }
            if (config.includePools) {
                long poolTai = sumAmounts(bets.stream()
                        .filter(bet -> "TAI".equals(bet.side())).toList());
                long poolXiu = sumAmounts(bets.stream()
                        .filter(bet -> "XIU".equals(bet.side())).toList());
                addField(fields, "Tổng cược",
                        "Tài: " + poolTai + " (" + countSide(bets, "TAI") + ")\n"
                                + "Xỉu: " + poolXiu + " (" + countSide(bets, "XIU") + ")", false);
            }
            if (config.includeWinners) {
                String winners = bets.stream()
                        .filter(bet -> "PAID".equals(bet.status()) && bet.payout() > 0)
                        .sorted(Comparator.comparingLong(TaiXiuRepository.BetRecord::payout).reversed()
                                .thenComparing(TaiXiuRepository.BetRecord::playerName,
                                        String.CASE_INSENSITIVE_ORDER))
                        .limit(5)
                        .map(bet -> safeDiscordText(bet.playerName()) + ": " + bet.payout())
                        .reduce((first, second) -> first + "\n" + second)
                        .orElse("Không có người thắng.");
                addField(fields, "Người thắng nhiều nhất", winners, false);
            }
        } else {
            throw new IllegalArgumentException("Invalid webhook event state");
        }
        embed.add("fields", fields);
        embed.addProperty("color", 0xE0A526);
        JsonArray embeds = new JsonArray();
        embeds.add(embed);
        root.add("embeds", embeds);
        return root;
    }

    private WebhookConfig validConfig() {
        WebhookConfig config = Objects.requireNonNull(configSupplier.get());
        config.validate();
        return config;
    }

    private static int countSide(List<TaiXiuRepository.BetRecord> bets, String side) {
        return (int) bets.stream().filter(bet -> side.equals(bet.side())).count();
    }

    private static long sumAmounts(List<TaiXiuRepository.BetRecord> bets) {
        long total = 0;
        for (TaiXiuRepository.BetRecord bet : bets) {
            total = Math.addExact(total, bet.amount());
        }
        return total;
    }

    private static String eventKey(String event) {
        return switch (event) {
            case "session.opened" -> "opened";
            case "session.settled" -> "settled";
            case "session.voided" -> "voided";
            default -> "";
        };
    }

    private static void addField(JsonArray fields, String name, String value, boolean inline) {
        JsonObject field = new JsonObject();
        field.addProperty("name", truncate(name, 256));
        field.addProperty("value", truncate(value, 1_024));
        field.addProperty("inline", inline);
        fields.add(field);
    }

    private static String code(String value) {
        return "`" + value + "`";
    }

    private static String outcomeVietnamese(String outcome) {
        return switch (outcome) {
            case "TAI" -> "TÀI";
            case "XIU" -> "XỈU";
            case "SPECIAL" -> "SPECIAL";
            default -> "KẾT QUẢ";
        };
    }

    private static String safeDiscordText(String value) {
        return truncate(value.replace("@", "＠")
                .replace("<", "‹")
                .replace(">", "›")
                .replace("*", "\\*")
                .replace("_", "\\_")
                .replace("`", "\\`")
                .replace("|", "\\|"), 32);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    static String checkedSize(String payload) {
        if (payload.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Webhook payload exceeds 16 KiB");
        }
        return payload;
    }

    @Override
    public String payload(String event, String eventId, TaiXiuRepository.SessionRecord session,
                          List<TaiXiuRepository.BetRecord> bets, long sentAt) {
        WebhookConfig config = validConfig();
        if (!config.enabled || !config.events.contains(eventKey(event))) {
            throw new IllegalStateException("Webhook event is not enabled");
        }
        if ("discord".equals(config.format)) {
            return checkedSize(GSON.toJson(discordSession(event, session, bets, config)));
        }
        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        root.addProperty("event", event);
        root.addProperty("eventId", eventId);
        root.addProperty("sentAt", sentAt);
        root.add("session", jsonSession(event, session, bets, config));
        return checkedSize(GSON.toJson(root));
    }
}
