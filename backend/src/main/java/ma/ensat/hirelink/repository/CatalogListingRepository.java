package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.CatalogListing;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CatalogListingRepository extends JpaRepository<CatalogListing, Long>, JpaSpecificationExecutor<CatalogListing> {
    Optional<CatalogListing> findByOriginAndRefId(String origin, Long refId);
    Optional<CatalogListing> findByDedupeKey(String dedupeKey);
    List<CatalogListing> findByIdIn(Collection<Long> ids);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from CatalogListing c")
    void deleteAllListings();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from CatalogListing c where c.origin = :origin")
    void deleteByOrigin(@Param("origin") String origin);

    /**
     * Predicats communs : q, geo, contrat, mode, source, origin, date, entreprise,
     * plus salaire min (plafond ou plancher de l'offre), experience exacte, secteur LIKE.
     * Valeur « NON-PRECISE » (contrat, mode, experience, secteur) : offres sans cette information.
     */
    @Query(value = """
            SELECT COUNT(*) FROM catalog_listings c
            WHERE (:q IS NULL OR LOWER(c.search_blob) LIKE CONCAT('%', LOWER(:q), '%'))
              AND (:country IS NULL OR c.country_code = :country)
              AND (:city IS NULL OR c.city_fold = :city OR LOWER(c.city) = LOWER(:city))
              AND (:contract IS NULL OR (:contract = 'NON-PRECISE' AND IFNULL(c.contract_label, '') = '') OR c.contract_label = :contract)
              AND (:workMode IS NULL OR (:workMode = 'NON-PRECISE' AND IFNULL(c.work_mode, '') = '') OR c.work_mode = :workMode)
              AND (:source IS NULL OR c.source_code = :source)
              AND (:opportunityType IS NULL OR c.opportunity_type = :opportunityType)
              AND (:origin IS NULL OR c.origin = :origin)
              AND (:since IS NULL OR (c.published_trusted = 1 AND c.published_at IS NOT NULL AND c.published_at >= :since))
              AND (:minSalary IS NULL OR IFNULL(c.salary_max, c.salary_min) >= :minSalary)
              AND (:experience IS NULL OR (:experience = 'NON-PRECISE' AND IFNULL(c.experience_level, '') = '') OR UPPER(c.experience_level) = UPPER(:experience))
              AND (:sector IS NULL OR (:sector = 'NON-PRECISE' AND IFNULL(c.sector, '') = '')
                   OR (:sector <> 'NON-PRECISE' AND LOWER(IFNULL(c.sector, '')) LIKE CONCAT('%', LOWER(:sector), '%')))
              AND (:company IS NULL OR LOWER(c.company_name) LIKE CONCAT('%', LOWER(:company), '%'))
            """, nativeQuery = true)
    long countFiltered(
            @Param("q") String q,
            @Param("country") String country,
            @Param("city") String city,
            @Param("contract") String contract,
            @Param("workMode") String workMode,
            @Param("source") String source,
            @Param("opportunityType") String opportunityType,
            @Param("origin") String origin,
            @Param("since") java.time.Instant since,
            @Param("minSalary") Integer minSalary,
            @Param("experience") String experience,
            @Param("sector") String sector,
            @Param("company") String company);

    @Query(value = """
            SELECT c.* FROM catalog_listings c
            WHERE (:q IS NULL OR LOWER(c.search_blob) LIKE CONCAT('%', LOWER(:q), '%'))
              AND (:country IS NULL OR c.country_code = :country)
              AND (:city IS NULL OR c.city_fold = :city OR LOWER(c.city) = LOWER(:city))
              AND (:contract IS NULL OR (:contract = 'NON-PRECISE' AND IFNULL(c.contract_label, '') = '') OR c.contract_label = :contract)
              AND (:workMode IS NULL OR (:workMode = 'NON-PRECISE' AND IFNULL(c.work_mode, '') = '') OR c.work_mode = :workMode)
              AND (:source IS NULL OR c.source_code = :source)
              AND (:opportunityType IS NULL OR c.opportunity_type = :opportunityType)
              AND (:origin IS NULL OR c.origin = :origin)
              AND (:since IS NULL OR (c.published_trusted = 1 AND c.published_at IS NOT NULL AND c.published_at >= :since))
              AND (:minSalary IS NULL OR IFNULL(c.salary_max, c.salary_min) >= :minSalary)
              AND (:experience IS NULL OR (:experience = 'NON-PRECISE' AND IFNULL(c.experience_level, '') = '') OR UPPER(c.experience_level) = UPPER(:experience))
              AND (:sector IS NULL OR (:sector = 'NON-PRECISE' AND IFNULL(c.sector, '') = '')
                   OR (:sector <> 'NON-PRECISE' AND LOWER(IFNULL(c.sector, '')) LIKE CONCAT('%', LOWER(:sector), '%')))
              AND (:company IS NULL OR LOWER(c.company_name) LIKE CONCAT('%', LOWER(:company), '%'))
            ORDER BY c.sort_at DESC, c.id DESC
            LIMIT :limit OFFSET :offset
            """, nativeQuery = true)
    List<CatalogListing> findFilteredPage(
            @Param("q") String q,
            @Param("country") String country,
            @Param("city") String city,
            @Param("contract") String contract,
            @Param("workMode") String workMode,
            @Param("source") String source,
            @Param("opportunityType") String opportunityType,
            @Param("origin") String origin,
            @Param("since") java.time.Instant since,
            @Param("minSalary") Integer minSalary,
            @Param("experience") String experience,
            @Param("sector") String sector,
            @Param("company") String company,
            @Param("limit") int limit,
            @Param("offset") int offset);

    /** L'index plein texte vient de la migration V041 ; sur un schéma reconstruit sans elle, la recherche s'en passe. */
    @Query(value = "SELECT COUNT(*) FROM information_schema.statistics "
            + "WHERE table_schema = DATABASE() AND table_name = 'catalog_listings' AND index_type = 'FULLTEXT'",
            nativeQuery = true)
    long countFullTextIndexes();

    /**
     * Préfiltre plein texte (index {@code ft_catalog_search}, V041) : identifiants des offres dont search_blob
     * contient au moins un des termes (mode booléen, préfixes « terme* »), avec les mêmes filtres que
     * {@link #findForYouCandidates}. Le classement fin (fautes, synonymes, pondération) reste fait en mémoire.
     */
    @Query(value = """
            SELECT c.id FROM catalog_listings c
            WHERE MATCH(c.search_blob) AGAINST (:ft IN BOOLEAN MODE)
              AND (:country IS NULL OR c.country_code = :country)
              AND (:city IS NULL OR c.city_fold = :city OR LOWER(c.city) = LOWER(:city))
              AND (:contract IS NULL OR (:contract = 'NON-PRECISE' AND IFNULL(c.contract_label, '') = '') OR c.contract_label = :contract)
              AND (:workMode IS NULL OR (:workMode = 'NON-PRECISE' AND IFNULL(c.work_mode, '') = '') OR c.work_mode = :workMode)
              AND (:source IS NULL OR c.source_code = :source)
              AND (:opportunityType IS NULL OR c.opportunity_type = :opportunityType)
              AND (:origin IS NULL OR c.origin = :origin)
              AND (:since IS NULL OR (c.published_trusted = 1 AND c.published_at IS NOT NULL AND c.published_at >= :since))
              AND (:minSalary IS NULL OR IFNULL(c.salary_max, c.salary_min) >= :minSalary)
              AND (:experience IS NULL OR (:experience = 'NON-PRECISE' AND IFNULL(c.experience_level, '') = '') OR UPPER(c.experience_level) = UPPER(:experience))
              AND (:sector IS NULL OR (:sector = 'NON-PRECISE' AND IFNULL(c.sector, '') = '')
                   OR (:sector <> 'NON-PRECISE' AND LOWER(IFNULL(c.sector, '')) LIKE CONCAT('%', LOWER(:sector), '%')))
              AND (:company IS NULL OR LOWER(c.company_name) LIKE CONCAT('%', LOWER(:company), '%'))
            ORDER BY c.sort_at DESC, c.id DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<Number> findIdsByFullText(
            @Param("ft") String ft,
            @Param("country") String country,
            @Param("city") String city,
            @Param("contract") String contract,
            @Param("workMode") String workMode,
            @Param("source") String source,
            @Param("opportunityType") String opportunityType,
            @Param("origin") String origin,
            @Param("since") java.time.Instant since,
            @Param("minSalary") Integer minSalary,
            @Param("experience") String experience,
            @Param("sector") String sector,
            @Param("company") String company,
            @Param("limit") int limit);

    @Query(value = """
            SELECT c.id, c.origin, c.ref_id, c.skills_text FROM catalog_listings c
            WHERE (:q IS NULL OR LOWER(c.search_blob) LIKE CONCAT('%', LOWER(:q), '%'))
              AND (:country IS NULL OR c.country_code = :country)
              AND (:city IS NULL OR c.city_fold = :city OR LOWER(c.city) = LOWER(:city))
              AND (:contract IS NULL OR (:contract = 'NON-PRECISE' AND IFNULL(c.contract_label, '') = '') OR c.contract_label = :contract)
              AND (:workMode IS NULL OR (:workMode = 'NON-PRECISE' AND IFNULL(c.work_mode, '') = '') OR c.work_mode = :workMode)
              AND (:source IS NULL OR c.source_code = :source)
              AND (:opportunityType IS NULL OR c.opportunity_type = :opportunityType)
              AND (:origin IS NULL OR c.origin = :origin)
              AND (:since IS NULL OR (c.published_trusted = 1 AND c.published_at IS NOT NULL AND c.published_at >= :since))
              AND (:minSalary IS NULL OR IFNULL(c.salary_max, c.salary_min) >= :minSalary)
              AND (:experience IS NULL OR (:experience = 'NON-PRECISE' AND IFNULL(c.experience_level, '') = '') OR UPPER(c.experience_level) = UPPER(:experience))
              AND (:sector IS NULL OR (:sector = 'NON-PRECISE' AND IFNULL(c.sector, '') = '')
                   OR (:sector <> 'NON-PRECISE' AND LOWER(IFNULL(c.sector, '')) LIKE CONCAT('%', LOWER(:sector), '%')))
              AND (:company IS NULL OR LOWER(c.company_name) LIKE CONCAT('%', LOWER(:company), '%'))
            ORDER BY c.sort_at DESC, c.id DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<Object[]> findForYouCandidates(
            @Param("q") String q,
            @Param("country") String country,
            @Param("city") String city,
            @Param("contract") String contract,
            @Param("workMode") String workMode,
            @Param("source") String source,
            @Param("opportunityType") String opportunityType,
            @Param("origin") String origin,
            @Param("since") java.time.Instant since,
            @Param("minSalary") Integer minSalary,
            @Param("experience") String experience,
            @Param("sector") String sector,
            @Param("company") String company,
            @Param("limit") int limit);
}
