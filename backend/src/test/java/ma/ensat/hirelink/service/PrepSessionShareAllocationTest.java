package ma.ensat.hirelink.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Répartition exacte par séance : la somme des parts doit égaler le brut conservé et le net du pack. */
class PrepSessionShareAllocationTest {

    private static BigDecimal sum(List<BigDecimal[]> rows, int index) {
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (BigDecimal[] row : rows) total = total.add(row[index]);
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    @Test
    void partageExactPourLePack299Sur3Seances() {
        BigDecimal gross = new BigDecimal("299.00");
        BigDecimal net = PrepEarningService.expertShare(gross, 85);
        assertEquals(new BigDecimal("254.15"), net);
        List<BigDecimal[]> shares = PrepLifecycleService.allocateSessionShares(
                List.of(false, false, false), gross, net, 85);
        assertEquals(3, shares.size());
        assertEquals(new BigDecimal("99.67"), shares.get(0)[0]);
        assertEquals(new BigDecimal("99.67"), shares.get(1)[0]);
        assertEquals(new BigDecimal("99.66"), shares.get(2)[0]);
        assertEquals(gross, sum(shares, 0));
        assertEquals(net, sum(shares, 1));
        assertEquals(new BigDecimal("44.85"), gross.subtract(net));
    }

    @Test
    void partageExactPourLePack249EtLePack549() {
        BigDecimal gross249 = new BigDecimal("249.00");
        BigDecimal net249 = PrepEarningService.expertShare(gross249, 85);
        List<BigDecimal[]> s249 = PrepLifecycleService.allocateSessionShares(
                List.of(false, false, false), gross249, net249, 85);
        assertEquals(new BigDecimal("70.55"), s249.get(0)[1]);
        assertEquals(new BigDecimal("70.55"), s249.get(1)[1]);
        assertEquals(new BigDecimal("70.55"), s249.get(2)[1]);
        assertEquals(net249, sum(s249, 1));

        BigDecimal gross549 = new BigDecimal("549.00");
        BigDecimal net549 = PrepEarningService.expertShare(gross549, 85);
        List<BigDecimal[]> s549 = PrepLifecycleService.allocateSessionShares(
                List.of(false, false, false, false, false), gross549, net549, 85);
        assertEquals(new BigDecimal("466.65"), sum(s549, 1));
        assertEquals(new BigDecimal("82.35"), gross549.subtract(net549));
        for (BigDecimal[] row : s549) {
            assertEquals(new BigDecimal("109.80"), row[0]);
            assertEquals(new BigDecimal("93.33"), row[1]);
        }
    }

    @Test
    void partageExactAvecUnTauxDifferentEtUneSeanceRemboursee() {
        BigDecimal gross = new BigDecimal("500.00");
        BigDecimal net80 = PrepEarningService.expertShare(gross, 80);
        List<BigDecimal[]> s80 = PrepLifecycleService.allocateSessionShares(
                List.of(false, false, false), gross, net80, 80);
        assertEquals(gross, sum(s80, 0));
        assertEquals(new BigDecimal("400.00"), sum(s80, 1));

        BigDecimal retained = new BigDecimal("199.33");
        BigDecimal net = PrepEarningService.expertShare(retained, 85);
        List<BigDecimal[]> refunded = PrepLifecycleService.allocateSessionShares(
                List.of(false, true, false), retained, net, 85);
        assertEquals(new BigDecimal("0.00"), refunded.get(1)[0]);
        assertEquals(new BigDecimal("0.00"), refunded.get(1)[1]);
        assertEquals(retained, sum(refunded, 0));
        assertEquals(net, sum(refunded, 1));
    }
}
