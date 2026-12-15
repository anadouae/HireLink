package ma.ensat.hirelink.config;

import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;

import java.time.Instant;

/**
 * SOURCE UNIQUE des formules HireLink validées par EL le 30/11/2026 (recruteur Gratuit / Pro,
 * candidat Gratuit / Pro). Noms, prix et quotas : les modifier ICI uniquement.
 * <p>Codes techniques conservés en base : ESSENTIEL = Gratuit recruteur, PROFESSIONNEL = Pro recruteur
 * (l'ancien ENTREPRISE est lu comme PROFESSIONNEL), GRATUIT = Gratuit candidat, PERFORMANCE = Pro candidat.</p>
 */
public final class PlanSettings {
    private PlanSettings() {}

    // ------------------------------------------------------------------ libellés et prix (provisoires)
    public static final String RECRUITER_FREE_LABEL = "Gratuit";
    public static final String RECRUITER_PRO_LABEL = "HireLink Pro";
    /** Prix provisoire « à définir » (MAD TTC / mois et / an). */
    public static final int RECRUITER_PRO_MONTHLY_MAD = 299;
    public static final int RECRUITER_PRO_YEARLY_MAD = 2990;

    public static final String CANDIDATE_FREE_LABEL = "Gratuit";
    public static final String CANDIDATE_PAID_LABEL = "Pro";
    /** Prix provisoire « à définir », à calibrer par EL. */
    public static final int CANDIDATE_PAID_MONTHLY_MAD = 49;
    public static final int CANDIDATE_PAID_YEARLY_MAD = 490;

    // ------------------------------------------------------------------ recruteur
    /** Gratuit : offres publiées par mois civil (une offre republiée ne compte qu'une fois). */
    public static final int RECRUITER_FREE_OFFERS_PER_MONTH = 20;
    /** Garde-fou technique anti-abus (offres actives simultanées), toutes formules. */
    public static final int ACTIVE_OFFERS_SAFETY_CAP = 500;
    public static final int RECRUITER_FREE_SEATS = 1;
    public static final int RECRUITER_PRO_SEATS = 5;
    /** Gratuit : crédits IA par mois civil. */
    public static final int RECRUITER_FREE_MONTHLY_AI_CREDITS = 5;
    /** Pro : crédits IA renouvelés chaque semaine (lundi 00:00 UTC). */
    public static final int RECRUITER_PRO_WEEKLY_AI_CREDITS = 5;
    /** Pro : crédits IA bonus par mois civil, utilisés une fois les crédits de la semaine consommés. */
    public static final int RECRUITER_PRO_MONTHLY_BONUS_AI_CREDITS = 400;

    /** Score de compatibilité réservé au Pro recruteur (false = visible par tous les recruteurs). */
    public static final boolean RECRUITER_MATCH_SCORE_PAID_ONLY = true;
    /** Filtre par défaut du Pro : dossiers dont la compatibilité est ≥ ce pourcentage. */
    public static final int RECRUITER_PRO_MATCH_FILTER_DEFAULT = 80;

    /** Pro : vues sponsorisées (impressions « mis en avant ») par mois civil et par entreprise. */
    public static final int SPONSORED_VIEWS_PER_MONTH = 2000;
    /**
     * Aucun plafond par page : toutes les offres mises en avant (et déjà pertinentes) passent en tête,
     * tant que leur entreprise a du stock de vues. Valeur technique « illimitée ».
     */
    public static final int SPONSORED_MAX_PER_PAGE = Integer.MAX_VALUE;

    // ------------------------------------------------------------------ candidat
    public static final int CANDIDATE_FREE_AI_CREDITS = 5;
    public static final int CANDIDATE_PAID_MONTHLY_AI_CREDITS = 500;
    /** Score de compatibilité (et son explication) réservé au Pro candidat. Un seul interrupteur. */
    public static final boolean CANDIDATE_MATCH_SCORE_PAID_ONLY = true;
    /** Score minimal (0-100) pour l'alerte instantanée « une offre vous correspond ». */
    public static final double CANDIDATE_OFFER_ALERT_MIN_SCORE = 60.0;
    public static final int APPLICATION_VIEW_DEDUPE_MINUTES = 30;

    public static final String CANDIDATE_MATCH_LOCKED_MESSAGE =
            "Le score de compatibilité et les offres qui vous correspondent sont inclus dans l'abonnement "
                    + CANDIDATE_PAID_LABEL + ".";
    public static final String RECRUITER_MATCH_LOCKED_MESSAGE =
            "Le score de compatibilité et le filtre par pourcentage sont inclus dans " + RECRUITER_PRO_LABEL + ".";

    // ------------------------------------------------------------------ règles
    private static boolean notExpired(Instant end) {
        return end == null || end.isAfter(Instant.now());
    }

    /** Candidat avec l'abonnement Pro en cours (badge « Pro », alertes, « qui a vu mes candidatures », score). */
    public static boolean isActivePaidCandidate(User u) {
        if (u == null || u.getRole() != Role.CANDIDAT) return false;
        if (PlanTier.normalize(u.getPlanTier(), Role.CANDIDAT) != PlanTier.PERFORMANCE) return false;
        return notExpired(u.getSubscriptionEndsAt());
    }

    /** Entreprise sur HireLink Pro (l'ancien code ENTREPRISE compte comme Pro). */
    public static boolean isProOrg(Organization org) {
        if (org == null) return false;
        if (PlanTier.normalize(org.getPlanTier(), Role.RECRUTEUR) != PlanTier.PROFESSIONNEL) return false;
        return notExpired(org.getSubscriptionEndsAt());
    }

    public static boolean candidateSeesMatch(User candidate) {
        return !CANDIDATE_MATCH_SCORE_PAID_ONLY || isActivePaidCandidate(candidate);
    }

    public static boolean orgSeesMatch(Organization org) {
        return !RECRUITER_MATCH_SCORE_PAID_ONLY || isProOrg(org);
    }
}
