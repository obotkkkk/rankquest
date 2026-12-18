package com.rankquest.api.tax;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Mot bac thue luy tien: phan thu nhap tu {@code from} (khong gom) den {@code upTo}
 * chiu muc {@code ratePercent}.
 *
 * @param upTo        tran tren cua bac (null = khong co tran, bac cuoi)
 * @param ratePercent thue suat bien cua bac, tinh theo %
 */
public record TaxBracket(BigDecimal upTo, BigDecimal ratePercent) {

    public TaxBracket {
        if (ratePercent == null) {
            ratePercent = BigDecimal.ZERO;
        }
        if (ratePercent.signum() < 0) {
            throw new IllegalArgumentException("thue suat bac khong duoc am");
        }
        if (upTo != null && upTo.signum() <= 0) {
            upTo = null;
        }
    }

    public boolean unbounded() {
        return upTo == null;
    }

    public static TaxBracket of(long upTo, double ratePercent) {
        return new TaxBracket(BigDecimal.valueOf(upTo), BigDecimal.valueOf(ratePercent));
    }

    /** Bieu thue TNCN mac dinh (dung tong phan thu nhap). */
    public static List<TaxBracket> defaultIncomeBrackets() {
        List<TaxBracket> out = new ArrayList<>();
        out.add(TaxBracket.of(500_000L, 0.0));
        out.add(TaxBracket.of(1_000_000L, 5.0));
        out.add(TaxBracket.of(2_500_000L, 12.0));
        out.add(new TaxBracket(null, BigDecimal.valueOf(18.0)));
        return List.copyOf(out);
    }

    /**
     * Tinh thue luy tien tung phan. Bac cuoi khong co tran thi ap cho phan con lai;
     * neu thieu bac cuoi, phan vuot bac cao nhat dung thue suat cua bac do.
     */
    public static BigDecimal progressiveTax(List<TaxBracket> brackets, BigDecimal amount, int scale,
                                            RoundingMode rounding) {
        if (brackets == null || brackets.isEmpty() || amount == null || amount.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal remaining = amount;
        BigDecimal previous = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        for (TaxBracket bracket : brackets) {
            if (remaining.signum() <= 0) {
                break;
            }
            BigDecimal ceiling = bracket.unbounded() ? amount : bracket.upTo();
            BigDecimal portion = ceiling.subtract(previous);
            if (portion.signum() <= 0) {
                previous = ceiling;
                continue;
            }
            if (portion.compareTo(remaining) > 0) {
                portion = remaining;
            }
            tax = tax.add(portion.multiply(bracket.ratePercent())
                    .divide(BigDecimal.valueOf(100), scale + 2, rounding));
            remaining = remaining.subtract(portion);
            previous = ceiling;
        }
        return tax.setScale(scale, rounding);
    }
}
