package com.rankquest.tax;

import com.rankquest.api.tax.RoutingPolicy;
import com.rankquest.api.tax.TaxRouting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Chinh sach phan bo thue thuc thu (sau khi Pet giam) vao quy server va burn.
 *
 * <p>Mac dinh 70% vao quy server, 30% burn. Burn = so Point bi huy khoi nen kinh te
 * (khong vao bat ky tai khoan nao), giup chong lam phat.</p>
 */
public final class TaxRoutingPolicy implements RoutingPolicy {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private volatile BigDecimal bankShare = new BigDecimal("0.70");
    private volatile BigDecimal burnShare = new BigDecimal("0.30");
    private volatile int scale = 2;

    public TaxRoutingPolicy() {
    }

    public TaxRoutingPolicy(BigDecimal bankShare, BigDecimal burnShare) {
        setShares(bankShare, burnShare, "init");
    }

    public void setScale(int decimals) {
        this.scale = Math.max(0, Math.min(6, decimals));
    }

    @Override
    public BigDecimal serverBankShare() {
        return bankShare;
    }

    @Override
    public BigDecimal burnShare() {
        return burnShare;
    }

    @Override
    public void setShares(BigDecimal serverBank, BigDecimal burn, String actor) {
        BigDecimal bank = serverBank == null ? BigDecimal.ZERO : serverBank;
        BigDecimal burnValue = burn == null ? BigDecimal.ZERO : burn;
        if (bank.signum() < 0 || burnValue.signum() < 0) {
            throw new IllegalArgumentException("ty le phan bo khong duoc am");
        }
        BigDecimal total = bank.add(burnValue);
        if (total.signum() <= 0) {
            throw new IllegalArgumentException("tong ty le phan bo phai lon hon 0");
        }
        // Chap nhan ca dang 0..1 va dang phan tram 0..100.
        BigDecimal bankNorm = bank;
        BigDecimal burnNorm = burnValue;
        if (total.compareTo(new BigDecimal("1.0001")) > 0) {
            bankNorm = bank.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
            burnNorm = burnValue.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        BigDecimal sum = bankNorm.add(burnNorm);
        if (sum.compareTo(BigDecimal.ONE) != 0) {
            throw new IllegalArgumentException("server_bank + burn phai bang 100%");
        }
        this.bankShare = bankNorm;
        this.burnShare = burnNorm;
        LOGGER.info("[RankQuest] phan bo thue: quy server {}%, burn {}% boi {}",
                bankNorm.movePointRight(2).stripTrailingZeros().toPlainString(),
                burnNorm.movePointRight(2).stripTrailingZeros().toPlainString(), actor);
    }

    @Override
    public TaxRouting route(String category, BigDecimal finalTax) {
        BigDecimal tax = finalTax == null ? BigDecimal.ZERO : finalTax;
        if (tax.signum() <= 0) {
            return new TaxRouting(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
        BigDecimal bank = tax.multiply(bankShare).setScale(scale, RoundingMode.HALF_UP);
        if (bank.compareTo(tax) > 0) {
            bank = tax;
        }
        if (bank.signum() < 0) {
            bank = BigDecimal.ZERO;
        }
        // burn = phan con lai => tong luon bang dung so thue thuc thu
        BigDecimal burn = tax.subtract(bank);
        return new TaxRouting(tax, bank, burn);
    }
}
