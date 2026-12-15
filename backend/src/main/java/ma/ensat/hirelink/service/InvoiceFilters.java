package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.BillingInvoice;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Filtres communs des listes de factures (candidat, entreprise, administration).
 * Les bornes de date sont inclusives et interprétées dans le fuseau du site, comme les échéances d'abonnement.
 * Aucun paramètre n'atteint la base : tout est validé puis appliqué à la liste déjà chargée.
 */
public final class InvoiceFilters {

    private static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");
    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 200;
    private static final int MAX_MONTHS = 24;

    public static final List<String> STATUSES = List.of("ALL", "PAYEE", "NON_PAYEE");
    public static final List<String> TYPES = List.of("ALL", "SUBSCRIPTION", "PACK");
    public static final List<String> SORTS = List.of("date:desc", "date:asc", "amount:desc", "amount:asc", "number:asc");
    public static final List<String> AUDIENCES = List.of("ALL", "ENTREPRISE", "CANDIDAT");

    private final Instant from;
    private final Instant toExclusive;
    private final String fromText;
    private final String toText;
    private final String status;
    private final String type;
    private final String plan;
    private final String query;
    private final String sort;
    private final int page;
    private final int size;
    private final Long debtorId;
    private final Long organizationId;
    private final String audience;

    private InvoiceFilters(Instant from, Instant toExclusive, String fromText, String toText, String status,
                           String type, String plan, String query, String sort, int page, int size,
                           Long debtorId, Long organizationId, String audience) {
        this.from = from;
        this.toExclusive = toExclusive;
        this.fromText = fromText;
        this.toText = toText;
        this.status = status;
        this.type = type;
        this.plan = plan;
        this.query = query;
        this.sort = sort;
        this.page = page;
        this.size = size;
        this.debtorId = debtorId;
        this.organizationId = organizationId;
        this.audience = audience;
    }

