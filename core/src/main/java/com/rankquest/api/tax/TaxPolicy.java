package com.rankquest.api.tax;

import java.math.BigDecimal;

/**
 * Chinh sach thue cua mot danh muc. Moi field deu duoc phep sua luc chay
 * qua TaxService (khong can compile lai Core).
 *
 * @param enabled bat/tat thue cho danh muc
 * @param mode    phan tram hoac co dinh
 * @param rate    % (vd 3.0 = 3%)
 * @param fixed   so tien co dinh (dung khi mode = FIXED)
 * @param minTax  thue toi thieu (0 = khong ap dung)
 * @param maxTax  thue toi da (0 = khong ap dung)
 * @param perItem tinh thue theo tung vat pham roi nhan so luong
 * @param side    ben chiu thue
 */
public record TaxPolicy(boolean enabled,
                        TaxMode mode,
                        BigDecimal rate,
                        BigDecimal fixed,
                        BigDecimal minTax,
                        BigDecimal maxTax,
                        boolean perItem,
                        TaxSide side) {

    public static TaxPolicy disabled() {
        return new TaxPolicy(false, TaxMode.PERCENTAGE, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, false, TaxSide.PAYER);
    }

    public TaxPolicy {
        if (mode == null) {
            mode = TaxMode.PERCENTAGE;
        }
        if (side == null) {
            side = TaxSide.PAYER;
        }
        rate = rate == null ? BigDecimal.ZERO : rate;
        fixed = fixed == null ? BigDecimal.ZERO : fixed;
        minTax = minTax == null ? BigDecimal.ZERO : minTax;
        maxTax = maxTax == null ? BigDecimal.ZERO : maxTax;
        if (rate.signum() < 0 || fixed.signum() < 0 || minTax.signum() < 0 || maxTax.signum() < 0) {
            throw new IllegalArgumentException("thue khong duoc am");
        }
    }

    public TaxPolicy withEnabled(boolean value) {
        return new TaxPolicy(value, mode, rate, fixed, minTax, maxTax, perItem, side);
    }

    public TaxPolicy withMode(TaxMode value) {
        return new TaxPolicy(enabled, value, rate, fixed, minTax, maxTax, perItem, side);
    }

    public TaxPolicy withRate(BigDecimal value) {
        return new TaxPolicy(enabled, mode, value, fixed, minTax, maxTax, perItem, side);
    }

    public TaxPolicy withFixed(BigDecimal value) {
        return new TaxPolicy(enabled, mode, rate, value, minTax, maxTax, perItem, side);
    }

    public TaxPolicy withLimits(BigDecimal min, BigDecimal max) {
        return new TaxPolicy(enabled, mode, rate, fixed, min, max, perItem, side);
    }

    public TaxPolicy withPerItem(boolean value) {
        return new TaxPolicy(enabled, mode, rate, fixed, minTax, maxTax, value, side);
    }

    public TaxPolicy withSide(TaxSide value) {
        return new TaxPolicy(enabled, mode, rate, fixed, minTax, maxTax, perItem, value);
    }
}
