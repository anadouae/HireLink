package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.JobAlertSubscription;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface JobAlertSubscriptionRepository extends JpaRepository<JobAlertSubscription, Long> {
    List<JobAlertSubscription> findByUserIdAndActiveTrueOrderByUpdatedAtDesc(Long userId);
    List<JobAlertSubscription> findByActiveTrue();
    Optional<JobAlertSubscription> findByIdAndUserId(Long id, Long userId);
}
