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

    /** Renseigné quand l'expert accepte l'affectation ; nul tant qu'il n'a pas répondu. */
    @Column(name = "trainer_accepted_at")
    private Instant trainerAcceptedAt;

    /** PENDING | CONFIRMED | IN_PROGRESS | COMPLETED | CANCELLED */
    @Column(nullable = false, length = 24)
    private String status = "PENDING";

    /** UNPAID | PAID | FAILED */
    @Column(name = "payment_status", nullable = false, length = 24)
    private String paymentStatus = "UNPAID";

    @Column(name = "payment_ref", length = 64)
    private String paymentRef;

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

    @Column(name = "trainer_message", length = 500)
    private String trainerMessage;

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
    public Instant getTrainerAcceptedAt() { return trainerAcceptedAt; }
    public void setTrainerAcceptedAt(Instant trainerAcceptedAt) { this.trainerAcceptedAt = trainerAcceptedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String paymentStatus) { this.paymentStatus = paymentStatus; }
    public String getPaymentRef() { return paymentRef; }
    public void setPaymentRef(String paymentRef) { this.paymentRef = paymentRef; }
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
    public Instant getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(Instant scheduledAt) { this.scheduledAt = scheduledAt; }
    public String getTrainerMessage() { return trainerMessage; }
    public void setTrainerMessage(String trainerMessage) { this.trainerMessage = trainerMessage; }
    public Instant getCreatedAt() { return createdAt; }
    /** Crédit d'abonnement utilisé (pack inclus) : montant candidat 0, l'expert reste payé sur le prix du pack. */
    @Column(name = "plan_credit_id")
    private Long planCreditId;

    public Long getPlanCreditId() { return planCreditId; }
    public void setPlanCreditId(Long v) { this.planCreditId = v; }

    public Instant getUpdatedAt() { return updatedAt; }
}