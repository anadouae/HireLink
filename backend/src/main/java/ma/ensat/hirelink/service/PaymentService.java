package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.BillingInvoice;
import ma.ensat.hirelink.model.Membership;
import ma.ensat.hirelink.model.OrgRole;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PaymentTransaction;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.BillingInvoiceRepository;
import ma.ensat.hirelink.repository.MembershipRepository;
import ma.ensat.hirelink.repository.PaymentTransactionRepository;
import ma.ensat.hirelink.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Abonnement et paiement simulé. Le montant vient toujours de la facture, jamais du navigateur. */
@Service
public class PaymentService {

    private static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");
    private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Set<String> CARD_KEYS = Set.of("pan", "card", "cardnumber", "number", "cvc", "cvv", "cryptogramme");

    private final BillingCatalogService billing;
    private final BillingInvoiceRepository invoices;
    private final PaymentTransactionRepository transactions;
    private final PaymentProvider provider;
    private final OrganizationService organizations;
    private final MembershipRepository memberships;
    private final UserRepository users;
    private final AuditService audit;
    private final InvoicePdfService pdf;

    public PaymentService(BillingCatalogService billing, BillingInvoiceRepository invoices,
                          PaymentTransactionRepository transactions, PaymentProvider provider,
                          OrganizationService organizations, MembershipRepository memberships,
                          UserRepository users, AuditService audit, InvoicePdfService pdf) {
        this.billing = billing;
        this.invoices = invoices;
        this.transactions = transactions;
        this.provider = provider;
        this.organizations = organizations;
        this.memberships = memberships;
        this.users = users;
        this.audit = audit;
        this.pdf = pdf;
    }

