package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "prep_reservations", indexes = {
        @Index(name = "idx_prep_res_candidate", columnList = "candidate_user_id"),
        @Index(name = "idx_prep_res_status", columnList = "status"),
        @Index(name = "idx_prep_res_trainer", columnList = "trainer_id")
})
public class PrepReservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "candidate_user_id", nullable = false)
    private User candidate;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pack_id", nullable = false)
    private PrepPack pack;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "trainer_id")
    private Trainer trainer;

    /** PENDING | CONFIRMED | IN_PROGRESS | COMPLETED | CANCELLED */
    @Column(nullable = false, length = 24)
    private String status = "PENDING";

    /** UNPAID | AUTHORIZED (héritage) | PAID (débité) | RELEASED (libéré) | FAILED */
    @Column(name = "payment_status", nullable = false, length = 24)
    private String paymentStatus = "UNPAID";

    @Column(name = "payment_ref", length = 64)
    private String paymentRef;

    /** Moment où le montant a été autorisé sur le moyen de paiement. */
    @Column(name = "authorized_at")
    private Instant authorizedAt;

    /** Moment où le montant a été débité : au paiement, la séance est confirmée. */
    @Column(name = "captured_at")
    private Instant capturedAt;

    /** Moment où l'autorisation a été libérée (annulation, échec). */
    @Column(name = "released_at")
    private Instant releasedAt;

    /** CANCELLED | CAPTURE_FAILED */
    @Column(name = "release_reason", length = 40)
    private String releaseReason;

    /** Reçu de carte conservé dès l'autorisation pour être rattaché à la facture au moment de la capture. */
    @Column(name = "card_last4", length = 4)
    private String cardLast4;

    @Column(name = "card_brand", length = 32)
    private String cardBrand;

    @Column(name = "idempotency_key", length = 80, unique = true)
    private String idempotencyKey;

    @Column(name = "amount_ttc", nullable = false)
    private int amountTtc;

    @Column(nullable = false, length = 8)
    private String currency = "MAD";

    @Column(name = "candidate_note", length = 1000)
    private String candidateNote;

    @Column(name = "admin_note", length = 1000)
    private String adminNote;

    @Column(name = "scheduled_at")
    private Instant scheduledAt;

    /** Séances déjà tenues (l'accompagnement est terminé quand elles sont toutes tenues). */
    @Column(name = "sessions_done", nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private int sessionsDone;

    /** Reports déjà consommés par le candidat : un seul par accompagnement. */
    @Column(nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private int reschedules;

    /** Rappel J-1 envoyé pour la prochaine séance (null = à envoyer ; remis à null si la séance est déplacée). */
    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;

    @Column(name = "trainer_message", length = 500)
    private String trainerMessage;

    /** Case obligatoire cochée avant paiement : dates fixes, pas de changement d'expert, pas de remboursement sauf annulation de l'expert. */
    @Column(name = "charter_accepted", nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private boolean charterAccepted;

    @Column(name = "charter_accepted_at")
    private Instant charterAcceptedAt;

    /** Fin de la durée du pack (première séance + durée du pack), reportée si l'expert annule une séance. */
    @Column(name = "pack_ends_at")
    private Instant packEndsAt;

    /** Total remboursé au candidat sur ce pack (une ou plusieurs séances). */
    @Column(name = "refunded_total", nullable = false, precision = 10, scale = 2)
    @org.hibernate.annotations.ColumnDefault("0.00")
    private java.math.BigDecimal refundedTotal = java.math.BigDecimal.ZERO;

    /** Fin de pack traitée : gain de l'expert créé une seule fois (séquestre libéré). */
    @Column(name = "finalized_at")
    private Instant finalizedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() { this.updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public User getCandidate() { return candidate; }
    public void setCandidate(User candidate) { this.candidate = candidate; }
    public PrepPack getPack() { return pack; }
    public void setPack(PrepPack pack) { this.pack = pack; }
    public Trainer getTrainer() { return trainer; }
    public void setTrainer(Trainer trainer) { this.trainer = trainer; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String paymentStatus) { this.paymentStatus = paymentStatus; }
    public String getPaymentRef() { return paymentRef; }
    public void setPaymentRef(String paymentRef) { this.paymentRef = paymentRef; }
    public Instant getAuthorizedAt() { return authorizedAt; }
    public void setAuthorizedAt(Instant authorizedAt) { this.authorizedAt = authorizedAt; }
    public Instant getCapturedAt() { return capturedAt; }
    public void setCapturedAt(Instant capturedAt) { this.capturedAt = capturedAt; }
    public Instant getReleasedAt() { return releasedAt; }
    public void setReleasedAt(Instant releasedAt) { this.releasedAt = releasedAt; }
    public String getReleaseReason() { return releaseReason; }
    public void setReleaseReason(String releaseReason) { this.releaseReason = releaseReason; }
    public String getCardLast4() { return cardLast4; }
    public void setCardLast4(String cardLast4) { this.cardLast4 = cardLast4; }
    public String getCardBrand() { return cardBrand; }
    public void setCardBrand(String cardBrand) { this.cardBrand = cardBrand; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public int getAmountTtc() { return amountTtc; }
    public void setAmountTtc(int amountTtc) { this.amountTtc = amountTtc; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public String getCandidateNote() { return candidateNote; }
    public void setCandidateNote(String candidateNote) { this.candidateNote = candidateNote; }
    public String getAdminNote() { return adminNote; }
    public void setAdminNote(String adminNote) { this.adminNote = adminNote; }
    public int getSessionsDone() { return sessionsDone; }
    public void setSessionsDone(int v) { this.sessionsDone = v; }
    public int getReschedules() { return reschedules; }
    public void setReschedules(int v) { this.reschedules = v; }
    public Instant getReminderSentAt() { return reminderSentAt; }
    public void setReminderSentAt(Instant v) { this.reminderSentAt = v; }
    public Instant getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(Instant scheduledAt) { this.scheduledAt = scheduledAt; }
    public String getTrainerMessage() { return trainerMessage; }
    public void setTrainerMessage(String trainerMessage) { this.trainerMessage = trainerMessage; }
    public boolean isCharterAccepted() { return charterAccepted; }
    public void setCharterAccepted(boolean v) { this.charterAccepted = v; }
    public Instant getCharterAcceptedAt() { return charterAcceptedAt; }
    public void setCharterAcceptedAt(Instant v) { this.charterAcceptedAt = v; }
    public Instant getPackEndsAt() { return packEndsAt; }
    public void setPackEndsAt(Instant v) { this.packEndsAt = v; }
    public java.math.BigDecimal getRefundedTotal() { return refundedTotal == null ? java.math.BigDecimal.ZERO : refundedTotal; }
    public void setRefundedTotal(java.math.BigDecimal v) { this.refundedTotal = v; }
    public Instant getFinalizedAt() { return finalizedAt; }
    public void setFinalizedAt(Instant v) { this.finalizedAt = v; }
    public Instant getCreatedAt() { return createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
}