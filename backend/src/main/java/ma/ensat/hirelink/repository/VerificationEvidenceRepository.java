package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.VerificationEvidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VerificationEvidenceRepository extends JpaRepository<VerificationEvidence, Long> {
    List<VerificationEvidence> findByCaseIdOrderByCreatedAtAsc(Long caseId);
    Optional<VerificationEvidence> findByIdAndOwnerUserId(Long id, Long ownerUserId);
    long countByCaseId(Long caseId);
    long countByCaseIdAndScope(Long caseId, String scope);
    long countByCaseIdAndKind(Long caseId, String kind);
    long countByCaseIdAndStatus(Long caseId, String status);
}
