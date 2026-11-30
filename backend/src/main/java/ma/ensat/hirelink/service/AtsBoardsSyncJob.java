package ma.ensat.hirelink.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Actualisation planifiee des boards ATS allowlistes (Greenhouse / Lever / Ashby), intervalle commun 6 h.
 * T09 : les trois providers tournent en parallele ; chaque import garde son verrou source.
 */
@Component
@ConditionalOnProperty(
        name = {"hirelink.external-jobs.sync-enabled", "hirelink.external-jobs.ats.scheduled-sync"},
        havingValue = "true")
public class AtsBoardsSyncJob {

    private static final Logger log = LoggerFactory.getLogger(AtsBoardsSyncJob.class);

    private final ExternalSourceCatalog catalog;
    private final ExternalJobSyncFacade sync;

    public AtsBoardsSyncJob(ExternalSourceCatalog catalog, ExternalJobSyncFacade sync) {
        this.catalog = catalog;
        this.sync = sync;
    }

    @Scheduled(
            fixedDelayString = "${hirelink.external-jobs.sync-interval-ms:21600000}",
            initialDelayString = "${hirelink.external-jobs.sync-initial-delay-ms:60000}")
    public void sync() {
        List<String> codes = new ArrayList<>();
        for (ExternalSourceCatalog.SourceInfo source : catalog.enabled()) {
            String code = source.code();
            if (ExternalSourceCatalog.GREENHOUSE.equals(code)
                    || ExternalSourceCatalog.LEVER.equals(code)
                    || ExternalSourceCatalog.ASHBY.equals(code)) {
                codes.add(code);
            }
        }
        if (codes.isEmpty()) return;
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(3, codes.size()));
        try {
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (String code : codes) {
                futures.add(CompletableFuture.runAsync(() -> {
                    try {
                        ExternalJobImportService.SyncReport report = sync.syncOne(code);
                        log.info("Synchronisation ATS {} : {}", code, report.message());
                    } catch (RuntimeException e) {
                        log.warn("Synchronisation ATS {} non effectuee ({})", code, e.getMessage());
                    }
                }, pool));
            }
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
                    .orTimeout(25, TimeUnit.MINUTES)
                    .join();
        } catch (RuntimeException e) {
            log.warn("Cycle ATS parallele interrompu ({})", e.getMessage());
        } finally {
            pool.shutdownNow();
        }
    }
}
