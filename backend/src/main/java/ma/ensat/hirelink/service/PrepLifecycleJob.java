package ma.ensat.hirelink.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Job automatique du cycle de vie des packs : validation des séances 24 h après sans signalement,
 * expiration ferme à la fin de la durée du pack, clôture et libération du séquestre.
 */
@Service
public class PrepLifecycleJob {

    private static final Logger log = LoggerFactory.getLogger(PrepLifecycleJob.class);

    private final PrepLifecycleService lifecycle;

    public PrepLifecycleJob(PrepLifecycleService lifecycle) {
        this.lifecycle = lifecycle;
    }

    @Scheduled(fixedDelayString = "${hirelink.prep.lifecycle-poll-ms:60000}",
            initialDelayString = "${hirelink.prep.lifecycle-initial-delay-ms:30000}")
    public void run() {
        try {
            Map<String, Object> out = lifecycle.processAutomatic();
            int changed = out.entrySet().stream()
                    .filter(e -> e.getValue() instanceof Number n && n.intValue() > 0)
                    .mapToInt(e -> ((Number) e.getValue()).intValue()).sum();
            if (changed > 0) {
                log.info("Cycle de vie des packs : {} séance(s) validée(s) automatiquement, {} pack(s) expiré(s), "
                                + "{} pack(s) clôturé(s), {} séance(s) remboursée(s).",
                        out.get("autoValidated"), out.get("expiredPacks"), out.get("finalizedPacks"),
                        out.get("refundedSessions"));
            }
        } catch (RuntimeException e) {
            log.warn("Cycle de vie des packs interrompu : {}", e.toString());
        }
    }
}
