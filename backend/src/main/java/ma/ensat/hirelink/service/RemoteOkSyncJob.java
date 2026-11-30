package ma.ensat.hirelink.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Import Remote OK planifié (intervalle commun 6 h), seulement si l'import est explicitement activé.
 * Le verrou est par source dans {@link ExternalJobImportService} : ce job ne bloque pas les autres sources / ATS.
 */
@Component
@ConditionalOnProperty(
        name = {"hirelink.external-jobs.sync-enabled", "hirelink.external-jobs.remoteok.enabled"},
        havingValue = "true")
public class RemoteOkSyncJob {

    private static final Logger log = LoggerFactory.getLogger(RemoteOkSyncJob.class);
    private final RemoteOkClient client;
    private final RemoteOkParser parser = new RemoteOkParser();
    private final ExternalJobImportService imports;

    public RemoteOkSyncJob(RemoteOkClient client, ExternalJobImportService imports) {
        this.client = client;
        this.imports = imports;
    }

    @Scheduled(
            fixedDelayString = "${hirelink.external-jobs.sync-interval-ms:21600000}",
            initialDelayString = "${hirelink.external-jobs.sync-initial-delay-ms:60000}")
    public void sync() {
        try {
            ExternalJobImportService.SyncReport report = imports.importSnapshot(RemoteOkParser.SOURCE, parser.parse(client.fetch()));
            log.info("Synchronisation Remote OK : {}", report.message());
        } catch (RuntimeException e) {
            log.warn("Synchronisation Remote OK non effectuée ({})", e.getClass().getSimpleName());
        }
    }
}
