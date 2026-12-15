package com.rankquest.thachdau;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Render va kiem tra placeholder cua bo tin nhan (thuan Java). */
public final class DuelMessages {

    /** Cac placeholder duoc ho tro trong messages. */
    public static final Set<String> PLACEHOLDERS = Set.of(
            "challenger", "challenged", "opponent", "amount", "balance", "prize", "stake",
            "winner", "loser", "reason", "seconds", "time", "min", "max", "fee", "duration",
            "state");

    private static final Pattern TOKEN = Pattern.compile("\\{([a-zA-Z0-9_]+)}");

    private DuelMessages() {
    }

    /** Thay {ten} bang gia tri tuong ung; placeholder la hoac thieu thi giu nguyen. */
    public static String render(String template, Map<String, String> vars) {
        if (template == null || template.isEmpty() || vars == null || vars.isEmpty()) {
            return template;
        }
        String out = template;
        for (Map.Entry<String, String> entry : vars.entrySet()) {
            String value = entry.getValue();
            if (entry.getKey() == null || value == null) {
                continue;
            }
            out = out.replace("{" + entry.getKey() + "}", value);
        }
        return out;
    }

    /** Cac placeholder co trong template nhung khong nam trong {@link #PLACEHOLDERS}. */
    public static List<String> unknownPlaceholders(String template) {
        if (template == null || template.isEmpty()) {
            return List.of();
        }
        Set<String> unknown = new LinkedHashSet<>();
        Matcher matcher = TOKEN.matcher(template);
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!PLACEHOLDERS.contains(name)) {
                unknown.add(name);
            }
        }
        return new ArrayList<>(unknown);
    }

    /** Kiem tra ca bo tin nhan, tra ve canh bao cho placeholder khong ho tro. */
    public static List<String> validate(ThachDauConfig.Messages messages) {
        List<String> warnings = new ArrayList<>();
        if (messages == null) {
            return List.of("messages trong");
        }
        for (Field field : ThachDauConfig.Messages.class.getFields()) {
            if (field.getType() != String.class) {
                continue;
            }
            try {
                Object value = field.get(messages);
                if (!(value instanceof String text)) {
                    continue;
                }
                for (String unknown : unknownPlaceholders(text)) {
                    warnings.add("messages." + field.getName() + " dung placeholder khong ho tro: {"
                            + unknown + "}");
                }
            } catch (IllegalAccessException ignored) {
                // truong khong doc duoc: normalize() da canh bao
            }
        }
        return warnings;
    }
}
