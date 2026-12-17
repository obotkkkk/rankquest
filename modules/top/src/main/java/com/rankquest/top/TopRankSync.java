package com.rankquest.top;

import com.rankquest.util.NameKey;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Lập kế hoạch cấp/thu rank TOP từ snapshot bảng xếp hạng (thuần, dễ test). */
final class TopRankSync {

    enum Kind {
        REVOKE,
        SET_HOLDER,
        BROADCAST,
        GRANT
    }

    record Action(Kind kind, String category, int position, String playerName) {
    }

    private TopRankSync() {
    }

    static List<Action> plan(String[] categories, Map<String, List<TopStats.Entry>> tops,
                             Map<String, String> holders) {
        List<Action> actions = new ArrayList<>();
        Map<String, String> current = new HashMap<>(holders == null ? Map.of() : holders);
        for (String category : categories) {
            List<TopStats.Entry> top = tops == null ? List.of() : tops.getOrDefault(category, List.of());
            Set<String> newNames = new HashSet<>();
            for (TopStats.Entry entry : top) {
                newNames.add(NameKey.of(entry.name()));
            }
            // Ai roi khoi top 3 -> thu rank va xoa holder.
            for (int pos = 1; pos <= 3; pos++) {
                String key = category + ":" + pos;
                String oldHolder = current.get(key);
                if (oldHolder != null && !newNames.contains(NameKey.of(oldHolder))) {
                    actions.add(new Action(Kind.REVOKE, category, pos, oldHolder));
                    actions.add(new Action(Kind.SET_HOLDER, category, pos, null));
                    current.remove(key);
                }
            }
            // Ai dang trong top 3 -> cap rank (luon cap lai de tu phuc hoi neu thieu).
            for (int pos = 1; pos <= 3 && pos <= top.size(); pos++) {
                String newHolder = top.get(pos - 1).name();
                String key = category + ":" + pos;
                String oldHolder = current.get(key);
                boolean changed = oldHolder == null || !NameKey.same(oldHolder, newHolder);
                if (changed) {
                    actions.add(new Action(Kind.SET_HOLDER, category, pos, newHolder));
                    current.put(key, newHolder);
                    actions.add(new Action(Kind.BROADCAST, category, pos, newHolder));
                }
                actions.add(new Action(Kind.GRANT, category, pos, newHolder));
            }
        }
        return actions;
    }
}
