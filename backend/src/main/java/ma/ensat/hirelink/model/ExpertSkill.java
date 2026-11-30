package ma.ensat.hirelink.model;

import jakarta.persistence.*;

/** Compétence affichée sur le profil d'un expert, rangée par catégorie, niveau de 1 à 5. */
@Entity
@Table(name = "expert_skills", indexes = @Index(name = "idx_expert_skill_trainer", columnList = "trainer_id, sort_order"))
public class ExpertSkill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trainer_id", nullable = false)
    private Long trainerId;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false, length = 40)
    private String category;

    @Column(nullable = false)
    private int level;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public Long getId() { return id; }
    public Long getTrainerId() { return trainerId; }
    public void setTrainerId(Long v) { this.trainerId = v; }
    public String getName() { return name; }
    public void setName(String v) { this.name = v; }
    public String getCategory() { return category; }
    public void setCategory(String v) { this.category = v; }
    public int getLevel() { return level; }
    public void setLevel(int v) { this.level = v; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int v) { this.sortOrder = v; }
}
