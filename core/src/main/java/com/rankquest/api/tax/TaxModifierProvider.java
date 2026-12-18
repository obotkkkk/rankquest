package com.rankquest.api.tax;

import java.util.Collection;
import java.util.Collections;
import java.util.UUID;

/**
 * Nguon cung cap {@link TaxModifier} cho nguoi choi (Pet Module, rank, buff su kien...).
 *
 * <p><b>Server-authoritative:</b> Core chi tin du lieu tra ve tu provider dang ky phia
 * server. Client khong bao gio gui duoc phan tram giam thue len server.</p>
 *
 * <p>Provider phai tu kiem tra quyen so huu (pet cua chinh nguoi choi, pet dang active,
 * thoi gian hieu luc...) va chi tra ve modifier con hieu luc.</p>
 */
public interface TaxModifierProvider {

    /** Id duy nhat cua provider (dung de go dang ky / log). */
    String providerId();

    /** Danh sach modifier dang co hieu luc cua nguoi choi (rong neu khong co). */
    Collection<TaxModifier> getModifiers(UUID playerId);

    /**
     * Bien the theo ten (RankQuest khoa tai khoan theo ten, nhieu he thong offline-mode
     * khong co UUID on dinh). Mac dinh uy quyen cho {@link #getModifiers(UUID)}.
     */
    default Collection<TaxModifier> getModifiers(String playerName, UUID playerId) {
        if (playerId == null) {
            return Collections.emptyList();
        }
        return getModifiers(playerId);
    }
}
