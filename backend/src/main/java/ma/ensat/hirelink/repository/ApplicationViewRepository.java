package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ApplicationView;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface ApplicationViewRepository extends JpaRepository<ApplicationView, Long> {
    List<ApplicationView> findByApplicationIdOrderByViewedAtDesc(Long applicationId);
    boolean existsByApplicationIdAndViewerUserId(Long applicationId, Long viewerUserId);
    boolean existsByApplicationIdAndViewerUserIdAndViewedAtAfter(Long applicationId, Long viewerUserId, Instant after);
}
