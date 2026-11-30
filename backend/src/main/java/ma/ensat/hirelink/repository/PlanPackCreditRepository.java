package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PlanPackCredit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PlanPackCreditRepository extends JpaRepository<PlanPackCredit, Long> {
    List<PlanPackCredit> findByUserIdAndPackIdOrderByPeriodStartDesc(Long userId, Long packId);
    Optional<PlanPackCredit> findByReservationId(Long reservationId);
}
