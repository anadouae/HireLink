package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.ExternalSyncRun;
import ma.ensat.hirelink.repository.ExternalSyncRunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Synchronisation quotidienne des flux marocains en référencement minimal (Jawb.ma, Alwadifa Maroc,
 * Teletravail.ma). Ne fait rien tant que leur propriété {@code enabled} reste à false, c'est-à-dire
 * tant que l'éditeur n'a pas donné son accord écrit.
 */
@Component
@ConditionalOnProperty(name = "hirelink.external-jobs.sync-enabled", havingValue = "true")
public class ListingFeedsSyncJob {

    private static final Logger log = LoggerFactory.getLogger(ListingFeedsSyncJob.class);
    private static final List<String> CODES = List.of(
            ExternalSourceCatalog.JAWB, ExternalSourceCatalog.ALWADIFA, ExternalSourceCatalog.TELETRAVAIL_MA);

    private final ExternalSourceCatalog catalog;
    private final ExternalJobSyncFacade sync;
    private final ExternalSyncRunRepository runs;

    public ListingFeedsSyncJob(ExternalSourceCatalog catalog, ExternalJobSyncFacade sync, ExternalSyncRunRepository runs) {
        this.catalog = catalog;
        this.sync = sync;
        this.runs = runs;
    }

    @Scheduled(fixedDelay = 3_600_000L, initialDelay = 120_000L)
    public void tick() {
        for (String code : CODES) {
            ExternalSourceCatalog.SourceInfo info = catalog.find(code);
            if (info == null || !info.enabled() || !due(code)) continue;
            try {
                ExternalJobImportService.SyncReport r = sync.syncOne(code);
                log.info("{} : creees={}, maj={}, retirees={}", info.label(), r.created(), r.updated(), r.withdrawn());
            } catch (RuntimeException e) {
                log.warn("{} : synchronisation reportee ({})", info.label(), e.getMessage());
            }
        }
    }

    private boolean due(String code) {
        ExternalSyncRun last = runs.findFirstBySourceOrderByFinishedAtDesc(code).orElse(null);
        if (last == null || last.getFinishedAt() == null) return true;
        if (last.getCreatedCount() + last.getUpdatedCount() == 0) return true;
        return Duration.between(last.getFinishedAt(), Instant.now()).toHours() >= 23;
    }
}
