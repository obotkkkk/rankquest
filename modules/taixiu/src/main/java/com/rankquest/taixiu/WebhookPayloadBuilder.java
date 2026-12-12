package com.rankquest.taixiu;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class WebhookPayloadBuilder implements TaiXiuEventPublisher {

    public static final int MAX_PAYLOAD_BYTES = 16 * 1024;
    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .serializeNulls()
            .create();

    private final Supplier<WebhookConfig> configSupplier;
    private final BooleanSupplier exposeSeed;

    public WebhookPayloadBuilder(Supplier<WebhookConfig> configSupplier) {
        this(configSupplier, () -> false);
    }

    public WebhookPayloadBuilder(Supplier<WebhookConfig> configSupplier,
                                 BooleanSupplier exposeSeed) {
        this.configSupplier = Objects.requireNonNull(configSupplier);
        this.exposeSeed = Objects.requireNonNull(exposeSeed);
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
                                          WebhookConfig config,
                                          boolean exposeSeed) {
        JsonObject value = new JsonObject();
        value.addProperty("id", session.id());
        value.addProperty("state", session.state());
        if (exposeSeed) {
            value.addProperty("seedHash", session.seedHash());
        }
        if ("session.opened".equals(event)) {
            if (exposeSeed) {
                value.add("seedRevealed", null);
            }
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
                                             WebhookConfig config,
                                             boolean exposeSeed) {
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
            if (exposeSeed) {
                addField(fields, "Seed hash", code(session.seedHash()), false);
            }
        } else if ("session.voided".equals(event)) {
            embed.addProperty("description", "Phiên đã hủy.");
            addField(fields, "Trạng thái", "VOID", true);
            if (exposeSeed) {
                addField(fields, "Seed hash", code(session.seedHash()), false);
            }
        } else if ("session.settled".equals(event) && "SETTLED".equals(session.state())
                && session.seedRevealed() != null) {
            embed.addProperty("description", truncate(
                    "Kết quả: " + outcomeVietnamese(session.result()) + " — "
                            + session.dice1() + ", " + session.dice2() + ", " + session.dice3()
                            + " (tổng " + session.total() + ")",
                    4_096));
            if (exposeSeed) {
                addField(fields, "Seed hash", code(session.seedHash()), false);
            }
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
            case "session.predetermined" -> "predetermined";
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

    /**
     * Ket qua chot luc mo phien. Chi gui cho endpoint tin cay: payload nay tiet lo ket qua
     * truoc khi dong cuoc.
     */
    @Override
    public String predeterminedPayload(String eventId, TaiXiuRepository.SessionRecord session,
                                       ProvablyFair.Dice dice, long sentAt) {
        WebhookConfig config = validConfig();
        if (!config.enabled || !config.events.contains("predetermined")) {
            throw new IllegalStateException("Webhook event is not enabled");
        }
        boolean expose = exposeSeed.getAsBoolean();
        if ("discord".equals(config.format)) {
            JsonObject root = new JsonObject();
            root.addProperty("username", truncate(config.username, 80));
            JsonObject allowedMentions = new JsonObject();
            allowedMentions.add("parse", new JsonArray());
            root.add("allowed_mentions", allowedMentions);
            JsonObject embed = new JsonObject();
            embed.addProperty("title", truncate("Phiên #" + session.id(), 256));
            embed.addProperty("description", truncate("Kết quả chốt khi mở phiên: "
                    + outcomeVietnamese(dice.outcome().name()) + " — " + dice.first() + ", "
                    + dice.second() + ", " + dice.third() + " (tổng " + dice.total() + ")",
                    4_096));
            JsonArray fields = new JsonArray();
            addField(fields, "Đóng cược", "sau khi hết giờ đặt cược", true);
            if (expose) {
                addField(fields, "Seed hash", code(session.seedHash()), false);
            }
            embed.add("fields", fields);
            embed.addProperty("color", 0xE0A526);
            JsonArray embeds = new JsonArray();
            embeds.add(embed);
            root.add("embeds", embeds);
            return checkedSize(GSON.toJson(root));
        }

        JsonObject value = new JsonObject();
        value.addProperty("id", session.id());
        value.addProperty("state", session.state());
        JsonArray diceArray = new JsonArray();
        diceArray.add(dice.first());
        diceArray.add(dice.second());
        diceArray.add(dice.third());
        value.add("dice", diceArray);
        value.addProperty("total", dice.total());
        value.addProperty("outcome", dice.outcome().name());
        value.addProperty("openedAt", session.createdAt());
        value.addProperty("closesAt", session.closesAt());
        value.addProperty("lockAt", session.lockAt());
        if (expose) {
            value.addProperty("seedHash", session.seedHash());
        }
        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        root.addProperty("event", "session.predetermined");
        root.addProperty("eventId", eventId);
        root.addProperty("sentAt", sentAt);
        root.add("session", value);
        return checkedSize(GSON.toJson(root));
    }

    @Override
    public String payload(String event, String eventId, TaiXiuRepository.SessionRecord session,
                          List<TaiXiuRepository.BetRecord> bets, long sentAt) {
        WebhookConfig config = validConfig();
        if (!config.enabled || !config.events.contains(eventKey(event))) {
            throw new IllegalStateException("Webhook event is not enabled");
        }
        boolean expose = exposeSeed.getAsBoolean();
        if ("discord".equals(config.format)) {
            return checkedSize(GSON.toJson(discordSession(event, session, bets, config, expose)));
        }
        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        root.addProperty("event", event);
        root.addProperty("eventId", eventId);
        root.addProperty("sentAt", sentAt);
        root.add("session", jsonSession(event, session, bets, config, expose));
        return checkedSize(GSON.toJson(root));
    }
}
