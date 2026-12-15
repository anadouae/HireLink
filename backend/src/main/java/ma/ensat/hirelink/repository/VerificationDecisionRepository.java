package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.VerificationDecision;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VerificationDecisionRepository extends JpaRepository<VerificationDecision, Long> {
    List<VerificationDecision> findByCaseIdOrderByCreatedAtAsc(Long caseId);
    boolean existsByEvidenceId(Long evidenceId);
}
