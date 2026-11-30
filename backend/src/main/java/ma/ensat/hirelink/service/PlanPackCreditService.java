package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.BillingInvoiceRepository;
import ma.ensat.hirelink.repository.PlanPackCreditRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * Pack inclus dans un abonnement (ex. un pack CV pour Performance).
 * Règle par défaut YEARLY : abonnés annuels, un pack par période annuelle payée.
 * Variante AFTER_3_MONTHS : après trois mois payés, un pack par période de 12 mois.
 * Un crédit non utilisé à la fin de sa période est perdu ; il n'a aucune valeur monétaire.
 */
@Service
public class PlanPackCreditService {

    public static final String YEARLY = "YEARLY";
    public static final String AFTER_3_MONTHS = "AFTER_3_MONTHS";

    private final PlanPackCreditRepository credits;
    private final BillingInvoiceRepository invoices;

    public PlanPackCreditService(PlanPackCreditRepository credits, BillingInvoiceRepository invoices) {
        this.credits = credits;
        this.invoices = invoices;
    }

    /** Crédit utilisable maintenant pour ce pack (attribué à la volée si le candidat y a droit), sinon vide. */
    @Transactional
    public Optional<PlanPackCredit> available(User candidate, PrepPack pack) {
        if (candidate == null || pack == null || pack.getIncludedPlan() == null || pack.getIncludedPlan().isBlank()) {
            return Optional.empty();
        }
        String plan = pack.getIncludedPlan();
        if (candidate.getPlanTier() == null || !plan.equals(candidate.getPlanTier().name())) return Optional.empty();
        Instant now = Instant.now();
        if (candidate.getSubscriptionEndsAt() != null && !candidate.getSubscriptionEndsAt().isAfter(now)) return Optional.empty();
        List<PlanPackCredit> mine = credits.findByUserIdAndPackIdOrderByPeriodStartDesc(candidate.getId(), pack.getId());
        Optional<PlanPackCredit> current = mine.stream()
                .filter(c -> !c.getPeriodStart().isAfter(now) && c.getPeriodEnd().isAfter(now)).findFirst();
        if (current.isPresent()) {
            return current.get().getReservationId() == null ? current : Optional.empty();
        }
        List<BillingInvoice> paid = invoices.findByDebtorUserIdOrderByIssuedAtDesc(candidate.getId()).stream()
                .filter(i -> i.getOrganization() == null && plan.equals(i.getPlanCode()) && "PAYEE".equals(i.canonicalStatus()))
                .toList();
        PlanPackCredit c = new PlanPackCredit();
        c.setUserId(candidate.getId());
        c.setPackId(pack.getId());
        c.setPlanCode(plan);
        if (AFTER_3_MONTHS.equals(pack.getIncludedRule())) {
            int months = paid.stream().mapToInt(i -> "year".equals(i.getCycle()) ? 12 : 1).sum();
            if (months < 3) return Optional.empty();
            c.setPeriodStart(now);
            c.setPeriodEnd(now.atOffset(ZoneOffset.UTC).plusMonths(12).toInstant());
        } else {
            BillingInvoice year = paid.stream()
                    .filter(i -> "year".equals(i.getCycle()) && i.getPeriodEnd() != null && i.getPeriodEnd().isAfter(now))
                    .findFirst().orElse(null);
            if (year == null) return Optional.empty();
            Long invoiceId = year.getId();
            if (mine.stream().anyMatch(x -> invoiceId.equals(x.getSourceInvoiceId()))) return Optional.empty();
            c.setSourceInvoiceId(invoiceId);
            c.setPeriodStart(year.getPaidAt() == null ? year.getIssuedAt() : year.getPaidAt());
            c.setPeriodEnd(year.getPeriodEnd());
        }
        return Optional.of(credits.save(c));
    }

    @Transactional
    public void attach(PlanPackCredit credit, Long reservationId) {
        credit.setReservationId(reservationId);
        credits.save(credit);
    }

    /** Annulation d'une réservation non payée : le crédit redevient utilisable s'il est encore dans sa période. */
    @Transactional
    public void release(Long reservationId) {
        credits.findByReservationId(reservationId).ifPresent(c -> {
            c.setReservationId(null);
            credits.save(c);
        });
    }

    public static String ruleLabel(String rule) {
        return AFTER_3_MONTHS.equals(rule) ? "Après 3 mois payés · 1 pack par période de 12 mois"
                : "Abonnement annuel · 1 pack par période annuelle";
    }
}
