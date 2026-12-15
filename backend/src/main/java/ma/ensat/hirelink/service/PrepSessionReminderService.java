package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.PrepReservation;
import ma.ensat.hirelink.model.PrepSession;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.PrepSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * Rappels et avertissements par séance : rappel J-1 (candidat + expert), puis alerte à moins de 48 h
 * indiquant que le report n'est plus possible.
 */
@Service
public class PrepSessionReminderService {

    private static final Logger log = LoggerFactory.getLogger(PrepSessionReminderService.class);
    private static final Duration WINDOW = Duration.ofHours(24);

    private final PrepReservationRepository reservations;
    private final PrepSessionRepository sessions;
    private final NotificationService notifications;

    @Value("${hirelink.prep.reminder-claim-timeout-minutes:10}")
    private long claimTimeoutMinutes = 10;

    public PrepSessionReminderService(PrepReservationRepository reservations, PrepSessionRepository sessions,
                                      NotificationService notifications) {
        this.reservations = reservations;
        this.sessions = sessions;
        this.notifications = notifications;
    }

    @Scheduled(fixedDelayString = "${hirelink.prep.reminder-poll-ms:600000}",
            initialDelayString = "${hirelink.prep.reminder-initial-delay-ms:60000}")
    @Transactional
    public void remindUpcoming() {
        Instant now = Instant.now();
        for (PrepSession s : sessions.findToRemind(now, now.plus(WINDOW))) {
            if (sessions.markReminded(s.getId(), now) != 1) continue;
            PrepReservation r = reservations.findById(s.getReservationId()).orElse(null);
            if (r == null || !"PAID".equals(r.getPaymentStatus()) || r.getFinalizedAt() != null
                    || "CANCELLED".equals(r.getStatus())) continue;
            try {
                String when = PrepScheduleService.format(s.getStartsAt());
                String label = "Séance " + s.getSessionNo() + "/" + r.getPack().getSessionCount();
                if (r.getCandidate() != null && r.getCandidate().getId() != null) {
                    String title = "Séance « " + r.getPack().getLabel() + " » demain";
                    String line = label + " « " + s.getTitle() + " » est fixée au " + when
                            + ". Le lien de visioconférence s’affiche dans votre réservation 15 minutes avant.";
                    notifications.pushAndMail("prep", r.getCandidate().getId(), title, line, "PREP_REMINDER",
                            MailService.Kind.APPLICATION, title, EmailTemplates.Email.of(title, line), null);
                }
                if (r.getTrainer() != null && r.getTrainer().getUser() != null) {
                    notifications.push("prep", r.getTrainer().getUser().getId(),
                            "Séance demain avec " + r.getCandidate().getFullName(),
                            "« " + r.getPack().getLabel() + " » · " + label + " « " + s.getTitle() + " » le " + when
                                    + " (visioconférence).",
                            "INFO");
                }
            } catch (RuntimeException e) {
                sessions.releaseReminder(s.getId());
                log.warn("Rappel de séance J-1 échoué pour la séance {} (réservation {}) — réessai au cycle suivant : {}",
                        s.getId(), r.getId(), e.toString());
            }
        }
        long windowHours = PrepLifecycleService.RESCHEDULE_WINDOW.toHours();
        for (PrepSession s : sessions.findToWarnLimit(now, now.plus(PrepLifecycleService.RESCHEDULE_WINDOW))) {
            if (sessions.markLimitWarned(s.getId(), now) != 1) continue;
            PrepReservation r = reservations.findById(s.getReservationId()).orElse(null);
            if (r == null || !"PAID".equals(r.getPaymentStatus()) || r.getFinalizedAt() != null
                    || "CANCELLED".equals(r.getStatus())) continue;
            if (r.getCandidate() == null || r.getCandidate().getId() == null) continue;
            try {
                String when = PrepScheduleService.format(s.getStartsAt());
                notifications.push("prep", r.getCandidate().getId(), "Séance dans moins de " + windowHours + " heures",
                        "Votre séance " + s.getSessionNo() + "/" + r.getPack().getSessionCount() + " « " + s.getTitle()
                                + " » du " + when + " a lieu dans moins de " + windowHours
                                + " heures : le report n'est plus possible. Une absence compte comme séance perdue, sans remboursement.",
                        "PREP_ALERT");
            } catch (RuntimeException e) {
                log.warn("Avertissement des {} h échoué pour la séance {} (réservation {}) : {}",
                        windowHours, s.getId(), r.getId(), e.toString());
            }
        }
    }
}
