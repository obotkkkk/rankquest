package com.rankquest.thachdau;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundValidationTest {

    private static final Set<String> KNOWN = Set.of(
            "minecraft:block.note_block.pling",
            "minecraft:ui.toast.challenge_complete",
            "minecraft:entity.villager.no",
            "minecraft:entity.player.levelup",
            "minecraft:entity.wither.death",
            "minecraft:block.note_block.bell");

    private static final SoundIdValidator VALIDATOR = KNOWN::contains;

    @Test
    void idSaiChiTatRiengAmThanhDo() {
        ThachDauConfig.Sounds sounds = new ThachDauConfig.Sounds();
        sounds.accepted = new SoundSpec("khong:co_that", 1.0f, 1.0f);

        List<String> warnings = SoundValidation.apply(sounds, VALIDATOR);

        assertNull(sounds.accepted, "id sai -> tat");
        assertNotNull(sounds.request);
        assertEquals("minecraft:block.note_block.pling", sounds.request.id);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("sounds.accepted"));
    }

    @Test
    void volumeVaPitchNgoaiKhoangBiKep() {
        ThachDauConfig.Sounds sounds = new ThachDauConfig.Sounds();
        sounds.win = new SoundSpec("minecraft:entity.player.levelup", 9.0f, 1.0f);
        sounds.draw = new SoundSpec("minecraft:block.note_block.bell", 1.0f, 0.1f);
        sounds.lose = new SoundSpec("minecraft:entity.wither.death", 0.5f, 1.0f);

        List<String> warnings = SoundValidation.apply(sounds, VALIDATOR);

        assertEquals(1.0f, sounds.win.volume, 0.0001f);
        assertEquals(0.5f, sounds.draw.pitch, 0.0001f);
        assertEquals(0.5f, sounds.lose.volume, 0.0001f, "volume 0.5 hop le, giu nguyen");
        assertEquals(2, warnings.size());
    }

    @Test
    void nullLaTatVaKhongCanhBao() {
        ThachDauConfig.Sounds sounds = new ThachDauConfig.Sounds();
        sounds.lose = null;

        List<String> warnings = SoundValidation.apply(sounds, VALIDATOR);

        assertNull(sounds.lose);
        assertEquals(List.of(), warnings);
    }

    @Test
    void idRongBiTat() {
        ThachDauConfig.Sounds sounds = new ThachDauConfig.Sounds();
        sounds.request = new SoundSpec("   ", 1.0f, 1.0f);

        List<String> warnings = SoundValidation.apply(sounds, VALIDATOR);

        assertNull(sounds.request);
        assertEquals(1, warnings.size());
    }

    @Test
    void macDinhDeuHopLe() {
        ThachDauConfig config = new ThachDauConfig();
        List<String> warnings = SoundValidation.apply(config.sounds, VALIDATOR);
        assertEquals(List.of(), warnings);
        assertEquals(0.5f, config.sounds.lose.volume, 0.0001f);
        assertNull(config.sounds.broadcast);
    }
}
