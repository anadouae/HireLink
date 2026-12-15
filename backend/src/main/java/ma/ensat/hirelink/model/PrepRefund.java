package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** Remboursement tracé d'une séance (prix du pack ÷ nombre de séances, commission incluse). */
@Entity
@Table(name = "prep_refunds", indexes = @Index(name = "idx_prep_refund_res", columnList = "reservation_id, created_at"))
public class PrepRefund {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    @Column(name = "session_id")
    private Long sessionId;

    @Column(name = "session_no")
    private Integer sessionNo;

    @Column(name = "trainer_id")
    private Long trainerId;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    /** EXPERT_CANCEL | EXPERT_ABSENT | EXPERT_SUSPENDED | PACK_EXPIRED_EXPERT_FAULT | EXCEPTIONAL */
    @Column(nullable = false, length = 40)
    private String reason;

    @Column(name = "provider_ref", length = 80)
    private String providerRef;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Long getReservationId() { return reservationId; }
    public void setReservationId(Long v) { this.reservationId = v; }
    public Long getSessionId() { return sessionId; }
    public void setSessionId(Long v) { this.sessionId = v; }
    public Integer getSessionNo() { return sessionNo; }
    public void setSessionNo(Integer v) { this.sessionNo = v; }
    public Long getTrainerId() { return trainerId; }
    public void setTrainerId(Long v) { this.trainerId = v; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal v) { this.amount = v; }
    public String getReason() { return reason; }
    public void setReason(String v) { this.reason = v; }
    public String getProviderRef() { return providerRef; }
    public void setProviderRef(String v) { this.providerRef = v; }
    public Instant getCreatedAt() { return createdAt; }
}
