package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import java.time.LocalDate;

/** Journée fermée par l'expert : aucun créneau libre n'y est proposé. */
@Entity
@Table(name = "expert_blocked_days",
        uniqueConstraints = @UniqueConstraint(name = "uk_expert_blocked_day", columnNames = {"trainer_id", "day"}))
public class ExpertBlockedDay {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trainer_id", nullable = false)
    private Long trainerId;

    @Column(nullable = false)
    private LocalDate day;

    @Column(length = 120)
    private String note;

    public Long getId() { return id; }
    public Long getTrainerId() { return trainerId; }
    public void setTrainerId(Long v) { this.trainerId = v; }
    public LocalDate getDay() { return day; }
    public void setDay(LocalDate v) { this.day = v; }
    public String getNote() { return note; }
    public void setNote(String v) { this.note = v; }
}
