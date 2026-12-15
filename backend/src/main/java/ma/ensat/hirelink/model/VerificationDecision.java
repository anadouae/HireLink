package ma.ensat.hirelink.model;

import jakarta.persistence.*;

import java.time.Instant;

/** Trace immuable d'une décision : qui a décidé, quand, de quel état vers quel état, et pourquoi. */
@Entity
@Table(name = "verification_decisions", indexes =
        @Index(name = "idx_verification_decision_case", columnList = "case_id, created_at"))
public class VerificationDecision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "case_id", nullable = false)
    private Long caseId;

    @Column(name = "evidence_id")
    private Long evidenceId;

    @Column(name = "specialty_id")
    private Long specialtyId;

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(nullable = false, length = 40)
    private String action;

    @Column(name = "from_status", length = 32)
    private String fromStatus;

    @Column(name = "to_status", length = 32)
    private String toStatus;

    @Column(length = 2000)
    private String reason;

    /** Points réellement examinés (séparés par des virgules), jamais un score automatique. */
    @Column(name = "checked_items", length = 1000)
    private String checkedItems;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Long getCaseId() { return caseId; }
    public void setCaseId(Long caseId) { this.caseId = caseId; }
    public Long getEvidenceId() { return evidenceId; }
    public void setEvidenceId(Long evidenceId) { this.evidenceId = evidenceId; }
    public Long getSpecialtyId() { return specialtyId; }
    public void setSpecialtyId(Long specialtyId) { this.specialtyId = specialtyId; }
    public Long getActorUserId() { return actorUserId; }
    public void setActorUserId(Long actorUserId) { this.actorUserId = actorUserId; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getFromStatus() { return fromStatus; }
    public void setFromStatus(String fromStatus) { this.fromStatus = fromStatus; }
    public String getToStatus() { return toStatus; }
    public void setToStatus(String toStatus) { this.toStatus = toStatus; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getCheckedItems() { return checkedItems; }
    public void setCheckedItems(String checkedItems) { this.checkedItems = checkedItems; }
    public Instant getCreatedAt() { return createdAt; }
}
