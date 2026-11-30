package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.ExternalJobOffer;
import ma.ensat.hirelink.repository.ExternalJobOfferRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Fraîcheur des offres importées, toutes sources confondues (Greenhouse, Lever, Ashby, Remote OK, Himalayas…).
 * Une offre n'est jamais supprimée : elle est masquée (available=false, quarantaine « EXPIRED ») si
 * - sa date limite ou d'expiration est dépassée ;
 * - sa source ne l'a plus confirmée depuis {@code max-unseen-days} jours (source coupée ou annonce retirée) ;
 * - sa publication date de plus de {@code url-quality.max-age-days} jours.
 * Si la source la confirme de nouveau plus tard, la synchronisation la rend visible automatiquement.
 */
@Component
@ConditionalOnProperty(name = "hirelink.external-jobs.freshness.enabled", havingValue = "true", matchIfMissing = true)
public class ExternalOfferFreshnessJob {

    private static final Logger log = LoggerFactory.getLogger(ExternalOfferFreshnessJob.class);
    private static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");

    private final ExternalJobOfferRepository offers;
    private final CatalogListingIndexer indexer;
    private final TransactionTemplate tx;
    private final int maxUnseenDays;
    private final int maxAgeDays;

    public ExternalOfferFreshnessJob(ExternalJobOfferRepository offers,
                                     CatalogListingIndexer indexer,
                                     PlatformTransactionManager txManager,
                                     @Value("${hirelink.external-jobs.freshness.max-unseen-days:14}") int maxUnseenDays,
                                     @Value("${hirelink.external-jobs.url-quality.max-age-days:180}") int maxAgeDays) {
        this.offers = offers;
        this.indexer = indexer;
        this.tx = new TransactionTemplate(txManager);
        this.maxUnseenDays = Math.max(1, maxUnseenDays);
        this.maxAgeDays = Math.max(1, maxAgeDays);
    }

    @Scheduled(
            fixedDelayString = "${hirelink.external-jobs.freshness.interval-ms:21600000}",
            initialDelayString = "${hirelink.external-jobs.freshness.initial-delay-ms:150000}")
    public void tick() {
        try {
            Integer hidden = tx.execute(status -> sweep(Instant.now()));
            if (hidden != null && hidden > 0) log.info("Fraicheur des offres importees : {} offre(s) masquee(s)", hidden);
        } catch (RuntimeException e) {
            log.warn("Fraicheur des offres importees : controle reporte ({})", e.getMessage());
        }
    }

    /** Masque les offres périmées ; renvoie le nombre d'offres masquées. Visible pour les tests. */
    int sweep(Instant now) {
        LocalDate today = now.atZone(ZONE).toLocalDate();
        Instant unseenLimit = now.minus(Duration.ofDays(maxUnseenDays));
        Instant ageLimit = now.minus(Duration.ofDays(maxAgeDays));
        int hidden = 0;
        for (ExternalJobOffer row : offers.findByAvailableTrueOrderByPublishedAtDesc()) {
            if (row.isQuarantined() || row.isHiddenByAdmin()) continue;
            String reason = null;
            if (row.getApplicationDeadline() != null && row.getApplicationDeadline().isBefore(today)) {
                reason = "EXPIRED: date limite de candidature depassee";
            } else {
                Instant seen = row.getLastSeenAt() != null ? row.getLastSeenAt() : row.getLastSyncedAt();
                if (seen != null && seen.isBefore(unseenLimit)) {
                    reason = "EXPIRED: non reconfirmee par la source depuis " + maxUnseenDays + " jours";
                } else if (row.getPublishedAt() != null && row.getPublishedAt().isBefore(ageLimit)) {
                    reason = "EXPIRED: publication anterieure a " + maxAgeDays + " jours";
                }
            }
            if (reason == null) continue;
            row.setAvailable(false);
            row.setQuarantined(true);
            row.setQuarantineReason(reason);
            offers.save(row);
            indexer.syncExternal(row);
            hidden++;
        }
        return hidden;
    }
}
