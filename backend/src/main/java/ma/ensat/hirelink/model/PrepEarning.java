package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** Gain d'un expert pour une séance terminée : part expert / part plateforme du montant payé. */
@Entity
@Table(name = "prep_earnings", indexes = @Index(name = "idx_prep_earning_trainer", columnList = "trainer_id, status"))
public class PrepEarning {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reservation_id", nullable = false, unique = true)
    private Long reservationId;

    @Column(name = "trainer_id", nullable = false)
    private Long trainerId;

    @Column(name = "gross_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal grossAmount;

    @Column(name = "expert_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal expertAmount;

    @Column(name = "platform_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal platformAmount;

    @Column(name = "expert_share_pct", nullable = false)
    private int expertSharePct;

    @Column(nullable = false, length = 8)
    private String currency = "MAD";

    /** DUE (à verser) | PAID (versé) */
    @Column(nullable = false, length = 16)
    private String status = "DUE";

    @Column(name = "payout_ref", length = 80)
    private String payoutRef;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "paid_by_user_id")
    private Long paidByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Long getReservationId() { return reservationId; }
    public void setReservationId(Long v) { this.reservationId = v; }
    public Long getTrainerId() { return trainerId; }
    public void setTrainerId(Long v) { this.trainerId = v; }
    public BigDecimal getGrossAmount() { return grossAmount; }
    public void setGrossAmount(BigDecimal v) { this.grossAmount = v; }
    public BigDecimal getExpertAmount() { return expertAmount; }
    public void setExpertAmount(BigDecimal v) { this.expertAmount = v; }
    public BigDecimal getPlatformAmount() { return platformAmount; }
    public void setPlatformAmount(BigDecimal v) { this.platformAmount = v; }
    public int getExpertSharePct() { return expertSharePct; }
    public void setExpertSharePct(int v) { this.expertSharePct = v; }
    public String getCurrency() { return currency; }
    public void setCurrency(String v) { this.currency = v; }
    public String getStatus() { return status; }
    public void setStatus(String v) { this.status = v; }
    public String getPayoutRef() { return payoutRef; }
    public void setPayoutRef(String v) { this.payoutRef = v; }
    public Instant getPaidAt() { return paidAt; }
    public void setPaidAt(Instant v) { this.paidAt = v; }
    public Long getPaidByUserId() { return paidByUserId; }
    public void setPaidByUserId(Long v) { this.paidByUserId = v; }
    public Instant getCreatedAt() { return createdAt; }
}
