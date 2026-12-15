package com.rankquest.thachdau;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DuelMessagesTest {

    @Test
    void renderThayHetPlaceholder() {
        ThachDauConfig.Messages messages = new ThachDauConfig.Messages();
        String out = DuelMessages.render(messages.winChallenger,
                Map.of("winner", "An", "prize", "950"));
        assertTrue(out.contains("An"));
        assertTrue(out.contains("950"));
        assertFalse(out.contains("{"));
        assertTrue(out.contains("Thách đấu thành công"));
    }

    @Test
    void renderBoQuaGiaTriNull() {
        String out = DuelMessages.render("§e{winner}§7 thắng {loser}", Map.of("winner", "An"));
        assertEquals("§eAn§7 thắng {loser}", out);
    }

    @Test
    void placeholderKhongHoTroBiCanhBao() {
        assertEquals(List.of("foo"), DuelMessages.unknownPlaceholders("§e{foo} §7{winner}"));
        ThachDauConfig.Messages messages = new ThachDauConfig.Messages();
        messages.draw = "Hoà {foo}";
        List<String> warnings = DuelMessages.validate(messages);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("{foo}"));
    }

    @Test
    void tinNhanMacDinhKhongCoCanhBao() {
        assertEquals(List.of(), DuelMessages.validate(new ThachDauConfig.Messages()));
    }

    @Test
    void renderCacMauTinNhanChinh() {
        ThachDauConfig.Messages messages = new ThachDauConfig.Messages();
        String request = DuelMessages.render(messages.requestLine,
                Map.of("challenger", "An", "amount", "1000"));
        assertTrue(request.contains("An"));
        assertTrue(request.contains("1000"));

        String broadcast = DuelMessages.render(messages.broadcastResult,
                Map.of("winner", "An", "loser", "Binh", "prize", "1900"));
        assertEquals("§eAn§7 đã thắng thách đấu với §eBinh§7 · thưởng §e1900 point", broadcast);

        String draw = DuelMessages.render(messages.draw, Map.of("reason", "hết giờ", "stake", "1000"));
        assertEquals("§eHoà! §7hết giờ. Đã hoàn lại §e1000 point§7.", draw);
    }
}
