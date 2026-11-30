package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ExpertApplication;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ExpertApplicationRepository extends JpaRepository<ExpertApplication, Long> {
    List<ExpertApplication> findAllByOrderByCreatedAtDesc();
    List<ExpertApplication> findByStatusOrderByCreatedAtDesc(String status);
    boolean existsByEmailIgnoreCaseAndStatus(String email, String status);
}
