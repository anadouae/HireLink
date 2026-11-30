package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PrepReservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PrepReservationRepository extends JpaRepository<PrepReservation, Long> {
    List<PrepReservation> findByCandidateIdOrderByCreatedAtDesc(Long candidateId);

    @Query("SELECT DISTINCT r FROM PrepReservation r JOIN FETCH r.pack LEFT JOIN FETCH r.trainer JOIN FETCH r.candidate ORDER BY r.createdAt DESC")
    List<PrepReservation> findAllFetched();

    @Query("SELECT DISTINCT r FROM PrepReservation r JOIN FETCH r.pack LEFT JOIN FETCH r.trainer JOIN FETCH r.candidate WHERE r.status = :status ORDER BY r.createdAt DESC")
    List<PrepReservation> findByStatusFetched(@Param("status") String status);

    Optional<PrepReservation> findByIdempotencyKey(String idempotencyKey);

    Optional<PrepReservation> findByIdAndCandidateId(Long id, Long candidateId);

    @Query("""
            SELECT r FROM PrepReservation r
            JOIN FETCH r.pack JOIN FETCH r.candidate JOIN FETCH r.trainer t LEFT JOIN FETCH t.user
            WHERE t.user.id = :userId AND r.paymentStatus = 'PAID'
            ORDER BY r.createdAt DESC
            """)
    List<PrepReservation> findPaidForTrainerUser(@Param("userId") Long userId);
}
