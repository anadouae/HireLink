package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.AiUsageLog;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.AiUsageLogRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import ma.ensat.hirelink.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ledger crédits IA F16 — paliers CDC §9.
 * Compteur durable via ai_usage_logs (pas de ConcurrentHashMap).
 * Matching local (F14) ne consomme rien. F15 : le crédit est réservé avant l'appel (B2) puis liquidé —
 * un appel qui échoue rend son crédit, jamais l'inverse.
 */
@Service
public class AiCreditService {

    private static final Logger log = LoggerFactory.getLogger(AiCreditService.class);

    private final AiUsageLogRepository aiUsageLogRepository;
    private final BillingCatalogService billingCatalogService;
    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final EntityManager entityManager;

    @Value("${hirelink.ai.reservation-stale-minutes:15}")
    private int staleReservationMinutes = 15;

    public AiCreditService(AiUsageLogRepository aiUsageLogRepository,
                           BillingCatalogService billingCatalogService,
                           UserRepository userRepository,
                           OrganizationRepository organizationRepository,
                           EntityManager entityManager) {
        this.aiUsageLogRepository = aiUsageLogRepository;
        this.billingCatalogService = billingCatalogService;
        this.userRepository = userRepository;
        this.organizationRepository = organizationRepository;
        this.entityManager = entityManager;
    }

    /** Une action IA réussie = un crédit. Le coût n'est pas une variable d'ajustement invisible. */
    public static final int COST_PER_ACTION = 1;

    /** Explication de score : gratuite mais plafonnée par jour pour maîtriser le coût LLM. */
    public static final String FEATURE_SCORE_EXPLAIN = "score-explain";
    public static final int FREE_SCORE_EXPLAIN_DAILY_LIMIT = 30;

