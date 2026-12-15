package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.JobOffer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface JobOfferRepository extends JpaRepository<JobOffer, Long> {

    /**
     * Vitrine, fiches entreprise et listes recruteur : recruteur et organisation sont lus dans la
     * même requête. Sans ce chargement, chaque offre relançait deux lectures (D1).
     */
    @Query("""
            SELECT DISTINCT o FROM JobOffer o
            JOIN FETCH o.recruiter
            LEFT JOIN FETCH o.organization
            WHERE o.published = true AND o.suspended = false
            """)
    List<JobOffer> findByPublishedTrueAndSuspendedFalse();

    @Query("""
            SELECT DISTINCT o FROM JobOffer o
            JOIN FETCH o.recruiter
            LEFT JOIN FETCH o.organization
            WHERE o.recruiter.id = :recruiterId
            """)
    List<JobOffer> findByRecruiterId(@Param("recruiterId") Long recruiterId);

    @Query("""
            SELECT DISTINCT o FROM JobOffer o
            JOIN FETCH o.recruiter
            LEFT JOIN FETCH o.organization
            WHERE o.organization.id = :organizationId
            """)
    List<JobOffer> findByOrganizationId(@Param("organizationId") Long organizationId);

    @Query("""
            SELECT DISTINCT o FROM JobOffer o
            JOIN FETCH o.recruiter
            LEFT JOIN FETCH o.organization
            WHERE o.recruiter.id IN :recruiterIds
            """)
    List<JobOffer> findByRecruiterIdIn(@Param("recruiterIds") java.util.Collection<Long> recruiterIds);

    /** Chargement groupé (une requête) des offres HireLink d'une page de résultats, recruteur et organisation inclus. */
    @Query("""
            SELECT DISTINCT o FROM JobOffer o
            JOIN FETCH o.recruiter
            LEFT JOIN FETCH o.organization
            WHERE o.id IN :ids
            """)
    List<JobOffer> findAllFetchedByIdIn(@Param("ids") java.util.Collection<Long> ids);

    /**
     * Vitrine paginée côté serveur : offres ouvertes aux candidats (publiées, non suspendues, ni clôturées ni
     * archivées, date limite non dépassée), plus récentes d'abord, ordre stable (id). Index idx_offer_public_list.
     */
    @Query(value = """
            SELECT o FROM JobOffer o
            JOIN FETCH o.recruiter
            LEFT JOIN FETCH o.organization
            WHERE o.published = true AND o.suspended = false
              AND o.closedAt IS NULL AND o.archivedAt IS NULL
              AND (o.deadline IS NULL OR o.deadline >= :today)
            ORDER BY o.createdAt DESC, o.id DESC
            """,
            countQuery = """
            SELECT COUNT(o) FROM JobOffer o
            WHERE o.published = true AND o.suspended = false
              AND o.closedAt IS NULL AND o.archivedAt IS NULL
              AND (o.deadline IS NULL OR o.deadline >= :today)
            """)
    org.springframework.data.domain.Page<JobOffer> findOpenToCandidates(
            @Param("today") java.time.LocalDate today, org.springframework.data.domain.Pageable pageable);

    long countByPublishedTrue();
    long countBySuspendedTrue();

    @Query("""
            SELECT COUNT(o) FROM JobOffer o
            WHERE o.organization.id = :organizationId
              AND o.published = true
              AND o.suspended = false
              AND o.archivedAt IS NULL
            """)
    long countActiveByOrganizationId(@Param("organizationId") Long organizationId);

    @Query("""
            SELECT COUNT(o) FROM JobOffer o
            WHERE o.organization.id = :organizationId
              AND o.published = true
              AND o.suspended = false
              AND o.archivedAt IS NULL
              AND o.id <> :excludeId
            """)
    long countActiveByOrganizationIdExcluding(@Param("organizationId") Long organizationId,
                                              @Param("excludeId") Long excludeId);

    /** Quota Gratuit : offres publiées pour la première fois depuis {@code since} (début du mois). */
    @Query("""
            SELECT COUNT(o) FROM JobOffer o
            WHERE o.organization.id = :organizationId
              AND o.firstPublishedAt >= :since
            """)
    long countFirstPublishedSince(@Param("organizationId") Long organizationId,
                                  @Param("since") java.time.Instant since);

    /** Offres dont l'interrupteur « mis en avant » est activé (petit ensemble, lu à chaque recherche). */
    @Query("SELECT o.id FROM JobOffer o WHERE o.boosted = true AND o.published = true AND o.suspended = false")
    List<Long> findBoostedOpenIds();

    /** Compteur de vues : incrément atomique, sans relire l'entité. */
    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE JobOffer o SET o.viewCount = o.viewCount + 1 WHERE o.id = :id")
    int incrementViewCount(@Param("id") Long id);

    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE JobOffer o SET o.sponsoredImpressions = o.sponsoredImpressions + :n WHERE o.id = :id")
    int addSponsoredImpressions(@Param("id") Long id, @Param("n") long n);

    /** Liste d'administration : le recruteur et l'entreprise sont déjà chargés (D2). */
    @Query("""
            SELECT DISTINCT o FROM JobOffer o
            JOIN FETCH o.recruiter
            LEFT JOIN FETCH o.organization
            """)
    List<JobOffer> findAllWithRecruiter();

    /**
     * Liste d'administration bornée dans le temps : les heures sont calculées côté service sur des jours
     * locaux, la borne haute est exclusive. Sans borne, retourne toutes les offres.
     */
    @Query("""
            SELECT DISTINCT o FROM JobOffer o
            JOIN FETCH o.recruiter
            LEFT JOIN FETCH o.organization
            WHERE (:fromAt IS NULL OR o.createdAt >= :fromAt)
              AND (:toAt IS NULL OR o.createdAt < :toAt)
            """)
    List<JobOffer> findAdminRange(@Param("fromAt") java.time.Instant fromAt, @Param("toAt") java.time.Instant toAt);

    List<JobOffer> findTop10ByTitleContainingIgnoreCaseOrLocationContainingIgnoreCase(String title, String location);

    /**
     * Rattache les offres antérieures à la colonne organization_id à l'organisation active de leur auteur.
     * Idempotent (ne touche que les lignes NULL) et non destructif : les historiques sont conservés. Une
     * offre dont l'auteur a deux appartenances actives (donnée incohérente, R02) est laissée en attente
     * d'une décision d'administration plutôt que d'être attribuée au hasard.
     */
    @Modifying
    @Query(value = """
            UPDATE job_offers o
            JOIN memberships m ON m.user_id = o.recruiter_id AND m.active = 1
            SET o.organization_id = m.organization_id
            WHERE o.organization_id IS NULL
              AND (SELECT COUNT(*) FROM memberships m2
                   WHERE m2.user_id = o.recruiter_id AND m2.active = 1) = 1
            """, nativeQuery = true)
    int backfillMissingOrganization();

    @Query("SELECT COUNT(o) FROM JobOffer o WHERE o.organization IS NULL")
    long countWithoutOrganization();
}
