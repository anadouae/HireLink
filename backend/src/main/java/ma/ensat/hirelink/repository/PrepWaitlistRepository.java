package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PrepWaitlist;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PrepWaitlistRepository extends JpaRepository<PrepWaitlist, Long> {

    @Query("""
            SELECT w FROM PrepWaitlist w JOIN FETCH w.pack LEFT JOIN FETCH w.trainer
            WHERE w.candidate.id = :candidateId ORDER BY w.createdAt DESC
            """)
    List<PrepWaitlist> findMineFetched(@Param("candidateId") Long candidateId);

    Optional<PrepWaitlist> findFirstByCandidateIdAndPackIdAndTrainerIdOrderByCreatedAtDesc(
            Long candidateId, Long packId, Long trainerId);

    Optional<PrepWaitlist> findFirstByCandidateIdAndPackIdAndTrainerIsNullOrderByCreatedAtDesc(
            Long candidateId, Long packId);

    long countByCandidateIdAndStatus(Long candidateId, String status);

    long countByPackIdAndTrainerIdAndStatusAndCreatedAtBefore(
            Long packId, Long trainerId, String status, Instant before);

    long countByPackIdAndTrainerIsNullAndStatusAndCreatedAtBefore(Long packId, String status, Instant before);

    /** Premier de la file pour un expert précis, puis pour le pack entier (n'importe quel expert). */
    Optional<PrepWaitlist> findFirstByPackIdAndTrainerIdAndStatusOrderByCreatedAtAsc(
            Long packId, Long trainerId, String status);

    Optional<PrepWaitlist> findFirstByPackIdAndTrainerIsNullAndStatusOrderByCreatedAtAsc(Long packId, String status);

    /** Nouveau créneau ouvert à tous les packs d'un expert : le premier inscrit, quel que soit le pack. */
    Optional<PrepWaitlist> findFirstByTrainerIdAndStatusOrderByCreatedAtAsc(Long trainerId, String status);

    Optional<PrepWaitlist> findFirstByPackIdAndStatusOrderByCreatedAtAsc(Long packId, String status);

    Optional<PrepWaitlist> findByIdAndCandidateId(Long id, Long candidateId);
}
