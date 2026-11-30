package ma.ensat.hirelink.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = {"hirelink.external-jobs.sync-enabled", "hirelink.external-jobs.wadifa.enabled"},
        havingValue = "true")
public class WadifaInfoSyncJob {

    private static final Logger log = LoggerFactory.getLogger(WadifaInfoSyncJob.class);
    private final ExternalJobSyncFacade sync;

    public WadifaInfoSyncJob(ExternalJobSyncFacade sync) {
        this.sync = sync;
    }

    @Scheduled(
            fixedDelayString = "${hirelink.external-jobs.sync-interval-ms:21600000}",
            initialDelayString = "${hirelink.external-jobs.sync-initial-delay-ms:60000}")
    public void sync() {
        try {
            ExternalJobImportService.SyncReport report = sync.syncOne(ExternalSourceCatalog.WADIFA_INFO);
            log.info("Wadifa Info : creees={}, maj={}, retires={}, rejetees={}, quarantaine={}",
                    report.created(), report.updated(), report.withdrawn(), report.rejected(), report.quarantined());
        } catch (RuntimeException e) {
            log.warn("Wadifa Info : synchronisation reportee - {}", e.getMessage());
        }
    }
}
