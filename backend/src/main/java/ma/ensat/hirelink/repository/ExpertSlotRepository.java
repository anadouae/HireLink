package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.ExpertSlot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ExpertSlotRepository extends JpaRepository<ExpertSlot, Long> {
    List<ExpertSlot> findByTrainerIdAndEndsAtAfterOrderByStartsAtAsc(Long trainerId, Instant after);
    List<ExpertSlot> findByTrainerIdAndReservationIdIsNullAndStartsAtAfterOrderByStartsAtAsc(Long trainerId, Instant after);
    List<ExpertSlot> findByReservationIdOrderBySessionNoAsc(Long reservationId);

    @Query("SELECT COUNT(s) FROM ExpertSlot s WHERE s.trainerId = :trainerId AND s.startsAt < :end AND s.endsAt > :start")
    long countOverlapping(@Param("trainerId") Long trainerId, @Param("start") Instant start, @Param("end") Instant end);

    /** Verrou de réservation : n'aboutit que si le créneau est encore libre (aucune double réservation). */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE ExpertSlot s SET s.reservationId = :reservationId, s.sessionNo = :sessionNo, s.heldUntil = :heldUntil WHERE s.id = :slotId AND s.trainerId = :trainerId AND s.reservationId IS NULL")
    int claim(@Param("slotId") Long slotId, @Param("trainerId") Long trainerId, @Param("reservationId") Long reservationId,
              @Param("sessionNo") Integer sessionNo, @Param("heldUntil") Instant heldUntil);

    /** Paiement autorisé : le créneau retenu devient tenu jusqu'à la réponse de l'expert. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE ExpertSlot s SET s.heldUntil = NULL WHERE s.reservationId = :reservationId")
    int markHeldFirm(@Param("reservationId") Long reservationId);

    List<ExpertSlot> findByHeldUntilBefore(Instant now);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE ExpertSlot s SET s.meetingUrl = :url WHERE s.id = :id")
    int setMeetingUrl(@Param("id") Long id, @Param("url") String url);

    List<ExpertSlot> findByTrainerIdAndStartsAtLessThanAndEndsAtGreaterThanOrderByStartsAtAsc(Long trainerId, Instant to, Instant from);

    /** Libère la réservation : un créneau ponctuel redevient libre, un créneau issu des horaires de la semaine est supprimé
     *  (la plage reste proposée par les horaires). */
    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM ExpertSlot s WHERE s.reservationId = :reservationId AND s.sessionNo >= :fromNo AND s.source = 'WEEKLY'")
    int deleteWeeklyFor(@Param("reservationId") Long reservationId, @Param("fromNo") int fromNo);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE ExpertSlot s SET s.reservationId = NULL, s.sessionNo = NULL, s.heldUntil = NULL WHERE s.reservationId = :reservationId AND s.sessionNo >= :fromNo")
    int releaseManual(@Param("reservationId") Long reservationId, @Param("fromNo") int fromNo);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM ExpertSlot s WHERE s.reservationId = :reservationId AND s.sessionNo = :no AND s.source = 'WEEKLY'")
    int deleteWeeklySession(@Param("reservationId") Long reservationId, @Param("no") int no);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE ExpertSlot s SET s.reservationId = NULL, s.sessionNo = NULL, s.heldUntil = NULL WHERE s.reservationId = :reservationId AND s.sessionNo = :no")
    int releaseManualSession(@Param("reservationId") Long reservationId, @Param("no") int no);

    /** Libère les séances à partir de la n° fromNo : un créneau ponctuel redevient libre, un créneau issu des horaires
     *  de la semaine est supprimé (la plage reste proposée par les horaires). */
    default int releaseFrom(Long reservationId, int fromNo) {
        return deleteWeeklyFor(reservationId, fromNo) + releaseManual(reservationId, fromNo);
    }

    default int release(Long reservationId) {
        return releaseFrom(reservationId, 1);
    }

    default int releaseSession(Long reservationId, int no) {
        return deleteWeeklySession(reservationId, no) + releaseManualSession(reservationId, no);
    }
}
