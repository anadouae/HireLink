package ma.ensat.hirelink.model;

import jakarta.persistence.*;

import java.time.Instant;

/** Justificatif d'un expert (identité, diplôme, certification, référence, portfolio) : un lien et/ou un fichier, revu par l'administration. */
@Entity
@Table(name = "expert_proofs", indexes = @Index(name = "idx_expert_proof_trainer", columnList = "trainer_id"))
public class ExpertProof {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trainer_id", nullable = false)
    private Long trainerId;

    /** IDENTITY, DIPLOMA, CERTIFICATION, REFERENCE ou PORTFOLIO. */
    @Column(nullable = false, length = 20)
    private String kind;

    @Column(nullable = false, length = 160)
    private String label;

    @Column(length = 500)
    private String url;

    @Column(name = "storage_key", length = 255)
    private String storageKey;

    @Column(name = "file_name", length = 200)
    private String fileName;

    @Column(name = "file_size", nullable = false)
    private int fileSize;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Long getTrainerId() { return trainerId; }
    public void setTrainerId(Long v) { this.trainerId = v; }
    public String getKind() { return kind; }
    public void setKind(String v) { this.kind = v; }
    public String getLabel() { return label; }
    public void setLabel(String v) { this.label = v; }
    public String getUrl() { return url; }
    public void setUrl(String v) { this.url = v; }
    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String v) { this.storageKey = v; }
    public String getFileName() { return fileName; }
    public void setFileName(String v) { this.fileName = v; }
    public int getFileSize() { return fileSize; }
    public void setFileSize(int v) { this.fileSize = v; }
    public Instant getCreatedAt() { return createdAt; }
}
