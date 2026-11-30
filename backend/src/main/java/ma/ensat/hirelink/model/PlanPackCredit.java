package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Pack inclus dans un abonnement : un crédit par période, sans report ni valeur monétaire. */
@Entity
@Table(name = "plan_pack_credits", indexes = @Index(name = "idx_plan_pack_credits_user", columnList = "user_id, pack_id"))
public class PlanPackCredit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "pack_id", nullable = false)
    private Long packId;

    @Column(name = "plan_code", nullable = false, length = 32)
    private String planCode;

    @Column(name = "source_invoice_id")
    private Long sourceInvoiceId;

    @Column(name = "period_start", nullable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false)
    private Instant periodEnd;

    @Column(name = "reservation_id")
    private Long reservationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long v) { this.userId = v; }
    public Long getPackId() { return packId; }
    public void setPackId(Long v) { this.packId = v; }
    public String getPlanCode() { return planCode; }
    public void setPlanCode(String v) { this.planCode = v; }
    public Long getSourceInvoiceId() { return sourceInvoiceId; }
    public void setSourceInvoiceId(Long v) { this.sourceInvoiceId = v; }
    public Instant getPeriodStart() { return periodStart; }
    public void setPeriodStart(Instant v) { this.periodStart = v; }
    public Instant getPeriodEnd() { return periodEnd; }
    public void setPeriodEnd(Instant v) { this.periodEnd = v; }
    public Long getReservationId() { return reservationId; }
    public void setReservationId(Long v) { this.reservationId = v; }
    public Instant getCreatedAt() { return createdAt; }
}
