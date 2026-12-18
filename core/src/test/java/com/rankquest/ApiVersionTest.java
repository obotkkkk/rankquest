package com.rankquest;

import com.rankquest.api.RankQuestAPI;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiVersionTest {

    @Test
    void apiVersionVaRequireApi() {
        assertEquals(3, RankQuestAPI.API_VERSION);
        RankQuestAPI.requireApi(1);
        RankQuestAPI.requireApi(2);
        RankQuestAPI.requireApi(3);
        IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> RankQuestAPI.requireApi(4));
        assertTrue(error.getMessage().contains("toi thieu 4"));
    }
}
