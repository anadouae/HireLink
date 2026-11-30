package ma.ensat.hirelink.model;

import jakarta.persistence.*;

/** Plage récurrente de la semaine (heure du Maroc), découpée en créneaux réservables. */
@Entity
@Table(name = "expert_weekly_hours", indexes = @Index(name = "idx_expert_weekly_trainer", columnList = "trainer_id, day_of_week"))
public class ExpertWeeklyHours {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trainer_id", nullable = false)
    private Long trainerId;

    /** 1 = lundi … 7 = dimanche. */
    @Column(name = "day_of_week", nullable = false)
    private int dayOfWeek;

    /** Minutes depuis minuit. */
    @Column(name = "start_minute", nullable = false)
    private int startMinute;

    @Column(name = "end_minute", nullable = false)
    private int endMinute;

    @Column(name = "slot_minutes", nullable = false)
    @org.hibernate.annotations.ColumnDefault("60")
    private int slotMinutes = 60;

    public Long getId() { return id; }
    public Long getTrainerId() { return trainerId; }
    public void setTrainerId(Long v) { this.trainerId = v; }
    public int getDayOfWeek() { return dayOfWeek; }
    public void setDayOfWeek(int v) { this.dayOfWeek = v; }
    public int getStartMinute() { return startMinute; }
    public void setStartMinute(int v) { this.startMinute = v; }
    public int getEndMinute() { return endMinute; }
    public void setEndMinute(int v) { this.endMinute = v; }
    public int getSlotMinutes() { return slotMinutes; }
    public void setSlotMinutes(int v) { this.slotMinutes = v; }
}
