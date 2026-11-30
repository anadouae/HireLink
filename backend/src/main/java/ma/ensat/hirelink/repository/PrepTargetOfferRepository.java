package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PrepTargetOffer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PrepTargetOfferRepository extends JpaRepository<PrepTargetOffer, Long> {
    List<PrepTargetOffer> findByReservationIdOrderByIdAsc(Long reservationId);
    long countByReservationId(Long reservationId);
}
