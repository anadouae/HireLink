package ma.ensat.hirelink.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Libère les créneaux retenus avant paiement au-delà des 10 minutes de la page de paiement. */
@Service
public class PrepSlotHoldJob {

    private static final Logger log = LoggerFactory.getLogger(PrepSlotHoldJob.class);

    private final PrepService prep;

    public PrepSlotHoldJob(PrepService prep) {
        this.prep = prep;
    }

    @Scheduled(fixedDelayString = "${hirelink.prep.hold-poll-ms:60000}",
            initialDelayString = "${hirelink.prep.hold-initial-delay-ms:30000}")
    public void releaseExpiredHolds() {
        try {
            int holds = prep.releaseExpiredHolds();
            if (holds > 0) {
                log.info("{} créneau(x) retenu(s) avant paiement libéré(s) après expiration.", holds);
            }
        } catch (RuntimeException e) {
            log.warn("Libération des créneaux retenus interrompue : {}", e.toString());
        }
    }
}
