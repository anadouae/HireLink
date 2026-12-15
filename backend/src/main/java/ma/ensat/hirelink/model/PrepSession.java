package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** Une séance d'un pack payé : date choisie avant paiement, puis statut suivi jusqu'à la fin du pack. */
@Entity
@Table(name = "prep_sessions", uniqueConstraints = @UniqueConstraint(name = "uk_prep_session_res_no", columnNames = {"reservation_id", "session_no"}),
        indexes = @Index(name = "idx_prep_session_starts", columnList = "starts_at, status"))
public class PrepSession {

    /** À venir. */
    public static final String PLANNED = "PLANNED";
    /** Reportée par le candidat (toujours à venir à la nouvelle date). */
    public static final String REPORTED = "REPORTED";
    /** Réalisée (validée par l'expert, par un rapport, ou automatiquement 24 h après). */
    public static final String DONE = "DONE";
    /** Perdue par le candidat (absence, ou fin de pack de son fait) : pas de remboursement, expert payé. */
    public static final String LOST_CANDIDATE = "LOST_CANDIDATE";
    /** Annulée par l'expert ou absence constatée de l'expert : le candidat choisit nouvelle date ou remboursement. */
    public static final String CANCELLED_EXPERT = "CANCELLED_EXPERT";
    /** Remboursée (une séance, ou toutes les séances non terminées d'un expert suspendu / en faute). */
    public static final String REFUNDED = "REFUNDED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    @Column(name = "session_no", nullable = false)
    private int sessionNo;

    @Column(name = "starts_at")
    private Instant startsAt;

    @Column(name = "ends_at")
    private Instant endsAt;

    @Column(length = 200)
    private String title;

    @Column(nullable = false)
    private int minutes = 60;

    @Column(nullable = false, length = 24)
    private String status = PLANNED;

    @Column(name = "reschedule_used", nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private boolean rescheduleUsed;

    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;

    @Column(name = "limit_warned_at")
    private Instant limitWarnedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "auto_validated", nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private boolean autoValidated;

    @Column(name = "incident_type", length = 32)
    private String incidentType;

    @Column(name = "incident_note", length = 1000)
    private String incidentNote;

    @Column(name = "incident_at")
    private Instant incidentAt;

    @Column(name = "cancelled_by_expert", nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private boolean cancelledByExpert;

    @Column(name = "refunded_amount", nullable = false, precision = 10, scale = 2)
    @org.hibernate.annotations.ColumnDefault("0.00")
    private BigDecimal refundedAmount = BigDecimal.ZERO;

    @Column(name = "refunded_at")
    private Instant refundedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() { this.updatedAt = Instant.now(); }

    public boolean isTerminal() {
        return DONE.equals(status) || LOST_CANDIDATE.equals(status) || REFUNDED.equals(status);
    }

    public Long getId() { return id; }
    public Long getReservationId() { return reservationId; }
    public void setReservationId(Long v) { this.reservationId = v; }
    public int getSessionNo() { return sessionNo; }
    public void setSessionNo(int v) { this.sessionNo = v; }
    public Instant getStartsAt() { return startsAt; }
    public void setStartsAt(Instant v) { this.startsAt = v; }
    public Instant getEndsAt() { return endsAt; }
    public void setEndsAt(Instant v) { this.endsAt = v; }
    public String getTitle() { return title; }
    public void setTitle(String v) { this.title = v; }
    public int getMinutes() { return minutes; }
    public void setMinutes(int v) { this.minutes = v; }
    public String getStatus() { return status; }
    public void setStatus(String v) { this.status = v; }
    public boolean isRescheduleUsed() { return rescheduleUsed; }
    public void setRescheduleUsed(boolean v) { this.rescheduleUsed = v; }
    public Instant getReminderSentAt() { return reminderSentAt; }
    public void setReminderSentAt(Instant v) { this.reminderSentAt = v; }
    public Instant getLimitWarnedAt() { return limitWarnedAt; }
    public void setLimitWarnedAt(Instant v) { this.limitWarnedAt = v; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant v) { this.completedAt = v; }
    public boolean isAutoValidated() { return autoValidated; }
    public void setAutoValidated(boolean v) { this.autoValidated = v; }
    public String getIncidentType() { return incidentType; }
    public void setIncidentType(String v) { this.incidentType = v; }
    public String getIncidentNote() { return incidentNote; }
    public void setIncidentNote(String v) { this.incidentNote = v; }
    public Instant getIncidentAt() { return incidentAt; }
    public void setIncidentAt(Instant v) { this.incidentAt = v; }
    public boolean isCancelledByExpert() { return cancelledByExpert; }
    public void setCancelledByExpert(boolean v) { this.cancelledByExpert = v; }
    public BigDecimal getRefundedAmount() { return refundedAmount; }
    public void setRefundedAmount(BigDecimal v) { this.refundedAmount = v; }
    public Instant getRefundedAt() { return refundedAt; }
    public void setRefundedAt(Instant v) { this.refundedAt = v; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