    /** Début de journée UTC : fenêtre du plafond gratuit. */
    private static Instant startOfUtcDay() {
        return java.time.LocalDate.now(ZoneOffset.UTC)
                .atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    @Transactional(readOnly = true)
    public int freeScoreExplainsToday(Long userId) {
        return (int) aiUsageLogRepository.countSince(userId, FEATURE_SCORE_EXPLAIN, startOfUtcDay());
    }

    /**
     * Trace une action IA gratuite (0 crédit). Le compteur journalier reste alimenté même en cas d'échec
     * provider : c'est l'appel LLM qui coûte, pas le succès.
     */
    @Transactional
    public void logFreeAction(User user, String feature, LlmProvider.LlmResult result) {
        AiUsageLog row = new AiUsageLog();
        row.setUserId(user.getId());
        row.setOrganizationId(user.getAssignedOrgId());
        row.setFeature(feature);
        row.setProvider(result == null || result.provider() == null ? "unknown" : result.provider());
        row.setModel(result == null ? null : result.model());
        row.setCharsIn(result == null ? 0 : result.charsIn());
        row.setCharsOut(result == null ? 0 : result.charsOut());
        row.setCreditsSpent(0);
        row.setSuccess(result != null && result.success());
        aiUsageLogRepository.save(row);
    }

    public record CreditStatus(
            String plan,
            String planLabel,
            int monthlyMad,
            int limit,
            int used,
            int remaining,
            int costPerAction,
            int daysToReset,
            boolean premiumUnlimited,
            boolean allowed
    ) {}

    /** Ce qu'une formule a consommé, fonctionnalité par fonctionnalité, depuis le début du mois. */
    public record FeatureUse(String feature, int actions, int credits) {}

    /**
     * Recruteur : la formule de l’organisation prime (évite user=ACCES alors que l’org est PREMIUM).
     * Candidat / sans org : plan utilisateur, sinon défaut catalogue.
     */
    public PlanTier resolveTier(User user) {
        if (user.getRole() == Role.RECRUTEUR && user.getAssignedOrgId() != null) {
            Organization org = organizationRepository.findById(user.getAssignedOrgId()).orElse(null);
            if (org != null && org.getPlanTier() != null) {
                return PlanTier.normalize(org.getPlanTier(), Role.RECRUTEUR);
            }
        }
        return PlanTier.normalize(user.getPlanTier(),
                user.getRole() == null ? Role.CANDIDAT : user.getRole());
    }

    /** Le plafond mensuel vient du catalogue de plans (modifiable par l'administration). */
    public int limitFor(PlanTier tier) {
        return billingCatalogService.require(tier).getCredits();
    }

    /**
     * HireLink Pro : {@code weekly} crédits renouvelés chaque lundi (UTC) + {@code bonus} crédits par mois civil.
     * Les crédits de la semaine sont consommés d'abord ; au-delà, le bonus du mois prend le relais.
     */
    public record ProAllowance(int weekly, int weeklyUsed, int weeklyRemaining, int bonus, int bonusUsed,
                               int bonusRemaining, int monthUsed, int daysToWeeklyReset) {
        public int remaining() { return weeklyRemaining + bonusRemaining; }
        public int limit() { return monthUsed + remaining(); }
    }

    static boolean usesWeeklyAllowance(PlanTier tier) {
        return tier == PlanTier.PROFESSIONNEL || tier == PlanTier.ENTREPRISE;
    }

    /** HireLink Pro (crédits hebdomadaires + bonus). */
    public static boolean usesWeeklyAllowancePublic(PlanTier tier) {
        return usesWeeklyAllowance(tier);
    }

    /** Calcul pur (testable) à partir des crédits consommés par tranche « semaine ∩ mois », la dernière = en cours. */
    static ProAllowance proAllowance(List<Integer> usedPerWeekSegment, int weekly, int bonus, int daysToWeeklyReset) {
        int bonusUsed = 0;
        int monthUsed = 0;
        int current = 0;
        for (int i = 0; i < usedPerWeekSegment.size(); i++) {
            int u = Math.max(0, usedPerWeekSegment.get(i) == null ? 0 : usedPerWeekSegment.get(i));
            monthUsed += u;
            bonusUsed += Math.max(0, u - weekly);
            if (i == usedPerWeekSegment.size() - 1) current = u;
        }
        int weeklyUsed = Math.min(weekly, current);
        return new ProAllowance(weekly, weeklyUsed, Math.max(0, weekly - current), bonus, Math.min(bonus, bonusUsed),
                Math.max(0, bonus - bonusUsed), monthUsed, daysToWeeklyReset);
    }

    /** Tranches « semaine (lundi) ∩ mois civil » jusqu'à aujourd'hui, en UTC. */
    private ProAllowance proAllowance(Long userId, int bonus) {
        java.time.LocalDate today = java.time.LocalDate.now(ZoneOffset.UTC);
        YearMonth ym = YearMonth.from(today);
        java.time.LocalDate monthStart = ym.atDay(1);
        java.time.LocalDate monthEnd = ym.plusMonths(1).atDay(1);
        java.time.LocalDate weekStart = monthStart.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        List<Integer> segments = new ArrayList<>();
        while (!weekStart.isAfter(today)) {
            java.time.LocalDate from = weekStart.isBefore(monthStart) ? monthStart : weekStart;
            java.time.LocalDate to = weekStart.plusWeeks(1).isAfter(monthEnd) ? monthEnd : weekStart.plusWeeks(1);
            Integer sum = aiUsageLogRepository.sumCreditsSpent(userId,
                    from.atStartOfDay().toInstant(ZoneOffset.UTC), to.atStartOfDay().toInstant(ZoneOffset.UTC));
            segments.add(sum == null ? 0 : sum);
            weekStart = weekStart.plusWeeks(1);
        }
        java.time.LocalDate nextMonday = today.with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY));
        int days = (int) java.time.temporal.ChronoUnit.DAYS.between(today, nextMonday);
        return proAllowance(segments, ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_WEEKLY_AI_CREDITS, bonus, days);
    }

    /** Détail hebdomadaire + bonus pour l'affichage ; {@code null} hors HireLink Pro. */
    @Transactional(readOnly = true)
    public ProAllowance proAllowanceOf(User user) {
        PlanTier tier = resolveTier(user);
        if (!usesWeeklyAllowance(tier)) return null;
        return proAllowance(user.getId(), billingCatalogService.require(tier).getCredits());
    }

    @Transactional(readOnly = true)
    public CreditStatus status(User user) {
        PlanTier tier = resolveTier(user);
        ma.ensat.hirelink.model.CommercialPlan plan = billingCatalogService.require(tier);
        if (usesWeeklyAllowance(tier)) {
            ProAllowance a = proAllowance(user.getId(), plan.getCredits());
            return new CreditStatus(tier.name(), plan.getLabel(), plan.getMonthlyMad(), a.limit(), a.monthUsed(),
                    a.remaining(), COST_PER_ACTION, a.weeklyRemaining() > 0 ? a.daysToWeeklyReset() : daysToReset(),
                    true, a.remaining() > 0);
        }
        int limit = plan.getCredits();
        int u = tier.rollingThirtyDayCredits() ? usedLastDays(user.getId(), 30) : usedThisMonth(user.getId());
        boolean paid = tier.isPaid();
        int days = tier.rollingThirtyDayCredits() ? daysToRollingReset(user) : daysToReset();
        return new CreditStatus(
                tier.name(),
                plan.getLabel(),
                plan.getMonthlyMad(),
                limit,
                u,
                Math.max(0, limit - u),
                COST_PER_ACTION,
                days,
                paid,
                u < limit
        );
    }

    @Transactional(readOnly = true)
    public List<FeatureUse> monthlyByFeature(User user) {
        YearMonth ym = YearMonth.now(ZoneOffset.UTC);
        Instant from = ym.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant to = ym.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        List<FeatureUse> out = new ArrayList<>();
        for (Object[] row : aiUsageLogRepository.sumByFeature(user.getId(), from, to)) {
            String feature = String.valueOf(row[0]);
            int actions = row[1] == null ? 0 : ((Number) row[1]).intValue();
            int credits = row[2] == null ? 0 : ((Number) row[2]).intValue();
            out.add(new FeatureUse(feature, actions, credits));
        }
        return out;
    }

    /** Le compteur repart le 1er : le dire évite la question « quand est-ce que j'aurai de nouveau des crédits ? ». */
    private static int daysToReset() {
        java.time.LocalDate today = java.time.LocalDate.now(ZoneOffset.UTC);
        return (int) java.time.temporal.ChronoUnit.DAYS.between(
                today, YearMonth.from(today).atEndOfMonth().plusDays(1));
    }

    private int usedThisMonth(Long userId) {
        YearMonth ym = YearMonth.now(ZoneOffset.UTC);
        Instant from = ym.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        // Borne haute exclusive : +1 mois déjà ; pas de « now » qui exclurait une ligne à la même ms.
        Instant to = ym.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Integer sum = aiUsageLogRepository.sumCreditsSpent(userId, from, to);
        return sum == null ? 0 : sum;
    }

    /** Gratuit : fenêtre glissante 30 jours (renouvellement sans double attribution calendaire). */
    private int usedLastDays(Long userId, int days) {
        Instant now = Instant.now();
        Instant from = now.minus(Duration.ofDays(days));
        // Marge haute : Instant/MySQL DATETIME peut arrondir ; createdAt < now exclurait la ligne venant d'être écrite.
        Instant to = now.plusSeconds(60);
        Integer sum = aiUsageLogRepository.sumCreditsSpent(userId, from, to);
        return sum == null ? 0 : sum;
    }

    private int daysToRollingReset(User user) {
        Instant created = user.getCreatedAt() == null ? Instant.now() : user.getCreatedAt();
        long elapsed = Duration.between(created, Instant.now()).toDays();
        long intoCycle = Math.floorMod(elapsed, 30L);
        return (int) (30 - intoCycle);
    }

    /**
     * Réservation atomique d'un crédit AVANT l'appel IA (B2) : verrou de ligne sur le compte, contrôle du
     * solde, écriture d'une ligne déjà débitée. N appels simultanés sur le dernier crédit ne laissent donc
     * qu'un gagnant ; les autres reçoivent une 402 sans avoir payé d'appel.
     * La ligne reste « non liquidée » jusqu'à {@link #settle} ou {@link #release}.
     */
    @Transactional
    public AiUsageLog reserve(User user, String feature) {
        // Verrou ligne + flush : les réservations concurrentes voient le débit déjà gravé.
        userRepository.findByIdForUpdate(user.getId())
                .orElseThrow(() -> new java.util.NoSuchElementException("Compte inconnu"));
        entityManager.flush();
        // Calcul direct (pas status() readOnly) pour rester dans la même transaction d'écriture.
        PlanTier tier = resolveTier(user);
        if (usesWeeklyAllowance(tier)) {
            ProAllowance a = proAllowance(user.getId(), limitFor(tier));
            if (a.remaining() <= 0) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.PAYMENT_REQUIRED,
                        "Crédits IA épuisés : les " + a.weekly() + " crédits de la semaine et les " + a.bonus()
                                + " crédits bonus du mois sont utilisés. Les crédits de la semaine repartent dans "
                                + a.daysToWeeklyReset() + " jour" + (a.daysToWeeklyReset() > 1 ? "s" : "") + ".");
            }
            AiUsageLog pro = new AiUsageLog();
            pro.setUserId(user.getId());
            pro.setOrganizationId(user.getAssignedOrgId());
            pro.setFeature(feature);
            pro.setProvider("reservation");
            pro.setCreditsSpent(COST_PER_ACTION);
            pro.setSuccess(false);
            return aiUsageLogRepository.saveAndFlush(pro);
        }
        int limit = limitFor(tier);
        int used = tier.rollingThirtyDayCredits() ? usedLastDays(user.getId(), 30) : usedThisMonth(user.getId());
        if (used >= limit) {
            int days = tier.rollingThirtyDayCredits() ? daysToRollingReset(user) : daysToReset();
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.PAYMENT_REQUIRED,
                    "Crédits IA épuisés (" + used + "/" + limit + " ce mois). Le compteur repart dans "
                            + days + " jour" + (days > 1 ? "s" : "") + ".");
        }
        AiUsageLog row = new AiUsageLog();
        row.setUserId(user.getId());
        row.setOrganizationId(user.getAssignedOrgId());
        row.setFeature(feature);
        row.setProvider("reservation");
        row.setCreditsSpent(COST_PER_ACTION);
        row.setSuccess(false);
        return aiUsageLogRepository.saveAndFlush(row);
    }

    /** Liquidation après l'appel : succès = le débit reste ; échec = 0 crédit, aucune perte injustifiée. */
    @Transactional
    public void settle(AiUsageLog reservation, LlmProvider.LlmResult result) {
        if (reservation == null) return;
        reservation.setProvider(result.provider());
        reservation.setModel(result.model());
        reservation.setCharsIn(result.charsIn());
        reservation.setCharsOut(result.charsOut());
        boolean external = result.success()
                && result.provider() != null
                && !result.provider().toLowerCase(java.util.Locale.ROOT).startsWith("local");
        reservation.setSuccess(external);
        reservation.setCreditsSpent(external ? COST_PER_ACTION : 0);
        aiUsageLogRepository.save(reservation);
    }

    /** Libération quand l'appel n'aboutit pas du tout (exception) : le crédit est rendu. */
    @Transactional
    public void release(AiUsageLog reservation) {
        if (reservation == null) return;
        reservation.setCreditsSpent(0);
        reservation.setSuccess(false);
        aiUsageLogRepository.save(reservation);
    }

    /** Une réservation orpheline (processus arrêté en plein appel) ne doit pas immobiliser un crédit. */
    @Transactional
    public int releaseStaleReservations() {
        Instant before = Instant.now().minus(Duration.ofMinutes(staleReservationMinutes));
        List<AiUsageLog> stale = aiUsageLogRepository.findUnsettledReservations(before);
        for (AiUsageLog row : stale) {
            row.setCreditsSpent(0);
        }
        aiUsageLogRepository.saveAll(stale);
        if (!stale.isEmpty()) {
            log.info("{} réservation(s) de crédit IA rendue(s) faute de liquidation", stale.size());
        }
        return stale.size();
    }

    /** Balaye les réservations non liquidées : le crédit réservé par un appel interrompu revient à son titulaire. */
    @Scheduled(fixedDelayString = "${hirelink.ai.reservation-sweep-ms:900000}",
            initialDelayString = "${hirelink.ai.reservation-sweep-initial-delay-ms:120000}")
    @Transactional
    public void sweepStaleReservations() {
        releaseStaleReservations();
    }

}
