package ma.ensat.hirelink.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Convertit au démarrage les demandes payées sous l'ancien flux (montant autorisé en attente
 * d'acceptation) : elles sont débitées et confirmées comme un paiement actuel. Idempotent.
 */
@Component
@Order(Integer.MAX_VALUE)
public class PrepLegacyConfirmationRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PrepLegacyConfirmationRunner.class);

    private final PrepService prep;

    public PrepLegacyConfirmationRunner(PrepService prep) {
        this.prep = prep;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int confirmed = prep.confirmLegacyAuthorizations();
            if (confirmed > 0) {
                log.info("{} demande(s) à l'ancien flux confirmée(s) au démarrage.", confirmed);
            }
        } catch (RuntimeException e) {
            log.warn("Confirmation des demandes à l'ancien flux interrompue : {}", e.toString());
        }
    }
}
