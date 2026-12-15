package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.ApplicationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ApplicationRepository extends JpaRepository<Application, Long> {
    List<Application> findByCandidateId(Long candidateId);

    /** Liste affichée : ordre décidé côté serveur, la plus récente en tête, l'identifiant départage deux envois simultanés. */
    List<Application> findByCandidateIdOrderBySubmittedAtDescIdDesc(Long candidateId);
    List<Application> findByJobOfferId(Long jobOfferId);

    // Pipeline : offre, recruteur de l'offre, organisation, candidat et étape lus dans la même requête
    // (toDto lit ces cinq relations pour chaque dossier ; sans JOIN FETCH, une lecture par relation distincte).
    @Query("""
            SELECT a FROM Application a JOIN FETCH a.jobOffer o JOIN FETCH o.recruiter LEFT JOIN FETCH o.organization
            JOIN FETCH a.candidate LEFT JOIN FETCH a.pipelineStage
            """)
    List<Application> findAllFetched();

    @Query("""
            SELECT a FROM Application a JOIN FETCH a.jobOffer o JOIN FETCH o.recruiter LEFT JOIN FETCH o.organization
            JOIN FETCH a.candidate LEFT JOIN FETCH a.pipelineStage
            WHERE o.recruiter.id IN :recruiterIds
            """)
    List<Application> findByJobOfferRecruiterIdIn(@Param("recruiterIds") Collection<Long> recruiterIds);

    @Query("""
            SELECT a FROM Application a JOIN FETCH a.jobOffer o JOIN FETCH o.recruiter LEFT JOIN FETCH o.organization
            JOIN FETCH a.candidate LEFT JOIN FETCH a.pipelineStage
            WHERE a.assignedHmUserId = :hmId
            """)
    List<Application> findByAssignedHmUserId(@Param("hmId") Long hmId);

    /** Dossiers d'une offre avec candidat et étape (une requête ; l'ancien findByJobOfferId lisait chaque candidat à part). */
    @Query("""
            SELECT a FROM Application a JOIN FETCH a.jobOffer o JOIN FETCH o.recruiter LEFT JOIN FETCH o.organization
            JOIN FETCH a.candidate LEFT JOIN FETCH a.pipelineStage
            WHERE o.id = :offerId
            """)
    List<Application> findByJobOfferIdFetched(@Param("offerId") Long offerId);

    Optional<Application> findByCandidateIdAndJobOfferId(Long candidateId, Long jobOfferId);

    long countByCandidateIdAndSubmittedAtAfter(Long candidateId, Instant after);

    long countByStatus(ApplicationStatus status);

    long countByPipelineStageId(Long pipelineStageId);

    List<Application> findByPipelineStageId(Long pipelineStageId);

    @Query("""
            SELECT a FROM Application a JOIN FETCH a.jobOffer o JOIN FETCH a.candidate
            WHERE a.responseDeadline IS NOT NULL
              AND a.responseDeadline < :now
              AND a.slaBreachNotified = false
              AND a.status NOT IN :terminals
            """)
    List<Application> findSlaBreaches(
            @Param("now") Instant now,
            @Param("terminals") Collection<ApplicationStatus> terminals
    );

    @Query("""
            SELECT a FROM Application a JOIN FETCH a.jobOffer o JOIN FETCH a.candidate
            WHERE a.status = ma.ensat.hirelink.model.ApplicationStatus.INTERVIEW
              AND a.interviewAt > :now AND a.interviewAt <= :limit
              AND (a.interviewStatus IS NULL OR a.interviewStatus <> :cancelled)
              AND (a.interviewReminderSent IS NULL OR a.interviewReminderSent = false)
            """)
    List<Application> findInterviewsToRemind(
            @Param("now") Instant now,
            @Param("limit") Instant limit,
            @Param("cancelled") String cancelled
    );

    /**
     * Réservation atomique du rappel J-1 : un seul appelant sur deux obtient 1.
     * Une réservation plus ancienne que {@code staleBefore} est re-prenable, pour qu'une instance
     * arrêtée brutalement ne perde pas le rappel.
     */
    @Modifying
    @Query("""
            UPDATE Application a SET a.interviewReminderClaimedAt = :claimedAt
            WHERE a.id = :id
              AND (a.interviewReminderSent IS NULL OR a.interviewReminderSent = false)
              AND (a.interviewReminderClaimedAt IS NULL OR a.interviewReminderClaimedAt < :staleBefore)
            """)
    int claimInterviewReminder(
            @Param("id") Long id,
            @Param("claimedAt") Instant claimedAt,
            @Param("staleBefore") Instant staleBefore
    );

    /** Libère la réservation quand l'envoi échoue : le prochain cycle réessaiera. */
    @Modifying
    @Query("UPDATE Application a SET a.interviewReminderClaimedAt = NULL WHERE a.id = :id")
    int releaseInterviewReminder(@Param("id") Long id);

    /** (organisation, recruteur, candidature, première réponse) — la matière première des vélocités mesurées. */
    @Query("""
            SELECT o.recruiter.assignedOrgId, o.recruiter.id, a.submittedAt, a.firstDecisionAt
            FROM Application a JOIN a.jobOffer o
            WHERE a.firstDecisionAt IS NOT NULL AND a.submittedAt >= :since
            """)
    List<Object[]> findDecidedDurations(@Param("since") Instant since);

    /** (offre, nombre de dossiers) en une requête : le tableau admin affiche 100+ offres d'un coup. */
    @Query("SELECT a.jobOffer.id, COUNT(a) FROM Application a GROUP BY a.jobOffer.id")
    List<Object[]> countGroupedByOffer();

    @Query("""
            SELECT a FROM Application a JOIN FETCH a.candidate c JOIN FETCH a.jobOffer o
            WHERE LOWER(c.fullName) LIKE :like OR LOWER(c.email) LIKE :like OR LOWER(o.title) LIKE :like
            ORDER BY a.id DESC
            """)
    List<Application> search(@Param("like") String like, org.springframework.data.domain.Pageable page);
}