    public static InvoiceFilters of(String from, String to, String status, String type, String plan,
                                    String q, String sort, String page, String size,
                                    String user, String org, String audience) {
        LocalDate start = date(from, "date de début");
        LocalDate end = date(to, "date de fin");
        if (start != null && end != null && start.isAfter(end)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La date de début est postérieure à la date de fin.");
        }
        String wantedStatus = upper(status, "ALL", STATUSES, "statut");
        String wantedType = upper(type, "ALL", TYPES, "type");
        String wantedSort = sort == null || sort.isBlank() ? "date:desc" : sort.trim().toLowerCase(Locale.ROOT);
        if (!SORTS.contains(wantedSort)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tri de factures inconnu.");
        }
        String code = plan == null ? "" : plan.trim();
        if (code.length() > 40) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Formule ou pack trop long pour être recherché.");
        }
        String text = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        if (text.length() > 80) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Recherche trop longue (80 caractères maximum).");
        }
        int parsedPage = integer(page, 0, "page");
        int parsedSize = integer(size, DEFAULT_PAGE_SIZE, "taille de page");
        if (parsedSize < 1 || parsedSize > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le nombre de factures par page doit être entre 1 et 200.");
        }
        return new InvoiceFilters(
                start == null ? null : start.atStartOfDay(ZONE).toInstant(),
                end == null ? null : end.plusDays(1).atStartOfDay(ZONE).toInstant(),
                start == null ? "" : start.toString(),
                end == null ? "" : end.toString(),
                wantedStatus, wantedType, code, text, wantedSort,
                Math.max(0, parsedPage), parsedSize,
                identifier(user, "L'identifiant du compte"), identifier(org, "L'identifiant de l'entreprise"),
                upper(audience, "ALL", AUDIENCES, "périmètre"));
    }

    /**
     * Périmètre d'une seule personne ou d'une seule entreprise.
     * Il borne aussi les totaux : « encaissé » doit vouloir dire la même chose que les lignes affichées.
     */
    public List<BillingInvoice> parties(List<BillingInvoice> rows) {
        if (debtorId == null && organizationId == null && "ALL".equals(audience)) return rows;
        List<BillingInvoice> out = new ArrayList<>();
        for (BillingInvoice row : rows) {
            if (debtorId != null && !debtorId.equals(debtorIdOf(row))) continue;
            if (organizationId != null && !organizationId.equals(organizationIdOf(row))) continue;
            // Une facture adressée à une entreprise relève des entreprises ; sans entreprise, c'est un compte personnel.
            if ("ENTREPRISE".equals(audience) && organizationIdOf(row) == null) continue;
            if ("CANDIDAT".equals(audience) && organizationIdOf(row) != null) continue;
            out.add(row);
        }
        return out;
    }

    /** Identifiant sans charger l'association : la clé primaire est déjà portée par la proxy. */
    private static Long debtorIdOf(BillingInvoice row) {
        return row.getDebtorUser() == null ? null : row.getDebtorUser().getId();
    }

    private static Long organizationIdOf(BillingInvoice row) {
        return row.getOrganization() == null ? null : row.getOrganization().getId();
    }

    /** Une facture « pack » est une prestation ponctuelle : son code de formule commence par PACK_. */
    public static boolean isPack(BillingInvoice invoice) {
        String code = invoice.getPlanCode() == null ? "" : invoice.getPlanCode().toUpperCase(Locale.ROOT);
        return code.startsWith("PACK_") || "once".equalsIgnoreCase(invoice.getCycle());
    }

    /** Restreint au seul type choisi : la liste des formules proposées suit alors ce type. */
    public List<BillingInvoice> byType(List<BillingInvoice> rows) {
        if ("ALL".equals(type)) return rows;
        List<BillingInvoice> out = new ArrayList<>();
        for (BillingInvoice row : rows) {
            if ("PACK".equals(type) ? isPack(row) : !isPack(row)) out.add(row);
        }
        return out;
    }

    public List<BillingInvoice> select(List<BillingInvoice> rows) {
        List<BillingInvoice> out = new ArrayList<>();
        for (BillingInvoice row : rows) {
            if (row.getIssuedAt() == null) continue;
            if (from != null && row.getIssuedAt().isBefore(from)) continue;
            if (toExclusive != null && !row.getIssuedAt().isBefore(toExclusive)) continue;
            if (!"ALL".equals(status) && !status.equals(row.canonicalStatus())) continue;
            if ("PACK".equals(type) && !isPack(row)) continue;
            if ("SUBSCRIPTION".equals(type) && isPack(row)) continue;
            if (!plan.isEmpty() && !plan.equalsIgnoreCase(row.getPlanCode())) continue;
            out.add(row);
        }
        out.sort(comparator());
        return out;
    }

    /** Recherche texte appliquée après la mise en forme : numéro, formule, destinataire et e-mail. */
    public List<Map<String, Object>> search(List<Map<String, Object>> views) {
        if (query.isEmpty()) return views;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : views) {
            String haystack = (String.valueOf(row.getOrDefault("number", "")) + " "
                    + row.getOrDefault("planLabel", "") + " "
                    + row.getOrDefault("plan", "") + " "
                    + row.getOrDefault("organization", "") + " "
                    + row.getOrDefault("debtorName", "") + " "
                    + row.getOrDefault("debtorEmail", "")).toLowerCase(Locale.ROOT);
            if (haystack.contains(query)) out.add(row);
        }
        return out;
    }

    public List<Map<String, Object>> slice(List<Map<String, Object>> views) {
        int start = clampedPage(views.size()) * size;
        return new ArrayList<>(views.subList(start, Math.min(start + size, views.size())));
    }

    /** Une page hors de la liste filtrée retombe sur la dernière page existante, jamais sur une liste vide. */
    private int clampedPage(int matched) {
        return Math.min(page, Math.max(0, (matched - 1) / size));
    }

    /** Options de la liste : le front n'invente ni formules, ni packs, ni total. */
    public Map<String, Object> meta(List<BillingInvoice> scoped, List<BillingInvoice> planSource, int matched, double totalTtc) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("page", clampedPage(matched));
        out.put("size", size);
        out.put("sort", sort);
        out.put("from", fromText);
        out.put("to", toText);
        out.put("status", status);
        out.put("type", type);
        out.put("plan", plan);
        out.put("debtorId", debtorId == null ? "" : debtorId.toString());
        out.put("organizationId", organizationId == null ? "" : organizationId.toString());
        out.put("audience", audience);
        out.put("q", query);
        out.put("count", matched);
        out.put("totalTtc", Math.round(totalTtc * 100.0) / 100.0);
        out.put("pageCount", (int) Math.ceil(matched / (double) size));
        out.put("sorts", SORTS);
        out.put("plans", planOptions(planSource));
        // Encaissé et reste à recevoir du périmètre entier : la pagination ne doit pas changer ces totaux.
        double[] totals = settledTotals(scoped);
        out.put("paidTtc", totals[0]);
        out.put("dueTtc", totals[1]);
        return out;
    }

    /** Somme des factures payées puis des factures non payées du périmètre, arrondie au centime. */
    private static double[] settledTotals(List<BillingInvoice> scoped) {
        double paid = 0.0;
        double due = 0.0;
        for (BillingInvoice row : scoped) {
            if ("PAYEE".equals(row.canonicalStatus())) paid += row.getAmountTtc();
            else due += row.getAmountTtc();
        }
        return new double[]{Math.round(paid * 100.0) / 100.0, Math.round(due * 100.0) / 100.0};
    }

    /** Formules et packs réellement présents dans le périmètre, avec leur libellé et leur type. */
    private static List<Map<String, Object>> planOptions(List<BillingInvoice> scoped) {
        Map<String, Map<String, Object>> byCode = new LinkedHashMap<>();
        for (BillingInvoice row : scoped) {
            String code = row.getPlanCode() == null ? "" : row.getPlanCode();
            if (code.isEmpty()) continue;
            Map<String, Object> option = byCode.get(code);
            if (option == null) {
                option = new LinkedHashMap<>();
                option.put("code", code);
                option.put("label", row.getPlanLabel() == null || row.getPlanLabel().isBlank() ? code : row.getPlanLabel());
                option.put("type", isPack(row) ? "PACK" : "SUBSCRIPTION");
                option.put("count", 0);
                byCode.put(code, option);
            }
            option.put("count", ((Integer) option.get("count")) + 1);
        }
        List<Map<String, Object>> out = new ArrayList<>(byCode.values());
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("label"))));
        return out;
    }

    private Comparator<BillingInvoice> comparator() {
        return switch (sort) {
            case "date:asc" -> Comparator.comparing(BillingInvoice::getIssuedAt);
            case "amount:desc" -> Comparator.comparingDouble(BillingInvoice::getAmountTtc).reversed();
            case "amount:asc" -> Comparator.comparingDouble(BillingInvoice::getAmountTtc);
            case "number:asc" -> Comparator.comparing(BillingInvoice::getNumber);
            default -> Comparator.comparing(BillingInvoice::getIssuedAt).reversed();
        };
    }

    private static LocalDate date(String value, String label) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value.trim());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Date invalide (" + label + ") : format attendu AAAA-MM-JJ.");
        }
    }

    private static String upper(String value, String fallback, List<String> allowed, String label) {
        String v = value == null || value.isBlank() ? fallback : value.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(v)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le " + label + " demandé n'existe pas.");
        }
        return v;
    }

    private static int integer(String value, int fallback, String label) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La " + label + " demandée n'est pas un nombre.");
        }
    }

    /** Un identifiant de compte ou d'entreprise : chiffres seulement, jamais une chaîne quelconque. */
    private static Long identifier(String value, String label) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        if (!trimmed.matches("[1-9][0-9]{0,18}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + " n'est pas un identifiant valide.");
        }
        return Long.valueOf(trimmed);
    }

    /** Nombre de mois d'un graphique : entier petit et borné, refusé en français sinon. */
    public static int count(String value, int fallback, String label) {
        if (value == null || value.isBlank()) return fallback;
        String trimmed = value.trim();
        if (!trimmed.matches("[0-9]{1,3}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le " + label + " demandé n'est pas un nombre.");
        }
        int parsed = Integer.parseInt(trimmed);
        if (parsed < 1 || parsed > MAX_MONTHS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le " + label + " demandé doit être entre 1 et " + MAX_MONTHS + ".");
        }
        return parsed;
    }
}
