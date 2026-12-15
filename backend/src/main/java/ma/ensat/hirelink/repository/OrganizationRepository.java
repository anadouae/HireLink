package ma.ensat.hirelink.repository;

import ma.ensat.hirelink.model.Organization;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;

public interface OrganizationRepository extends JpaRepository<Organization, Long> {
    @Query("SELECT o FROM Organization o LEFT JOIN FETCH o.owner")
    java.util.List<Organization> findAllWithOwner();

    java.util.List<Organization> findTop10ByNameContainingIgnoreCaseOrIceContainingIgnoreCase(String name, String ice);

    /** Noms des entreprises actives (créateur actif ou non renseigné) : suggestions du filtre Entreprise. */
    @Query("SELECT o.name FROM Organization o LEFT JOIN o.owner u WHERE u IS NULL OR u.active = true")
    List<String> findActiveNames();

    /** Noms des entreprises désactivées (compte créateur suspendu) : jamais proposées en suggestion. */
    @Query("SELECT o.name FROM Organization o JOIN o.owner u WHERE u.active = false")
    List<String> findInactiveNames();

    /** Verrou de ligne : deux facturasions simultanées de la même entreprise ne reçoivent pas le même numéro. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Organization o WHERE o.id = :id")
    Optional<Organization> findByIdForUpdate(@Param("id") Long id);

    /**
     * Vues sponsorisées : débit atomique de {@code n} vues sur le mois {@code period}, borné par {@code max}.
     * Nouveau mois = compteur remis à zéro. Retourne 0 si le stock ne suffit pas (aucune écriture).
     */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE organizations
               SET sponsored_views_used = CASE WHEN sponsored_views_period = :period
                                               THEN sponsored_views_used + :n ELSE :n END,
                   sponsored_views_period = :period
             WHERE id = :id
               AND (CASE WHEN sponsored_views_period = :period THEN sponsored_views_used ELSE 0 END) + :n <= :max
            """, nativeQuery = true)
    int consumeSponsoredViews(@Param("id") Long id, @Param("period") String period,
                              @Param("n") int n, @Param("max") int max);
}
