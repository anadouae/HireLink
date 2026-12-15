package ma.ensat.hirelink.model;

/**
 * Catalogue 30/11/2026 (voir config.PlanSettings).
 * Entreprises : ESSENTIEL (Gratuit) / PROFESSIONNEL (HireLink Pro) ; ENTREPRISE = ancien code lu comme Pro
 * Candidats : GRATUIT / PERFORMANCE
 * Alias legacy conservés pour lecture DB : ACCES → ESSENTIEL, PREMIUM → PROFESSIONNEL.
 * L’ancien ESSENTIEL candidat est migré vers GRATUIT (voir PlanCatalogMigrationService).
 */
public enum PlanTier {
    ESSENTIEL,
    PROFESSIONNEL,
    ENTREPRISE,
    GRATUIT,
    PERFORMANCE,
    /** @deprecated alias → ESSENTIEL (recruteur) */
    ACCES,
    /** @deprecated alias → PROFESSIONNEL */
    PREMIUM;

    /** Normalise les alias et l’ancien ESSENTIEL candidat. */
    public static PlanTier normalize(PlanTier tier, Role role) {
        if (tier == null) {
            return role == Role.CANDIDAT ? GRATUIT : ESSENTIEL;
        }
        if (tier == ACCES) return ESSENTIEL;
        if (tier == PREMIUM) return PROFESSIONNEL;
        // 30/11/2026 : deux formules entreprise (Gratuit, Pro). L'ancien ENTREPRISE est lu comme Pro.
        if (tier == ENTREPRISE) return PROFESSIONNEL;
        // Avant migration : ESSENTIEL était le gratuit candidat.
        if (tier == ESSENTIEL && role == Role.CANDIDAT) return GRATUIT;
        return tier;
    }

    public PlanTier canonicalFor(Role role) {
        return normalize(this, role);
    }

    public boolean isRecruiterPlan() {
        PlanTier t = this == ACCES ? ESSENTIEL : (this == PREMIUM ? PROFESSIONNEL : this);
        return t == ESSENTIEL || t == PROFESSIONNEL || t == ENTREPRISE;
    }

    public boolean isCandidatePlan() {
        PlanTier t = this == ESSENTIEL ? GRATUIT : this; // legacy ambiguous
        return t == GRATUIT || t == PERFORMANCE;
    }

    public boolean isPaid() {
        PlanTier t = this == PREMIUM ? PROFESSIONNEL : this;
        return t == PROFESSIONNEL || t == ENTREPRISE || t == PERFORMANCE;
    }

    /**
     * Sièges d'équipe inclus. Source unique invitation / capacité.
     * Une org déjà au-dessus du plafond conserve ses membres (grandfather) :
     * seules les nouvelles invitations sont refusées.
     */
    public int seatLimit() {
        return switch (this == ACCES ? ESSENTIEL : (this == PREMIUM ? PROFESSIONNEL : this)) {
            case ESSENTIEL -> ma.ensat.hirelink.config.PlanSettings.RECRUITER_FREE_SEATS;
            case PROFESSIONNEL, ENTREPRISE -> ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_SEATS;
            default -> 1;
        };
    }

    /**
     * Offres actives (publiées, non suspendues) autorisées.
     * ENTREPRISE = illimité sous garde-fou technique.
     */
    public int activeOfferLimit() {
        return switch (this == ACCES ? ESSENTIEL : (this == PREMIUM ? PROFESSIONNEL : this)) {
            // Plus de plafond d'offres actives par formule : le Gratuit est limité par mois (voir
            // monthlyPublishLimit), le Pro est illimité. Seul reste le garde-fou technique anti-abus.
            case ESSENTIEL, PROFESSIONNEL, ENTREPRISE -> ma.ensat.hirelink.config.PlanSettings.ACTIVE_OFFERS_SAFETY_CAP;
            default -> 0;
        };
    }

    public boolean unlimitedOffers() {
        PlanTier t = this == PREMIUM ? PROFESSIONNEL : (this == ACCES ? ESSENTIEL : this);
        return t == PROFESSIONNEL || t == ENTREPRISE;
    }

    /** Offres publiées par mois civil : Gratuit = 20 ; Pro = illimité ({@code -1}). */
    public int monthlyPublishLimit() {
        PlanTier t = this == ACCES ? ESSENTIEL : this;
        return t == ESSENTIEL ? ma.ensat.hirelink.config.PlanSettings.RECRUITER_FREE_OFFERS_PER_MONTH : -1;
    }

    /** Crédits IA par cycle (catalogue peut surcharger via commercial_plans). */
    public int defaultAiCredits() {
        return switch (this == ACCES ? ESSENTIEL : (this == PREMIUM ? PROFESSIONNEL : this)) {
            case ESSENTIEL -> ma.ensat.hirelink.config.PlanSettings.RECRUITER_FREE_MONTHLY_AI_CREDITS;
            // Pro : crédits bonus du mois ; les 5 crédits hebdomadaires s'ajoutent (AiCreditService).
            case PROFESSIONNEL, ENTREPRISE -> ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_MONTHLY_BONUS_AI_CREDITS;
            case GRATUIT -> ma.ensat.hirelink.config.PlanSettings.CANDIDATE_FREE_AI_CREDITS;
            case PERFORMANCE -> ma.ensat.hirelink.config.PlanSettings.CANDIDATE_PAID_MONTHLY_AI_CREDITS;
            default -> 0;
        };
    }

    /** Prix mensuel TTC catalogue (MAD). */
    public int defaultMonthlyMadTtc() {
        return switch (this == ACCES ? ESSENTIEL : (this == PREMIUM ? PROFESSIONNEL : this)) {
            case ESSENTIEL, GRATUIT -> 0;
            case PROFESSIONNEL, ENTREPRISE -> ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_MONTHLY_MAD;
            case PERFORMANCE -> ma.ensat.hirelink.config.PlanSettings.CANDIDATE_PAID_MONTHLY_MAD;
            default -> 0;
        };
    }

    public String displayLabel() {
        return switch (this == ACCES ? ESSENTIEL : (this == PREMIUM ? PROFESSIONNEL : this)) {
            case ESSENTIEL -> ma.ensat.hirelink.config.PlanSettings.RECRUITER_FREE_LABEL;
            case PROFESSIONNEL, ENTREPRISE -> ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_LABEL;
            case GRATUIT -> ma.ensat.hirelink.config.PlanSettings.CANDIDATE_FREE_LABEL;
            case PERFORMANCE -> ma.ensat.hirelink.config.PlanSettings.CANDIDATE_PAID_LABEL;
            default -> name();
        };
    }

    /** Cycle crédits : GRATUIT = 30 jours glissants ; autres = mois calendaire UTC. */
    public boolean rollingThirtyDayCredits() {
        return this == GRATUIT;
    }
}
