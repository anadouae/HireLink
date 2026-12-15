package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PrepReservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PrepReservationRepository extends JpaRepository<PrepReservation, Long> {
    List<PrepReservation> findByCandidateIdOrderByCreatedAtDesc(Long candidateId);

    @Query("SELECT DISTINCT r FROM PrepReservation r JOIN FETCH r.pack LEFT JOIN FETCH r.trainer JOIN FETCH r.candidate ORDER BY r.createdAt DESC")
    List<PrepReservation> findAllFetched();

    Optional<PrepReservation> findByIdempotencyKey(String idempotencyKey);

    Optional<PrepReservation> findByIdAndCandidateId(Long id, Long candidateId);

    /** Demandes non payées encore ouvertes pour un pack : reprises au lieu d'en créer une seconde. */
    @Query("""
            SELECT r FROM PrepReservation r LEFT JOIN FETCH r.trainer
            WHERE r.candidate.id = :candidateId AND r.pack.id = :packId
              AND r.status = 'PENDING' AND r.paymentStatus IN ('UNPAID', 'FAILED')
            ORDER BY r.createdAt DESC
            """)
    List<PrepReservation> findOpenDrafts(@Param("candidateId") Long candidateId, @Param("packId") Long packId);

    /** Pack déjà réglé et encore en cours : le candidat ne peut pas en acheter un second exemplaire. */
    @Query("""
            SELECT COUNT(r) FROM PrepReservation r
            WHERE r.candidate.id = :candidateId AND r.pack.id = :packId
              AND r.paymentStatus IN ('AUTHORIZED', 'PAID')
              AND r.status IN ('PENDING', 'CONFIRMED', 'SCHEDULED', 'IN_PROGRESS')
            """)
    long countActivePaidPack(@Param("candidateId") Long candidateId, @Param("packId") Long packId);

    @Query("""
            SELECT r FROM PrepReservation r
            JOIN FETCH r.pack JOIN FETCH r.candidate JOIN FETCH r.trainer t LEFT JOIN FETCH t.user
            WHERE t.user.id = :userId AND r.paymentStatus IN ('AUTHORIZED', 'PAID')
            ORDER BY r.createdAt DESC
            """)
    List<PrepReservation> findPaidForTrainerUser(@Param("userId") Long userId);

    /** Demandes héritées de l'ancien flux : montant autorisé mais jamais débité, encore ouvertes. */
    @Query("""
            SELECT r FROM PrepReservation r
            JOIN FETCH r.pack JOIN FETCH r.candidate LEFT JOIN FETCH r.trainer t LEFT JOIN FETCH t.user
            WHERE r.paymentStatus = 'AUTHORIZED'
              AND r.status NOT IN ('CANCELLED', 'COMPLETED')
            ORDER BY r.createdAt ASC
            """)
    List<PrepReservation> findLegacyAuthorized();

    /** Candidats réellement engagés auprès de l'expert : montant bloqué ou débité, demande encore ouverte. */
    @Query("""
            SELECT COUNT(DISTINCT r.candidate.id) FROM PrepReservation r
            WHERE r.trainer.id = :trainerId
              AND r.paymentStatus IN ('AUTHORIZED', 'PAID')
              AND r.status IN ('PENDING', 'CONFIRMED', 'SCHEDULED', 'IN_PROGRESS')
            """)
    long countActiveCandidates(@Param("trainerId") Long trainerId);

    /** Idem en excluant un candidat : une personne déjà accompagnée ne remplit pas un second siège. */
    @Query("""
            SELECT COUNT(DISTINCT r.candidate.id) FROM PrepReservation r
            WHERE r.trainer.id = :trainerId
              AND r.candidate.id <> :candidateId
              AND r.paymentStatus IN ('AUTHORIZED', 'PAID')
              AND r.status IN ('PENDING', 'CONFIRMED', 'SCHEDULED', 'IN_PROGRESS')
            """)
    long countActiveCandidatesExcluding(@Param("trainerId") Long trainerId, @Param("candidateId") Long candidateId);

    /** Séances payées planifiées dans la fenêtre de rappel et jamais rappelées. */
    @Query("""
            SELECT r FROM PrepReservation r
            JOIN FETCH r.pack JOIN FETCH r.candidate LEFT JOIN FETCH r.trainer t LEFT JOIN FETCH t.user
            WHERE r.paymentStatus = 'PAID'
              AND r.reminderSentAt IS NULL
              AND r.scheduledAt IS NOT NULL
              AND r.scheduledAt > :now
              AND r.scheduledAt <= :limit
              AND r.status IN ('CONFIRMED', 'SCHEDULED', 'IN_PROGRESS')
            ORDER BY r.scheduledAt ASC
            """)
    List<PrepReservation> findSessionsToRemind(@Param("now") Instant now, @Param("limit") Instant limit);

    /** Réservation atomique du rappel : un seul appelant sur deux obtient 1 ; une prise ancienne est re-prenable. */
    @Modifying
    @Query("""
            UPDATE PrepReservation r SET r.reminderSentAt = :at
            WHERE r.id = :id AND (r.reminderSentAt IS NULL OR r.reminderSentAt < :staleBefore)
            """)
    int claimSessionReminder(@Param("id") Long id, @Param("at") Instant at, @Param("staleBefore") Instant staleBefore);

    /** L'envoi a échoué : le rappel repart au cycle suivant. */
    @Modifying
    @Query("UPDATE PrepReservation r SET r.reminderSentAt = NULL WHERE r.id = :id")
    int releaseSessionReminder(@Param("id") Long id);
}
