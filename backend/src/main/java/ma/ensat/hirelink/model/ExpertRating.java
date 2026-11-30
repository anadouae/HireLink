package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Avis d'un candidat sur l'expert, une seule fois par séance terminée. */
@Entity
@Table(name = "expert_ratings", indexes = @Index(name = "idx_expert_rating_trainer", columnList = "trainer_id, hidden"))
public class ExpertRating {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reservation_id", nullable = false, unique = true)
    private Long reservationId;

    @Column(name = "trainer_id", nullable = false)
    private Long trainerId;

    @Column(name = "candidate_user_id", nullable = false)
    private Long candidateUserId;

    /** De 1 à 5. */
    @Column(nullable = false)
    private int stars;

    @Column(length = 1000)
    private String comment;

    /** Masqué par l'administration : n'entre plus dans la moyenne affichée. */
    @Column(nullable = false)
    private boolean hidden = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** Réponse publique de l'expert, facultative. */
    @Column(name = "expert_reply", length = 1000)
    private String expertReply;

    @Column(name = "replied_at")
    private Instant repliedAt;

    public Long getId() { return id; }
    public Long getReservationId() { return reservationId; }
    public void setReservationId(Long v) { this.reservationId = v; }
    public Long getTrainerId() { return trainerId; }
    public void setTrainerId(Long v) { this.trainerId = v; }
    public Long getCandidateUserId() { return candidateUserId; }
    public void setCandidateUserId(Long v) { this.candidateUserId = v; }
    public int getStars() { return stars; }
    public void setStars(int v) { this.stars = v; }
    public String getComment() { return comment; }
    public void setComment(String v) { this.comment = v; }
    public boolean isHidden() { return hidden; }
    public void setHidden(boolean v) { this.hidden = v; }
    public Instant getCreatedAt() { return createdAt; }
    public String getExpertReply() { return expertReply; }
    public void setExpertReply(String v) { this.expertReply = v; }
    public Instant getRepliedAt() { return repliedAt; }
    public void setRepliedAt(Instant v) { this.repliedAt = v; }
}
