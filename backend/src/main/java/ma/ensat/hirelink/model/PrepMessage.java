package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Message échangé entre le candidat et l'expert, rattaché à une réservation. */
@Entity
@Table(name = "prep_messages", indexes = @Index(name = "idx_prep_msg_res", columnList = "reservation_id, id"))
public class PrepMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    @Column(name = "sender_user_id", nullable = false)
    private Long senderUserId;

    /** CANDIDAT | EXPERT */
    @Column(name = "sender_role", nullable = false, length = 16)
    private String senderRole;

    @Column(nullable = false, length = 2000)
    private String body;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** Pièce jointe privée (document du pack, CV annoté…) : visible du candidat, de l'expert et de l'administration. */
    @Column(name = "attachment_storage", length = 200)
    private String attachmentStorage;

    @Column(name = "attachment_name", length = 160)
    private String attachmentName;

    @Column(name = "attachment_size")
    private Integer attachmentSize;

    public Long getId() { return id; }
    public Long getReservationId() { return reservationId; }
    public void setReservationId(Long v) { this.reservationId = v; }
    public Long getSenderUserId() { return senderUserId; }
    public void setSenderUserId(Long v) { this.senderUserId = v; }
    public String getSenderRole() { return senderRole; }
    public void setSenderRole(String v) { this.senderRole = v; }
    public String getBody() { return body; }
    public void setBody(String v) { this.body = v; }
    public Instant getCreatedAt() { return createdAt; }
    public String getAttachmentStorage() { return attachmentStorage; }
    public void setAttachmentStorage(String v) { this.attachmentStorage = v; }
    public String getAttachmentName() { return attachmentName; }
    public void setAttachmentName(String v) { this.attachmentName = v; }
    public Integer getAttachmentSize() { return attachmentSize; }
    public void setAttachmentSize(Integer v) { this.attachmentSize = v; }
}
