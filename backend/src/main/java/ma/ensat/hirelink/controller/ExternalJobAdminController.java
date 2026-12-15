package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.ExternalJobOffer;
import ma.ensat.hirelink.model.ExternalSyncRun;
import ma.ensat.hirelink.repository.ExternalJobOfferRepository;
import ma.ensat.hirelink.repository.ExternalSyncRunRepository;
import ma.ensat.hirelink.service.CatalogListingIndexer;
import ma.ensat.hirelink.service.ExternalJobSyncFacade;
import ma.ensat.hirelink.service.ExternalSourceCatalog;
import ma.ensat.hirelink.service.external.ExternalBoardDefinition;
import ma.ensat.hirelink.service.external.ExternalBoardRegistry;
import ma.ensat.hirelink.service.web.WebJobSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Pilotage des sources externes. Ne modifie pas le texte de l'annonce d'origine. */
@RestController
@RequestMapping("/api/v1/admin/external-offers")
@PreAuthorize("hasRole('ADMINISTRATEUR')")
@Tag(name = "Admin — offres externes", description = "Modération des offres provenant de sources externes.")
public class ExternalJobAdminController {

    private final ExternalJobOfferRepository offers;
    private final ExternalSyncRunRepository runs;
    private final ExternalSourceCatalog catalog;
    private final ExternalBoardRegistry boards;
    private final ExternalJobSyncFacade sync;
    private final CatalogListingIndexer catalogIndexer;
    private final List<WebJobSource> webSources;
    private final boolean webSearchEnabled;

    public ExternalJobAdminController(ExternalJobOfferRepository offers,
                                      ExternalSyncRunRepository runs,
                                      ExternalSourceCatalog catalog,
                                      ExternalBoardRegistry boards,
                                      ExternalJobSyncFacade sync,
                                      CatalogListingIndexer catalogIndexer,
                                      List<WebJobSource> webSources,
                                      @Value("${hirelink.web-search.enabled:false}") boolean webSearchEnabled) {
        this.offers = offers;
        this.runs = runs;
        this.catalog = catalog;
        this.boards = boards;
        this.sync = sync;
        this.catalogIndexer = catalogIndexer;
        this.webSources = webSources;
        this.webSearchEnabled = webSearchEnabled;
    }

    /** Une source Web est prête seulement si son connecteur n'est pas désactivé par configuration. */
    private boolean liveReady(String code) {
        return webSources.stream()
                .filter(w -> w.code().equals(code))
                .findFirst()
                .map(WebJobSource::isReady)
                .orElse(false);
    }

    @Operation(summary = "Status")
    @GetMapping("/status")
    public Map<String, Object> status() {
        Set<String> live = catalog.enabled().stream()
                .map(ExternalSourceCatalog.SourceInfo::code)
                .collect(Collectors.toSet());
        List<ExternalJobOffer> visible = offers.findByAvailableTrueOrderByPublishedAtDesc().stream()
                .filter(o -> !o.isQuarantined())
                .toList();
        long hidden = catalog.all().stream()
                .mapToLong(s -> offers.findBySource(s.code()).stream().filter(ExternalJobOffer::isHiddenByAdmin).count())
                .sum();
        long quarantined = catalog.all().stream()
                .mapToLong(s -> offers.findBySource(s.code()).stream().filter(ExternalJobOffer::isQuarantined).count())
                .sum();

        List<Map<String, Object>> sources = new ArrayList<>();
        for (ExternalSourceCatalog.SourceInfo s : catalog.all()) {
            Map<String, Object> row = catalog.toMap(s);
            // « Activée » = réellement utilisée : import activé, ou source Web prête pour la recherche
            // instantanée (un flag d'import à false ne suffit pas à conclure pour un site interrogé en direct).
            row.put("active", s.enabled() || (webSearchEnabled && liveReady(s.code())));
            row.put("availableCount", offers.findBySource(s.code()).stream().filter(ExternalJobOffer::isAvailable).count());
            row.put("hiddenCount", offers.findBySource(s.code()).stream().filter(ExternalJobOffer::isHiddenByAdmin).count());
            row.put("quarantinedCount", offers.findBySource(s.code()).stream().filter(ExternalJobOffer::isQuarantined).count());
            runs.findFirstBySourceOrderByFinishedAtDesc(s.code()).ifPresent(run -> row.put("last", runOf(run)));
            sources.add(row);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("enabled", !live.isEmpty());
        body.put("sources", sources);
        body.put("availableCount", visible.size());
        body.put("hiddenCount", hidden);
        body.put("quarantinedCount", quarantined);
        body.put("boards", boards.all().stream().map(this::boardRow).toList());
        body.put("offers", visible.stream().limit(40).map(this::brief).toList());
        if (!sources.isEmpty()) {
            Object last = sources.stream()
                    .filter(s -> s.get("last") != null)
                    .map(s -> s.get("last"))
                    .findFirst()
                    .orElse(null);
            if (last != null) body.put("last", last);
        }
        // Deux mécanismes distincts : import catalogue (sync) vs recherche Web directe (éphémère).
        Map<String, Object> importCatalog = new LinkedHashMap<>();
        importCatalog.put("mechanism", "PARTNER_INDEX");
        importCatalog.put("label", "Offres importées");
        importCatalog.put("enabled", !live.isEmpty());
        importCatalog.put("availableCount", visible.size());
        importCatalog.put("hiddenCount", hidden);
        importCatalog.put("syncApplicable", false);
        importCatalog.put("sources", catalog.enabled().stream()
                .filter(s -> !"web-search".equals(s.kind()) && !"web-fallback".equals(s.kind()))
                .map(ExternalSourceCatalog.SourceInfo::label).toList());
        importCatalog.put("summary", live.isEmpty()
                ? "Aucune source d’import n’est active pour compléter le catalogue candidat."
                : "Catalogue synchronisé depuis les sources activées (ATS, agrégateurs…).");
        body.put("importCatalog", importCatalog);

        Map<String, Object> webDirect = new LinkedHashMap<>();
        webDirect.put("mechanism", "WEB_DIRECT_SEARCH");
        webDirect.put("label", "Recherche instantanée");
        webDirect.put("enabled", webSearchEnabled);
        webDirect.put("syncApplicable", false);
        webDirect.put("providers", catalog.all().stream()
                .filter(s -> "web-search".equals(s.kind()) || "remote".equals(s.kind()))
                .filter(s -> webSearchEnabled && liveReady(s.code()))
                .map(ExternalSourceCatalog.SourceInfo::label).toList());
        webDirect.put("summary", webSearchEnabled
                ? "À chaque recherche d’un candidat, HireLink interroge ces sites d’emploi publics. Rien n’est stocké : le candidat postule sur le site d’origine."
                : "La recherche instantanée est désactivée : les candidats voient les offres HireLink et le catalogue importé.");
        body.put("webDirectSearch", webDirect);
        return body;
    }

    @Operation(summary = "Import history")
    @GetMapping("/runs")
    public List<Map<String, Object>> importHistory(
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "30") int limit) {
        int safe = Math.max(1, Math.min(limit, 100));
        return runs.findAll(org.springframework.data.domain.PageRequest.of(
                        0, safe, org.springframework.data.domain.Sort.by(
                                org.springframework.data.domain.Sort.Direction.DESC, "finishedAt")))
                .stream()
                .map(r -> {
                    Map<String, Object> row = runOf(r);
                    row.put("id", r.getId());
                    row.put("sourceLabel", catalog.labelOf(r.getSource()));
                    return row;
                })
                .toList();
    }

