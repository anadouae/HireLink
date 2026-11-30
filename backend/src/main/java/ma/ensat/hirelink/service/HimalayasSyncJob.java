package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.ExternalSyncRun;
import ma.ensat.hirelink.repository.ExternalSyncRunRepository;
import ma.ensat.hirelink.service.external.HimalayasJobConnector;
import org.springframework.beans.factory.ObjectProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Synchronisation quotidienne Himalayas, avec rattrapage après redémarrage :
 * le contrôle tourne toutes les heures (et peu après le démarrage) mais n'interroge Himalayas que si
 * la dernière synchronisation réussie date de plus de {@code min-hours-between-syncs} heures.
 * Les réponses Himalayas sont en cache côté source (1 à 2 h) : interroger plus souvent ne sert à rien.
 * Exception : si la lecture précédente a été interrompue par la limite de requêtes (429), le contrôle
 * horaire suivant reprend à la page où elle s'était arrêtée, jusqu'à avoir parcouru toutes les pages.
 */
@Component
@ConditionalOnProperty(
        name = {"hirelink.external-jobs.sync-enabled", "hirelink.external-jobs.himalayas.enabled"},
        havingValue = "true")
public class HimalayasSyncJob {

    private static final Logger log = LoggerFactory.getLogger(HimalayasSyncJob.class);

    private final ExternalJobSyncFacade sync;
    private final ExternalSyncRunRepository runs;
    private final long minHoursBetweenSyncs;
    private final ObjectProvider<HimalayasJobConnector> connector;

    public HimalayasSyncJob(ExternalJobSyncFacade sync,
                            ExternalSyncRunRepository runs,
                            ObjectProvider<HimalayasJobConnector> connector,
                            @Value("${hirelink.external-jobs.himalayas.min-hours-between-syncs:6}") long minHoursBetweenSyncs) {
        this.sync = sync;
        this.runs = runs;
        this.connector = connector;
        this.minHoursBetweenSyncs = Math.max(1, minHoursBetweenSyncs);
    }

    @Scheduled(
            fixedDelayString = "${hirelink.external-jobs.himalayas.check-interval-ms:3600000}",
            initialDelayString = "${hirelink.external-jobs.himalayas.initial-delay-ms:90000}")
    public void tick() {
        if (!due()) return;
        try {
            ExternalJobImportService.SyncReport report = sync.syncOne(ExternalSourceCatalog.HIMALAYAS);
            log.info("Himalayas : creees={}, maj={}, retirees={}, rejetees={}, doublons={}, quarantaine={}",
                    report.created(), report.updated(), report.withdrawn(), report.rejected(),
                    report.duplicates(), report.quarantined());
        } catch (RuntimeException e) {
            log.warn("Himalayas : synchronisation reportee ({})", e.getMessage());
        }
    }

    /** Vrai si aucune synchronisation réussie (au moins une offre lue) n'a eu lieu récemment. */
    boolean due() {
        ExternalSyncRun last = runs.findFirstBySourceOrderByFinishedAtDesc(ExternalSourceCatalog.HIMALAYAS).orElse(null);
        if (last == null || last.getFinishedAt() == null) return true;
        boolean succeeded = last.getCreatedCount() + last.getUpdatedCount() > 0;
        if (!succeeded) return true;
        HimalayasJobConnector c = connector.getIfAvailable();
        if (c != null && c.resumePending()) return true;
        return Duration.between(last.getFinishedAt(), Instant.now()).toHours() >= minHoursBetweenSyncs;
    }
}
