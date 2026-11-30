package ma.ensat.hirelink.model;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

@Entity
@Table(name = "offer_pipeline_stages", indexes = {
        @Index(name = "idx_ops_offer", columnList = "job_offer_id"),
        @Index(name = "idx_ops_offer_pos", columnList = "job_offer_id, position_index")
})
public class OfferPipelineStage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "job_offer_id", nullable = false)
    private JobOffer jobOffer;

    @Column(nullable = false, length = 80)
    private String label;

    /** Libellé vu par le candidat ; si null, mapping public du system_code ou le label. */
    @Column(name = "candidate_label", length = 80)
    private String candidateLabel;

    @Column(name = "position_index", nullable = false)
    private int positionIndex;

    /** SUBMITTED|SCREENING|SHORTLISTED|INTERVIEW — null pour une étape personnalisée. */
    @Column(name = "system_code", length = 32)
    private String systemCode;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public JobOffer getJobOffer() { return jobOffer; }
    public void setJobOffer(JobOffer jobOffer) { this.jobOffer = jobOffer; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getCandidateLabel() { return candidateLabel; }
    public void setCandidateLabel(String candidateLabel) { this.candidateLabel = candidateLabel; }
    public int getPositionIndex() { return positionIndex; }
    public void setPositionIndex(int positionIndex) { this.positionIndex = positionIndex; }
    public String getSystemCode() { return systemCode; }
    public void setSystemCode(String systemCode) { this.systemCode = systemCode; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
}
