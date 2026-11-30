package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Créneau proposé par un expert ; réservé quand reservation_id est renseigné (une séance d'une réservation). */
@Entity
@Table(name = "expert_slots", indexes = @Index(name = "idx_expert_slot_trainer", columnList = "trainer_id, starts_at"),
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_expert_slot_start", columnNames = {"trainer_id", "starts_at"}),
                @UniqueConstraint(name = "uk_expert_slot_session", columnNames = {"reservation_id", "session_no"})})
public class ExpertSlot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trainer_id", nullable = false)
    private Long trainerId;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    /** MANUAL : créneau ponctuel publié par l'expert ; WEEKLY : créé à la réservation depuis ses horaires de la semaine. */
    @Column(nullable = false, length = 16)
    @org.hibernate.annotations.ColumnDefault("'MANUAL'")
    private String source = "MANUAL";

    @Column(name = "reservation_id")
    private Long reservationId;

    /** Numéro de la séance de l'accompagnement (1 à N) quand le créneau est réservé. */
    @Column(name = "session_no")
    private Integer sessionNo;

    /** Lien de la visioconférence de la séance (lien personnel de l'expert ou salle générée). */
    @Column(name = "meeting_url", length = 300)
    private String meetingUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Long getTrainerId() { return trainerId; }
    public void setTrainerId(Long v) { this.trainerId = v; }
    public Instant getStartsAt() { return startsAt; }
    public void setStartsAt(Instant v) { this.startsAt = v; }
    public Instant getEndsAt() { return endsAt; }
    public void setEndsAt(Instant v) { this.endsAt = v; }
    public String getSource() { return source; }
    public void setSource(String v) { this.source = v; }
    public String getMeetingUrl() { return meetingUrl; }
    public void setMeetingUrl(String v) { this.meetingUrl = v; }
    public Integer getSessionNo() { return sessionNo; }
    public void setSessionNo(Integer v) { this.sessionNo = v; }
    public Long getReservationId() { return reservationId; }
    public void setReservationId(Long v) { this.reservationId = v; }
}
