package ma.ensat.hirelink.service;

import ma.ensat.hirelink.config.PlanSettings;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Abonnement candidat — fonctionnalité phare : alerte instantanée quand une offre qui correspond au profil
 * est publiée. Réutilise le score de correspondance existant ({@link SkillMatchingService#evaluateIfAvailable}).
 * Notification dans l'application + e-mail (même canal que les e-mails de suivi : envoyé si SMTP configuré,
 * sinon journalisé). Seuil : {@link PlanSettings#CANDIDATE_OFFER_ALERT_MIN_SCORE}.
 */
@Service
public class CandidateOfferAlertService {

    private static final Logger log = LoggerFactory.getLogger(CandidateOfferAlertService.class);
    public static final String KIND = "JOB_ALERT";

    private final UserRepository users;
    private final SkillMatchingService matching;
    private final NotificationService notifications;
    private final ma.ensat.hirelink.repository.JobOfferRepository offers;

    public CandidateOfferAlertService(UserRepository users, SkillMatchingService matching,
                                      NotificationService notifications,
                                      ma.ensat.hirelink.repository.JobOfferRepository offers) {
        this.users = users;
        this.matching = matching;
        this.notifications = notifications;
        this.offers = offers;
    }

    /** Appelé après validation de la publication, dans sa propre transaction. */
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public int announceById(Long offerId) {
        return offers.findById(offerId).map(this::announce).orElse(0);
    }

    /** Retourne le nombre de candidats abonnés prévenus pour cette offre. */
    public int announce(JobOffer offer) {
        if (offer == null || !offer.isPublished() || offer.isSuspended()) return 0;
        int sent = 0;
        for (User candidate : users.findByRoleAndPlanTier(Role.CANDIDAT, PlanTier.PERFORMANCE)) {
            if (!candidate.isActive() || !PlanSettings.isActivePaidCandidate(candidate)) continue;
            Double score;
            try {
                SkillMatchingService.Compatibility compat = matching.evaluateIfAvailable(candidate, offer);
                score = compat == null ? null : compat.score();
            } catch (RuntimeException e) {
                continue;
            }
            if (!qualifies(score)) continue;
            int pct = (int) Math.round(score);
            String title = "Une offre correspond à votre profil";
            String body = "« " + offer.getTitle() + " » vient d'être publiée · correspondance " + pct + " %.";
            EmailTemplates.Email email = EmailTemplates.Email.of(
                    "Une offre correspond à votre profil",
                    "L'offre « " + offer.getTitle() + " » vient d'être publiée sur HireLink.",
                    "Correspondance estimée avec votre profil : " + pct + " %.",
                    "Connectez-vous à votre espace candidat pour la consulter et postuler.");
            notifications.pushAndMail("/app/candidate.html?scope=mine", candidate.getId(), title, body, KIND,
                    MailService.Kind.APPLICATION, title, email, null);
            sent++;
        }
        if (sent > 0) log.info("Alerte offre {} envoyée à {} candidat(s) abonné(s)", offer.getId(), sent);
        return sent;
    }

    static boolean qualifies(Double score) {
        return score != null && score >= PlanSettings.CANDIDATE_OFFER_ALERT_MIN_SCORE;
    }
}