    @Operation(summary = "List boards")
    @GetMapping("/boards")
    public List<Map<String, Object>> listBoards() {
        return boards.all().stream().map(this::boardRow).toList();
    }

    @Operation(summary = "Sync board")
    @PostMapping("/boards/{provider}/{boardKey}/sync")
    public Map<String, Object> syncBoard(@PathVariable String provider, @PathVariable String boardKey) {
        var report = sync.syncBoard(provider, boardKey);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("report", report);
        return body;
    }

    @Operation(summary = "Hide")
    @PostMapping("/{publicId}/hide")
    public Map<String, Object> hide(@PathVariable String publicId) {
        ExternalJobOffer offer = offers.findById(numericId(publicId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offre externe introuvable"));
        offer.setHiddenByAdmin(true);
        offer.setAvailable(false);
        offers.save(offer);
        catalogIndexer.syncExternal(offer);
        return Map.of("id", "ext-" + offer.getId(), "hidden", true);
    }

    private Map<String, Object> boardRow(ExternalBoardDefinition b) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("provider", b.provider());
        row.put("boardKey", b.boardKey());
        row.put("companyName", b.companyName());
        row.put("referenceUrl", b.referenceUrl());
        row.put("regionHint", b.regionHint());
        row.put("enabled", b.enabled());
        row.put("attributionNotes", b.attributionNotes());
        row.put("verificationNotes", b.verificationNotes());
        return row;
    }

    private Map<String, Object> brief(ExternalJobOffer offer) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", "ext-" + offer.getId());
        row.put("title", offer.getTitle());
        row.put("companyName", offer.getCompany());
        row.put("source", offer.getSource());
        row.put("sourceLabel", catalog.labelOf(offer.getSource()));
        row.put("boardKey", offer.getBoardKey());
        row.put("urlQuality", offer.getUrlQuality());
        row.put("quarantined", offer.isQuarantined());
        row.put("originUrl", offer.getOriginUrl());
        row.put("applyUrl", offer.getApplyUrl());
        row.put("opportunityType", offer.getOpportunityType());
        row.put("geographyScope", offer.getGeographyScope());
        row.put("remoteEligibility", offer.getRemoteEligibility());
        row.put("applicationDeadline", offer.getApplicationDeadline());
        return row;
    }

    private static Map<String, Object> runOf(ExternalSyncRun run) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("source", run.getSource());
        row.put("created", run.getCreatedCount());
        row.put("updated", run.getUpdatedCount());
        row.put("withdrawn", run.getWithdrawnCount());
        row.put("rejected", run.getRejectedCount());
        row.put("duplicates", run.getDuplicateCount());
        row.put("keptPrevious", run.isKeptPrevious());
        row.put("message", run.getMessage());
        row.put("finishedAt", run.getFinishedAt());
        return row;
    }

    static long numericId(String publicId) {
        String raw = publicId == null ? "" : publicId;
        if (raw.startsWith("ext-")) raw = raw.substring(4);
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiant externe illisible");
        }
    }
}