package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.PrepEarningRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

/**
 * Gains des experts : part de l'expert fixée par pack (85 % par défaut) sur le montant payé par le candidat
 * (prix figé à la réservation), le reste (15 % par défaut) pour la plateforme.
 * Une ligne par séance terminée, « à verser » puis « versé » quand l'administration a réglé l'expert.
 */
@Service
public class PrepEarningService {

    /** Part de l'expert par défaut, en %. */
    public static final int EXPERT_SHARE_PCT = 85;

    private final PrepEarningRepository earnings;
    private final TrainerRepository trainers;
    private final PrepReservationRepository reservations;
    private final NotificationService notifications;
    private final AuditService audit;

    public PrepEarningService(PrepEarningRepository earnings, TrainerRepository trainers,
                              PrepReservationRepository reservations,
                              NotificationService notifications, AuditService audit) {
        this.earnings = earnings;
        this.trainers = trainers;
        this.reservations = reservations;
        this.notifications = notifications;
        this.audit = audit;
    }

    public static BigDecimal expertShare(BigDecimal gross) {
        return expertShare(gross, EXPERT_SHARE_PCT);
    }

    public static BigDecimal expertShare(BigDecimal gross, int pct) {
        return gross.multiply(BigDecimal.valueOf(pct)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    /** Crée le gain d'une réservation payée et terminée (idempotent : une seule ligne par réservation). */
    @Transactional
    public void recordFor(PrepReservation r) {
        recordForGross(r, defaultGross(r));
    }

    /** Montant brut de référence du pack : montant payé par le candidat. */
    public static BigDecimal defaultGross(PrepReservation r) {
        return BigDecimal.valueOf(r.getAmountTtc()).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Crée le gain d'une réservation à la fin du pack, sur le montant réellement conservé après remboursements.
     * Idempotent : une seule ligne par réservation.
     */
    @Transactional
    public void recordForGross(PrepReservation r, BigDecimal grossAmount) {
        if (r.getTrainer() == null || !"PAID".equals(r.getPaymentStatus())) return;
        if (earnings.findByReservationId(r.getId()).isPresent()) return;
        BigDecimal gross = (grossAmount == null ? BigDecimal.ZERO : grossAmount).setScale(2, RoundingMode.HALF_UP);
        if (gross.compareTo(BigDecimal.ZERO) < 0) gross = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        int pct = r.getPack() == null ? EXPERT_SHARE_PCT : r.getPack().getExpertSharePct();
        BigDecimal expert = expertShare(gross, pct);
        PrepEarning e = new PrepEarning();
        e.setReservationId(r.getId());
        e.setTrainerId(r.getTrainer().getId());
        e.setGrossAmount(gross);
        e.setExpertAmount(expert);
        e.setPlatformAmount(gross.subtract(expert));
        e.setExpertSharePct(pct);
        e.setCurrency(r.getCurrency());
        earnings.save(e);
    }

    /** Recalcule le gain déjà créé (remboursement exceptionnel après clôture du pack). */
    @Transactional
    public void recalculateIfExists(PrepReservation r, BigDecimal grossAmount) {
        Optional<PrepEarning> found = earnings.findByReservationId(r.getId());
        if (found.isEmpty()) return;
        PrepEarning e = found.get();
        BigDecimal gross = (grossAmount == null ? BigDecimal.ZERO : grossAmount).setScale(2, RoundingMode.HALF_UP);
        if (gross.compareTo(BigDecimal.ZERO) < 0) gross = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        int pct = e.getExpertSharePct();
        BigDecimal expert = expertShare(gross, pct);
        e.setGrossAmount(gross);
        e.setExpertAmount(expert);
        e.setPlatformAmount(gross.subtract(expert));
        earnings.save(e);
    }

    public Optional<PrepEarning> findByReservation(Long reservationId) {
        return earnings.findByReservationId(reservationId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> forTrainer(Trainer t) {
        List<PrepEarning> list = earnings.findByTrainerIdOrderByCreatedAtDesc(t.getId());
        BigDecimal due = BigDecimal.ZERO, paid = BigDecimal.ZERO;
        for (PrepEarning e : list) {
            if ("PAID".equals(e.getStatus())) paid = paid.add(e.getExpertAmount());
            else due = due.add(e.getExpertAmount());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("expertSharePct", EXPERT_SHARE_PCT);
        out.put("totalDue", due);
        out.put("totalPaid", paid);
        out.put("items", list.stream().map(this::map).toList());
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listAdmin() {
        Map<Long, Trainer> byId = new HashMap<>();
        trainers.findAll().forEach(t -> byId.put(t.getId(), t));
        return earnings.findAllByOrderByCreatedAtDesc().stream().map(e -> {
            Map<String, Object> m = map(e);
            Trainer t = byId.get(e.getTrainerId());
            m.put("trainerName", t == null ? null : t.getFullName());
            m.put("trainerVerified", t != null && t.isVerified());
            m.put("trainerVerificationStatus", t == null ? "" : t.getVerificationStatus());
            return m;
        }).toList();
    }

    @Transactional
    public Map<String, Object> markPaid(User admin, Long id, String reference) {
        PrepEarning e = earnings.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Gain introuvable"));
        if ("PAID".equals(e.getStatus())) return map(e);
        String ref = reference == null ? "" : reference.trim();
        e.setStatus("PAID");
        e.setPayoutRef(ref.isEmpty() ? null : ref.substring(0, Math.min(80, ref.length())));
        e.setPaidAt(Instant.now());
        e.setPaidByUserId(admin.getId());
        earnings.save(e);
        audit.ok("PREP_EARNING_PAID", admin, "PREP_EARNING", e.getId(), e.getExpertAmount() + " " + e.getCurrency());
        trainers.findById(e.getTrainerId()).map(Trainer::getUser).ifPresent(u ->
                notifications.push("prep", u.getId(), "Paiement du pack envoyé",
                        "Votre gain de " + e.getExpertAmount().stripTrailingZeros().toPlainString() + " "
                                + e.getCurrency() + " a été versé.", "INFO"));
        return map(e);
    }

    private Map<String, Object> map(PrepEarning e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("reservationId", e.getReservationId());
        m.put("trainerId", e.getTrainerId());
        m.put("grossAmount", e.getGrossAmount());
        m.put("expertAmount", e.getExpertAmount());
        m.put("platformAmount", e.getPlatformAmount());
        m.put("expertSharePct", e.getExpertSharePct());
        m.put("currency", e.getCurrency());
        m.put("status", e.getStatus());
        m.put("statusLabel", "PAID".equals(e.getStatus()) ? "Versé" : "À verser");
        m.put("payoutRef", e.getPayoutRef());
        m.put("paidAt", e.getPaidAt());
        m.put("createdAt", e.getCreatedAt());
        reservations.findById(e.getReservationId()).ifPresent(r -> {
            m.put("packId", r.getPack().getId());
            m.put("packLabel", r.getPack().getLabel());
            m.put("candidateName", r.getCandidate().getFullName());
            m.put("sessionAt", r.getScheduledAt());
            m.put("finalizedAt", r.getFinalizedAt());
        });
        return m;
    }
}
