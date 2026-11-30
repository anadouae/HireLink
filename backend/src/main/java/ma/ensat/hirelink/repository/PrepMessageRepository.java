package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PrepMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PrepMessageRepository extends JpaRepository<PrepMessage, Long> {
    List<PrepMessage> findTop200ByReservationIdAndIdGreaterThanOrderByIdAsc(Long reservationId, Long afterId);
}
