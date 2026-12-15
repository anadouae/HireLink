package ma.ensat.hirelink.config;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneRulesProvider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import ma.ensat.hirelink.service.BusinessTime;

/**
 * Vérifie au démarrage que la JVM connaît les règles actuelles du fuseau Africa/Casablanca.
 * Le Maroc est passé à UTC+0 permanent le 20/09/2026 (tzdata 2026c). Avec une tzdata plus ancienne,
 * la JVM compte encore +01:00 : une heure saisie 10:00 serait enregistrée 09:00 UTC et affichée 09:00.
 * On ne corrige pas par un décalage codé en dur : il faut une JVM à jour (voir scripts\LANCER-BACKEND.bat).
 */
@Component
public class TimeZoneDataCheck {

    private static final Logger log = LoggerFactory.getLogger(TimeZoneDataCheck.class);

    /** Première version tzdata qui contient le passage du Maroc à UTC+0 permanent. */
    static final String MIN_TZDATA = "2026c";

    @EventListener(ApplicationReadyEvent.class)
    public void check() {
        ZoneId zone = BusinessTime.ZONE;
        String version = ZoneRulesProvider.getVersions(zone.getId()).lastKey();
        ZoneOffset now = zone.getRules().getOffset(Instant.now());
        if (version.compareTo(MIN_TZDATA) < 0) {
            log.warn("Fuseau {} : tzdata {} trop ancienne (minimum {}), décalage actuel calculé {} — les heures saisies "
                    + "seront décalées. Lancez le backend avec une JVM à jour (java.home={}).",
                    zone, version, MIN_TZDATA, now.getId(), System.getProperty("java.home"));
        } else {
            log.info("Fuseau {} : tzdata {}, décalage actuel {} (java.home={}).",
                    zone, version, now.getId(), System.getProperty("java.home"));
        }
    }
}
