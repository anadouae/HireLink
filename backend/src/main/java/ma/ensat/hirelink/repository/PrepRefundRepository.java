package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PrepRefund;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PrepRefundRepository extends JpaRepository<PrepRefund, Long> {
    List<PrepRefund> findByReservationIdOrderByCreatedAtDesc(Long reservationId);
}