    /** Devis catalogue pour le rôle connecté (sans créer de facture). */
    @Transactional(readOnly = true)
    public Map<String, Object> quote(User user, String cycle) {
        return quote(user, cycle, null, null);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> quote(User user, String cycle, String planCode, String promoCode) {
        user = users.findById(user.getId()).orElseThrow();
        PlanTier target = resolveTargetPaidTier(user, planCode);
        Map<String, Object> quote = billing.quote(target, cycle);
        quote.put("role", user.getRole().name());
        quote.put("paymentMode", "CARD");
        if (promoCode != null && !promoCode.isBlank()) {
            // Délégué au service promotions via BillingController ; ici filet simple non appliqué.
            quote.put("promoRequested", promoCode.trim());
        }
        return quote;
    }

    private PlanTier resolveTargetPaidTier(User user, String planCode) {
        if (user.getRole() == Role.CANDIDAT) {
            if (planCode == null || planCode.isBlank()) return PlanTier.PERFORMANCE;
            PlanTier t = parseTier(planCode);
            if (t != PlanTier.PERFORMANCE) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Formule candidat payante : " + ma.ensat.hirelink.config.PlanSettings.CANDIDATE_PAID_LABEL + " uniquement.");
            }
            return t;
        }
        if (user.getRole() == Role.RECRUTEUR) {
            Membership m = organizations.requireMembership(user);
            if (m.getOrgRole() != OrgRole.OWNER) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Seul le créateur de l'espace règle la formule.");
            }
            if (planCode == null || planCode.isBlank()) return PlanTier.PROFESSIONNEL;
            PlanTier t = parseTier(planCode);
            // Une seule formule entreprise payante : HireLink Pro (l'ancien code ENTREPRISE y est ramené).
            if (t == PlanTier.ENTREPRISE) t = PlanTier.PROFESSIONNEL;
            if (t != PlanTier.PROFESSIONNEL) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Formule entreprise payante : " + ma.ensat.hirelink.config.PlanSettings.RECRUITER_PRO_LABEL + ".");
            }
            return t;
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Non disponible pour ce rôle.");
    }

    private static PlanTier parseTier(String code) {
        try {
            PlanTier t = PlanTier.valueOf(code.trim().toUpperCase());
            if (t == PlanTier.PREMIUM) return PlanTier.PROFESSIONNEL;
            if (t == PlanTier.ACCES) return PlanTier.ESSENTIEL;
            return t;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Code formule inconnu.");
        }
    }

    @Transactional
    public Map<String, Object> prepare(User user, String cycle) {
        return prepare(user, cycle, null, null, null);
    }

    @Transactional
    public Map<String, Object> prepare(User user, String cycle, String planCode, String promoCode,
                                       BillingPromotionService promotions) {
        expireIfDue(user);
        user = users.findById(user.getId()).orElseThrow();
        String period = "year".equalsIgnoreCase(cycle) ? "year" : "month";
        PlanTier target = resolveTargetPaidTier(user, planCode);
        BillingInvoice invoice;
        PlanTier current;
        String promoNote = null;
        int forcedTtc = -1;
        if (promoCode != null && !promoCode.isBlank()) {
            if (promotions == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Promotions indisponibles.");
            }
            var promo = promotions.requireUsable(promoCode, target.name(), Instant.now());
            int list = "year".equals(period)
                    ? billing.require(target).getYearlyMad()
                    : billing.require(target).getMonthlyMad();
            forcedTtc = promotions.applyDiscount(list, promo);
            promoNote = promo.getCode() + " — " + promo.getLabel();
            promotions.logApplied(user, promo, null, "Devis/facture " + target.name() + " → " + forcedTtc + " MAD TTC");
        }
        if (user.getRole() == Role.CANDIDAT) {
            current = PlanTier.normalize(user.getPlanTier(), Role.CANDIDAT);
            invoice = billing.issuePending(null, user, target, period, promoNote, forcedTtc);
        } else if (user.getRole() == Role.RECRUTEUR) {
            Membership m = organizations.requireMembership(user);
            current = PlanTier.normalize(m.getOrganization().getPlanTier(), Role.RECRUTEUR);
            invoice = billing.issuePending(m.getOrganization(), user, target, period, promoNote, forcedTtc);
        } else {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Non disponible pour ce rôle.");
        }
        if (invoice.getIssuedAt() != null && invoice.getIssuedAt().isAfter(Instant.now().minusSeconds(3))) {
            audit.ok("INVOICE_CREATED", user, "INVOICE", invoice.getId(), invoice.getNumber() + " · " + invoice.getAmountTtc() + " MAD");
        }
        Map<String, Object> out = state(user, current);
        out.put("pending", true);
        out.put("invoice", view(user, invoice));
        out.put("targetPlan", target.name());
        return out;
    }

    @Transactional
    public Map<String, Object> pay(User user, Map<String, Object> body) {
        rejectCardData(body);
        CardReceipt receipt = CardReceipt.from(body);
        long invoiceId = longOf(body.get("invoiceId"));
        String scenario = String.valueOf(body.get("scenario") == null ? "" : body.get("scenario")).trim().toUpperCase();
        if (!"SUCCESS".equals(scenario) && !"FAILURE".equals(scenario)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Opération de paiement inconnue.");
        }
        String key = String.valueOf(body.get("idempotencyKey") == null ? "" : body.get("idempotencyKey")).trim();
        if (!key.matches("[A-Za-z0-9_-]{8,80}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Clé d'idempotence invalide.");
        }
        BillingInvoice invoice = invoices.findByIdForUpdate(invoiceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Facture introuvable"));
        var existing = transactions.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            if (!existing.get().getInvoice().getId().equals(invoice.getId()) || !canView(user, invoice)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette clé appartient à une autre facture.");
            }
            return transactionView(existing.get());
        }
        if (!debtorOf(user, invoice)) {
            audit.fail("PAYMENT_DENIED", user.getEmail(), "Facture " + invoice.getNumber());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Vous n'êtes pas le débiteur de cette facture.");
        }
        if (body.get("amountTtc") != null && Math.abs(doubleOf(body.get("amountTtc")) - invoice.getAmountTtc()) > 0.001) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le montant est fixé par la facture.");
        }
        if ("PAYEE".equals(invoice.canonicalStatus()) || transactions.existsByInvoiceIdAndStatus(invoice.getId(), PaymentTransaction.Status.SUCCEEDED)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette facture est déjà payée.");
        }
        if (!invoice.payable()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette facture n'est pas payable.");
        }
        PaymentProvider.Outcome outcome = provider.charge(invoice, scenario);
        PaymentTransaction tx = new PaymentTransaction();
        tx.setInvoice(invoice);
        tx.setActorUserId(user.getId());
        tx.setIdempotencyKey(key);
        tx.setProvider(CardReceipt.displayProvider(provider.name()));
        tx.setCardLast4(receipt.last4);
        tx.setCardBrand(receipt.brand);
        tx.setReference(outcome.reference());
        tx.setAmountTtc(invoice.getAmountTtc());
        tx.setCurrency("MAD");
        tx.setScenario(scenario);
        tx.setCompletedAt(Instant.now());
        if (!outcome.success()) {
            tx.setStatus(PaymentTransaction.Status.FAILED);
            tx.setFailureReason(outcome.reason());
            transactions.save(tx);
            audit.log("PAYMENT_FAILED", user, "INVOICE", invoice.getId(), false, invoice.getNumber() + " · " + outcome.reference());
            return transactionView(tx);
        }
        tx.setStatus(PaymentTransaction.Status.SUCCEEDED);
        transactions.save(tx);
        invoice.setStatus("PAYEE");
        invoice.setPaidAt(tx.getCompletedAt());
        invoice.setTransactionRef(tx.getReference());
        Instant end = periodEnd(invoice.getCycle(), currentEnd(user, invoice));
        invoice.setPeriodEnd(end);
        // null ou false = droits pas encore appliqués (évite un abonnement payé sans crédits).
        if (!Boolean.TRUE.equals(invoice.getRightsApplied())) {
            grant(user, invoice, end);
            invoice.setRightsApplied(true);
        }
        invoices.save(invoice);
        audit.ok("PAYMENT_SUCCEEDED", user, "INVOICE", invoice.getId(), invoice.getNumber() + " · " + tx.getReference());
        Map<String, Object> out = transactionView(tx);
        out.put("planTier", freshTier(user));
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> payment(User user, Long id) {
        PaymentTransaction tx = transactions.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction introuvable"));
        if (!canView(user, tx.getInvoice())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Transaction inaccessible.");
        }
        return transactionView(tx);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> paymentByKey(User user, String key) {
        PaymentTransaction tx = transactions.findByIdempotencyKey(key)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction introuvable"));
        if (!canView(user, tx.getInvoice())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Transaction inaccessible.");
        }
        return transactionView(tx);
    }

    @Transactional
    public Map<String, Object> cancel(User user) {
        expireIfDue(user);
        user = users.findById(user.getId()).orElseThrow();
        if (user.getRole() == Role.CANDIDAT) {
            if (user.getPlanTier() != PlanTier.PERFORMANCE) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Aucun abonnement payant à résilier.");
            }
            user.setCancelAtPeriodEnd(true);
            users.save(user);
            audit.ok("SUBSCRIPTION_CANCEL_REQUESTED", user, "USER", user.getId(), untilText(user.getSubscriptionEndsAt()));
            return cancelView(user.getPlanTier().name(), user.getSubscriptionEndsAt());
        }
        Membership m = organizations.requireMembership(user);
        if (m.getOrgRole() != OrgRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Seul le créateur de l'espace résilie la formule.");
        }
        Organization org = m.getOrganization();
        PlanTier orgTier = PlanTier.normalize(org.getPlanTier(), Role.RECRUTEUR);
        if (!orgTier.isPaid()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Aucun abonnement payant à résilier.");
        }
        org.setCancelAtPeriodEnd(true);
        audit.ok("SUBSCRIPTION_CANCEL_REQUESTED", user, "ORGANIZATION", org.getId(), untilText(org.getSubscriptionEndsAt()));
        return cancelView(org.getPlanTier().name(), org.getSubscriptionEndsAt());
    }

    /** Factures du compte connecté (scope=mine) ou de son entreprise (scope=company), avec filtres et pagination. */
    @Transactional(readOnly = true)
    public Map<String, Object> list(User user, String scope, InvoiceFilters filters) {
        List<BillingInvoice> scoped = "company".equals(scope) ? companyInvoices(user) : personalInvoices(user);
        return page(user, scoped, filters);
    }

    /** Toutes les factures de la plateforme, pour l'administration : mêmes filtres, mêmes totaux. */
    @Transactional(readOnly = true)
    public Map<String, Object> listAll(InvoiceFilters filters) {
        return page(null, invoices.findAllByOrderByIssuedAtDesc(), filters);
    }

    private Map<String, Object> page(User viewer, List<BillingInvoice> scoped, InvoiceFilters filters) {
        List<BillingInvoice> perimeter = filters.parties(scoped);
        List<BillingInvoice> selected = filters.select(perimeter);
        List<Map<String, Object>> views;
        if (viewer == null) {
            views = selected.stream().map(billing::toInvoice).toList();
        } else {
            views = selected.stream().filter(row -> canView(viewer, row)).map(row -> view(viewer, row)).toList();
        }
        List<Map<String, Object>> matched = filters.search(views);
        double total = 0.0;
        for (Map<String, Object> row : matched) {
            Object amount = row.get("amountTtc");
            total += amount instanceof Number n ? n.doubleValue() : 0.0;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", filters.slice(matched));
        out.putAll(filters.meta(perimeter, filters.byType(perimeter), matched.size(), total));
        return out;
    }

    private List<BillingInvoice> companyInvoices(User user) {
        if (user.getRole() != Role.RECRUTEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé à l'entreprise.");
        }
        Membership m = organizations.requireMembership(user);
        return invoices.findByOrganizationIdOrderByIssuedAtDesc(m.getOrganization().getId());
    }

    private List<BillingInvoice> personalInvoices(User user) {
        return invoices.findByDebtorUserIdOrderByIssuedAtDesc(user.getId());
    }

    /** Encaissements mensuels de la plateforme, packs et abonnements distincts, pour le graphique d'administration. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> revenueByMonth(int months) {
        YearMonth current = YearMonth.now(ZONE);
        Map<String, double[]> buckets = new LinkedHashMap<>();
        for (int i = months - 1; i >= 0; i--) {
            buckets.put(current.minusMonths(i).toString(), new double[2]);
        }
        for (BillingInvoice row : invoices.findAll()) {
            if (!"PAYEE".equals(row.canonicalStatus())) continue;
            Instant paidAt = row.getPaidAt() == null ? row.getIssuedAt() : row.getPaidAt();
            if (paidAt == null) continue;
            double[] bucket = buckets.get(YearMonth.from(paidAt.atZone(ZONE)).toString());
            if (bucket == null) continue;
            bucket[0] += row.getAmountTtc();
            if (InvoiceFilters.isPack(row)) bucket[1] += row.getAmountTtc();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, double[]> entry : buckets.entrySet()) {
            Map<String, Object> month = new LinkedHashMap<>();
            month.put("month", entry.getKey());
            month.put("totalTtc", round2(entry.getValue()[0]));
            month.put("packTtc", round2(entry.getValue()[1]));
            month.put("subscriptionTtc", round2(entry.getValue()[0] - entry.getValue()[1]));
            out.add(month);
        }
        return out;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    /** Une date lisible pour le texte français : jamais un Instant brut dans un message destiné à un humain. */
    static String dayText(Instant instant) {
        return instant == null ? "" : DAY.format(instant.atZone(ZONE));
    }

    /** Facturation réelle d'une entreprise, pour la fiche d'administration : formule, échéance, totaux. */
    @Transactional(readOnly = true)
    public Map<String, Object> orgBilling(Organization org) {
        PlanTier tier = PlanTier.normalize(org.getPlanTier(), Role.RECRUTEUR);
        Instant endsAt = org.getSubscriptionEndsAt();
        List<BillingInvoice> rows = invoices.findByOrganizationIdOrderByIssuedAtDesc(org.getId());
        Map<String, Object> out = billingBlock(tier, endsAt, org.isCancelAtPeriodEnd(), rows);
        out.put("party", "organization");
        out.put("partyId", org.getId());
        out.put("partyLabel", org.getName());
        return out;
    }

    /**
     * Facturation réelle d'un compte, pour la fiche d'administration. Le périmètre est exactement
     * celui de « /admin/invoices?debtorId= » : le bloc et la liste filtrable ne se contredisent jamais.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> userBilling(User user) {
        PlanTier tier = PlanTier.normalize(user.getPlanTier(), user.getRole());
        Instant endsAt = user.getSubscriptionEndsAt();
        Map<String, Object> out = billingBlock(tier, endsAt, user.isCancelAtPeriodEnd(),
                invoices.findByDebtorUserIdOrderByIssuedAtDesc(user.getId()));
        out.put("party", "user");
        out.put("partyId", user.getId());
        out.put("partyLabel", user.getFullName());
        return out;
    }

    /**
     * Abonnement lu par son titulaire : la formule du compte pour un candidat, celle de l'entreprise
     * pour un recruteur. Même bloc que la fiche d'administration, donc mêmes libellés et mêmes dates.
     * « canCancel » reprend exactement la règle de « cancel » : l'interface ne propose jamais
     * une résiliation que le serveur refuserait.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> ownSubscription(User user) {
        if (user.getRole() == Role.RECRUTEUR) {
            Membership m = organizations.requireMembership(user);
            Organization org = m.getOrganization();
            Map<String, Object> out = orgBilling(org);
            out.put("canCancel", m.getOrgRole() == OrgRole.OWNER
                    && PlanTier.normalize(org.getPlanTier(), Role.RECRUTEUR).isPaid()
                    && !org.isCancelAtPeriodEnd());
            return out;
        }
        Map<String, Object> out = userBilling(user);
        out.put("canCancel", user.getRole() == Role.CANDIDAT
                && user.getPlanTier() == PlanTier.PERFORMANCE
                && !user.isCancelAtPeriodEnd());
        return out;
    }

    /** Formule + échéance + totaux d'un périmètre donné (entreprise ou compte). */
    private Map<String, Object> billingBlock(PlanTier tier, Instant endsAt, boolean cancelling, List<BillingInvoice> rows) {
        boolean expired = endsAt != null && endsAt.isBefore(Instant.now());
        double paid = 0.0;
        double due = 0.0;
        for (BillingInvoice row : rows) {
            if ("PAYEE".equals(row.canonicalStatus())) paid += row.getAmountTtc();
            else due += row.getAmountTtc();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("planTier", tier.name());
        out.put("planLabel", tier.displayLabel());
        out.put("paidPlan", tier.isPaid());
        out.put("renewsAt", endsAt == null ? "" : endsAt.toString());
        out.put("renewsAtText", dayText(endsAt));
        out.put("cancelAtPeriodEnd", cancelling);
        out.put("statusLabel", subscriptionLabel(tier, endsAt, expired, cancelling));
        out.put("invoiceCount", rows.size());
        out.put("paidTtc", round2(paid));
        out.put("dueTtc", round2(due));
        return out;
    }

    /** Libellé français de l'abonnement, cohérent avec la règle d'accès : une formule expirée redevient gratuite. */
    private static String subscriptionLabel(PlanTier tier, Instant endsAt, boolean expired, boolean cancelling) {
        if (!tier.isPaid()) return "Sans abonnement payant";
        if (endsAt == null) return "Actif · échéance non renseignée";
        if (expired) return "Abonnement échu le " + dayText(endsAt);
        if (cancelling) return "Résilié · accès jusqu'au " + dayText(endsAt);
        return "Actif jusqu'au " + dayText(endsAt);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> one(User user, Long id) {
        BillingInvoice invoice = invoices.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Facture introuvable"));
        if (!canView(user, invoice)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Facture inaccessible.");
        }
        return view(user, invoice);
    }

    @Transactional(readOnly = true)
    public byte[] pdf(User user, Long id) {
        BillingInvoice invoice = invoices.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Facture introuvable"));
        if (user.getRole() != Role.ADMINISTRATEUR && !canView(user, invoice)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Facture inaccessible.");
        }
        return pdf.render(invoice);
    }

    public Map<String, Object> view(User viewer, BillingInvoice invoice) {
        Map<String, Object> row = billing.toInvoice(invoice);
        row.put("canPay", viewer != null && viewer.getRole() != Role.ADMINISTRATEUR && canPay(viewer, invoice));
        return row;
    }

    private void grant(User actor, BillingInvoice invoice, Instant end) {
        PlanTier tier = PlanTier.valueOf(invoice.getPlanCode());
        if (invoice.getOrganization() != null) {
            organizations.applyPaidPlan(invoice.getOrganization().getId(), tier, end);
        } else {
            User debtor = users.findByIdForUpdate(invoice.getDebtorUser().getId()).orElseThrow();
            debtor.setPlanTier(tier);
            debtor.setSubscriptionEndsAt(end);
            debtor.setCancelAtPeriodEnd(false);
            users.save(debtor);
        }
        audit.ok("SUBSCRIPTION_ACTIVATED", actor, "INVOICE", invoice.getId(), invoice.getPlanCode() + " jusqu'au " + end);
    }

    private void expireIfDue(User user) {
        Instant now = Instant.now();
        if (user.getRole() == Role.CANDIDAT && user.isCancelAtPeriodEnd()
                && user.getSubscriptionEndsAt() != null && user.getSubscriptionEndsAt().isBefore(now)) {
            user.setPlanTier(PlanTier.GRATUIT);
            user.setSubscriptionEndsAt(null);
            user.setCancelAtPeriodEnd(false);
            users.save(user);
            audit.ok("SUBSCRIPTION_ENDED", user, "USER", user.getId(), "Retour à Gratuit");
            return;
        }
        if (user.getRole() != Role.RECRUTEUR) return;
        try {
            Membership m = organizations.requireMembership(user);
            Organization org = m.getOrganization();
            if (org.isCancelAtPeriodEnd() && org.getSubscriptionEndsAt() != null && org.getSubscriptionEndsAt().isBefore(now)) {
                organizations.downgradeExpired(org.getId());
                audit.ok("SUBSCRIPTION_ENDED", user, "ORGANIZATION", org.getId(), "Retour à la formule Gratuit");
            }
        } catch (ResponseStatusException ignored) {
            // pas d'organisation : rien à clôturer
        }
    }

    private Instant currentEnd(User user, BillingInvoice invoice) {
        if (invoice.getOrganization() != null) return invoice.getOrganization().getSubscriptionEndsAt();
        return user.getSubscriptionEndsAt();
    }

    private static Instant periodEnd(String cycle, Instant existing) {
        ZonedDateTime start = ZonedDateTime.ofInstant(existing != null && existing.isAfter(Instant.now()) ? existing : Instant.now(), ZONE);
        return ("year".equals(cycle) ? start.plusYears(1) : start.plusMonths(1)).toInstant();
    }

    private String freshTier(User user) {
        User fresh = users.findById(user.getId()).orElse(user);
        if (fresh.getRole() == Role.CANDIDAT) {
            return PlanTier.normalize(fresh.getPlanTier(), Role.CANDIDAT).name();
        }
        try {
            return organizations.requireMembership(fresh).getOrganization().getPlanTier().name();
        } catch (ResponseStatusException e) {
            return fresh.getPlanTier() == null ? "" : fresh.getPlanTier().name();
        }
    }

    private boolean canView(User user, BillingInvoice invoice) {
        if (user.getRole() == Role.ADMINISTRATEUR) return true;
        if (invoice.getDebtorUser() != null && invoice.getDebtorUser().getId().equals(user.getId())) return true;
        return invoice.getOrganization() != null && memberOf(user, invoice.getOrganization().getId());
    }

    private boolean canPay(User user, BillingInvoice invoice) {
        return invoice.payable() && debtorOf(user, invoice);
    }

    private boolean debtorOf(User user, BillingInvoice invoice) {
        if (user.getRole() == Role.ADMINISTRATEUR) return false;
        if (invoice.getDebtorUser() != null) return invoice.getDebtorUser().getId().equals(user.getId());
        return invoice.getOrganization() != null && ownerOf(user, invoice.getOrganization().getId());
    }

    private boolean memberOf(User user, Long orgId) {
        return memberships.findByOrganizationIdAndActiveTrue(orgId).stream().anyMatch(m -> m.getUser().getId().equals(user.getId()));
    }

    private boolean ownerOf(User user, Long orgId) {
        return memberships.findByOrganizationIdAndActiveTrue(orgId).stream()
                .anyMatch(m -> m.getUser().getId().equals(user.getId()) && m.getOrgRole() == OrgRole.OWNER);
    }

    private Map<String, Object> transactionView(PaymentTransaction tx) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", tx.getId());
        row.put("status", tx.getStatus().name());
        row.put("reference", tx.getReference());
        row.put("amountTtc", tx.getAmountTtc());
        row.put("currency", tx.getCurrency());
        row.put("provider", CardReceipt.displayProvider(tx.getProvider()));
        row.put("cardLast4", tx.getCardLast4() == null ? "" : tx.getCardLast4());
        row.put("cardBrand", tx.getCardBrand() == null ? "" : tx.getCardBrand());
        row.put("failureReason", tx.getFailureReason() == null ? "" : tx.getFailureReason());
        row.put("invoice", billing.toInvoice(tx.getInvoice()));
        return row;
    }

    private Map<String, Object> state(User user, PlanTier current) {
        PlanTier canon = PlanTier.normalize(current, user.getRole());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("planTier", canon.name());
        out.put("planLabel", canon.displayLabel());
        out.put("premium", canon.isPaid());
        out.put("paymentMode", "CARD");
        return out;
    }

    private Map<String, Object> cancelView(String tier, Instant until) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("planTier", tier);
        out.put("premium", "PREMIUM".equals(tier) || "PROFESSIONNEL".equals(tier)
                || "ENTREPRISE".equals(tier) || "PERFORMANCE".equals(tier));
        out.put("cancelAtPeriodEnd", true);
        out.put("accessUntil", until == null ? "" : until.toString());
        out.put("accessUntilText", dayText(until));
        out.put("paymentMode", "CARD");
        out.put("message", until == null
                ? "Résiliation enregistrée. Aucune date de fin n'avait été fixée pour cet abonnement : l'accès déjà ouvert est conservé."
                : "Résiliation enregistrée. L'accès reste ouvert jusqu'au " + dayText(until) + ".");
        return out;
    }

    private static String untilText(Instant until) {
        return until == null ? "date de fin inconnue, accès conservé" : "fin " + until;
    }

    static void rejectCardData(Map<String, Object> body) {
        if (body == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Requête vide.");
        for (String key : body.keySet()) {
            if (CARD_KEYS.contains(key.toLowerCase().replace("_", ""))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Aucune donnée bancaire n'est acceptée.");
            }
        }
    }

    private static long longOf(Object raw) {
        if (raw instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(String.valueOf(raw));
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Facture manquante.");
        }
    }

    private static double doubleOf(Object raw) {
        if (raw instanceof Number n) return n.doubleValue();
        return Double.parseDouble(String.valueOf(raw));
    }
}
