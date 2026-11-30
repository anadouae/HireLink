package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Signalement d'un expert (après une réservation payée) ou d'une offre d'emploi, traité dans une seule file d'administration. */
@Entity
@Table(name = "content_reports", indexes = {
        @Index(name = "idx_content_reports_status", columnList = "status, created_at"),
        @Index(name = "idx_content_reports_target", columnList = "target_type, target_key")
})
public class ContentReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** EXPERT ou OFFRE. */
    @Column(name = "target_type", nullable = false, length = 12)
    private String targetType;

    /** Expert : id formateur ; offre HireLink : id offre ; offre du catalogue : public id (ext-…). */
    @Column(name = "target_key", nullable = false, length = 64)
    private String targetKey;

    @Column(name = "target_label", length = 200)
    private String targetLabel;

    @Column(name = "reservation_id")
    private Long reservationId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reporter_id", nullable = false)
    private User reporter;

    @Column(nullable = false, length = 40)
    private String reason;

    @Column(nullable = false, length = 1000)
    private String description;

    /** NOUVEAU, EN_COURS, TRAITE, REJETE. */
    @Column(nullable = false, length = 12)
    private String status = "NOUVEAU";

    @Column(name = "admin_note", length = 2000)
    private String adminNote;

    @Column(name = "action_taken", length = 120)
    private String actionTaken;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    public Long getId() { return id; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String v) { this.targetType = v; }
    public String getTargetKey() { return targetKey; }
    public void setTargetKey(String v) { this.targetKey = v; }
    public String getTargetLabel() { return targetLabel; }
    public void setTargetLabel(String v) { this.targetLabel = v; }
    public Long getReservationId() { return reservationId; }
    public void setReservationId(Long v) { this.reservationId = v; }
    public User getReporter() { return reporter; }
    public void setReporter(User v) { this.reporter = v; }
    public String getReason() { return reason; }
    public void setReason(String v) { this.reason = v; }
    public String getDescription() { return description; }
    public void setDescription(String v) { this.description = v; }
    public String getStatus() { return status; }
    public void setStatus(String v) { this.status = v; }
    public String getAdminNote() { return adminNote; }
    public void setAdminNote(String v) { this.adminNote = v; }
    public String getActionTaken() { return actionTaken; }
    public void setActionTaken(String v) { this.actionTaken = v; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant v) { this.updatedAt = v; }
    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant v) { this.resolvedAt = v; }
}
