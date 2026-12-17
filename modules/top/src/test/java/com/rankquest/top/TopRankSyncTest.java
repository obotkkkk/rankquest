package com.rankquest.top;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopRankSyncTest {
    private static final String[] CATS = {"point", "kill", "mine", "breed", "farm", "fish"};

    private static TopStats.Entry e(String name, long v) {
        return new TopStats.Entry(name, v);
    }

    @Test
    void emptyHoldersGrantsAndStoresTop3() {
        Map<String, List<TopStats.Entry>> tops = Map.of(
                "point", List.of(e("jok", 5000), e("alice", 3000), e("bob", 2000)));
        List<TopRankSync.Action> actions = TopRankSync.plan(CATS, tops, Map.of());

        long grants = actions.stream().filter(a -> a.kind() == TopRankSync.Kind.GRANT).count();
        long setHolders = actions.stream().filter(a -> a.kind() == TopRankSync.Kind.SET_HOLDER).count();
        long broadcasts = actions.stream().filter(a -> a.kind() == TopRankSync.Kind.BROADCAST).count();
        assertEquals(3, grants);
        assertEquals(3, setHolders);
        assertEquals(3, broadcasts);
        assertTrue(actions.stream().anyMatch(a -> a.kind() == TopRankSync.Kind.GRANT
                && a.category().equals("point") && a.position() == 1 && a.playerName().equals("jok")));
    }

    @Test
    void droppedHolderIsRevokedBeforeNewHolderGranted() {
        Map<String, List<TopStats.Entry>> tops = Map.of(
                "point", List.of(e("alice", 9000), e("bob", 8000), e("jok", 7000)));
        Map<String, String> holders = Map.of(
                "point:1", "jok", "point:2", "alice", "point:3", "bob");
        List<TopRankSync.Action> actions = TopRankSync.plan(CATS, tops, holders);

        // jok van trong top3 (hang 3) nen khong bi thu; chi swap holder, cap rank moi
        assertFalse(actions.stream().anyMatch(a -> a.kind() == TopRankSync.Kind.REVOKE));

        Map<String, List<TopStats.Entry>> tops2 = Map.of(
                "point", List.of(e("alice", 9000), e("bob", 8000)));
        List<TopRankSync.Action> actions2 = TopRankSync.plan(CATS, tops2, holders);
        int revokeIdx = -1;
        int grantAliceIdx = -1;
        for (int i = 0; i < actions2.size(); i++) {
            var a = actions2.get(i);
            if (a.kind() == TopRankSync.Kind.REVOKE && a.playerName().equals("jok")) revokeIdx = i;
            if (a.kind() == TopRankSync.Kind.GRANT && a.playerName().equals("alice")) grantAliceIdx = i;
        }
        assertTrue(revokeIdx >= 0);
        assertTrue(grantAliceIdx > revokeIdx, "phai thu rank nguoi roi top truoc khi cap rank moi");
        assertTrue(actions2.stream().anyMatch(a -> a.kind() == TopRankSync.Kind.SET_HOLDER
                && a.position() == 1 && a.playerName() == null));
    }

    @Test
    void unchangedHolderStillRegrantedWithoutBroadcast() {
        Map<String, List<TopStats.Entry>> tops = Map.of("mine", List.of(e("jok", 500)));
        Map<String, String> holders = Map.of("mine:1", "jok");
        List<TopRankSync.Action> actions = TopRankSync.plan(CATS, tops, holders);

        assertTrue(actions.stream().anyMatch(a -> a.kind() == TopRankSync.Kind.GRANT
                && a.category().equals("mine") && a.position() == 1 && a.playerName().equals("jok")));
        assertTrue(actions.stream().noneMatch(a -> a.kind() == TopRankSync.Kind.BROADCAST));
        assertTrue(actions.stream().noneMatch(a -> a.kind() == TopRankSync.Kind.SET_HOLDER));
    }

    @Test
    void swapPositionsUpdatesBothHolders() {
        Map<String, List<TopStats.Entry>> tops = Map.of(
                "kill", List.of(e("bob", 20), e("alice", 10)));
        Map<String, String> holders = Map.of("kill:1", "alice", "kill:2", "bob");
        List<TopRankSync.Action> actions = TopRankSync.plan(CATS, tops, holders);

        assertTrue(actions.stream().anyMatch(a -> a.kind() == TopRankSync.Kind.SET_HOLDER
                && a.position() == 1 && a.playerName().equals("bob")));
        assertTrue(actions.stream().anyMatch(a -> a.kind() == TopRankSync.Kind.SET_HOLDER
                && a.position() == 2 && a.playerName().equals("alice")));
        assertTrue(actions.stream().noneMatch(a -> a.kind() == TopRankSync.Kind.REVOKE));
    }
}
