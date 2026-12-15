package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.PrepSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PrepSessionRepository extends JpaRepository<PrepSession, Long> {
    List<PrepSession> findByReservationIdOrderBySessionNoAsc(Long reservationId);
    Optional<PrepSession> findByReservationIdAndSessionNo(Long reservationId, int sessionNo);

    @Query("""
            SELECT s FROM PrepSession s
            WHERE s.status IN ('PLANNED', 'REPORTED')
              AND s.startsAt IS NOT NULL AND s.startsAt > :now AND s.startsAt <= :limit
              AND s.reminderSentAt IS NULL
            ORDER BY s.startsAt ASC
            """)
    List<PrepSession> findToRemind(@Param("now") Instant now, @Param("limit") Instant limit);

    @Query("""
            SELECT s FROM PrepSession s
            WHERE s.status IN ('PLANNED', 'REPORTED')
              AND s.startsAt IS NOT NULL AND s.startsAt < :cutoff
              AND s.incidentType IS NULL
            ORDER BY s.startsAt ASC
            """)
    List<PrepSession> findToAutoValidate(@Param("cutoff") Instant cutoff);

    @Query("""
            SELECT s FROM PrepSession s
            WHERE s.status IN ('PLANNED', 'REPORTED')
              AND s.startsAt IS NOT NULL AND s.startsAt > :now
              AND s.startsAt <= :warnFrom AND s.limitWarnedAt IS NULL
              AND s.rescheduleUsed = false
            ORDER BY s.startsAt ASC
            """)
    List<PrepSession> findToWarnLimit(@Param("now") Instant now, @Param("warnFrom") Instant warnFrom);

    @Modifying
    @Query("UPDATE PrepSession s SET s.reminderSentAt = :at WHERE s.id = :id AND s.reminderSentAt IS NULL")
    int markReminded(@Param("id") Long id, @Param("at") Instant at);

    @Modifying
    @Query("UPDATE PrepSession s SET s.reminderSentAt = NULL WHERE s.id = :id")
    int releaseReminder(@Param("id") Long id);

    @Modifying
    @Query("UPDATE PrepSession s SET s.limitWarnedAt = :at WHERE s.id = :id AND s.limitWarnedAt IS NULL")
    int markLimitWarned(@Param("id") Long id, @Param("at") Instant at);
}
