package ma.ensat.hirelink.service;

import ma.ensat.hirelink.service.external.ExternalJobConnector;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Orchestre la synchronisation des sources activees.
 * Phase 2 : delegue aux ExternalJobConnector (Greenhouse/Lever/Ashby) quand presents ;
 * conserve Remote OK comme chemin legacy.
 */
@Service
public class ExternalJobSyncFacade {

    private final ExternalJobImportService imports;
    private final ExternalSourceCatalog catalog;
    private final RemoteOkClient remoteOkClient;
    private final RemoteOkParser remoteOkParser = new RemoteOkParser();
    private final Map<String, ExternalJobConnector> connectors = new LinkedHashMap<>();

    public ExternalJobSyncFacade(ExternalJobImportService imports,
                                 ExternalSourceCatalog catalog,
                                 RemoteOkClient remoteOkClient,
                                 List<ExternalJobConnector> connectorList) {
        this.imports = imports;
        this.catalog = catalog;
        this.remoteOkClient = remoteOkClient;
        if (connectorList != null) {
            for (ExternalJobConnector c : connectorList) {
                connectors.put(c.sourceCode(), c);
            }
        }
    }

    public List<ExternalJobImportService.SyncReport> syncAllEnabled() {
        List<ExternalSourceCatalog.SourceInfo> enabled = new ArrayList<>();
        for (ExternalSourceCatalog.SourceInfo source : catalog.enabled()) {
            enabled.add(source);
        }
        if (enabled.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Aucune source externe n'est activee : la synchronisation est desactivee dans la configuration.");
        }
        // T09 : sources independantes en parallele (verrou par source dans importSnapshot).
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(
                Math.min(4, enabled.size()));
        try {
            List<java.util.concurrent.CompletableFuture<ExternalJobImportService.SyncReport>> futures = new ArrayList<>();
            for (ExternalSourceCatalog.SourceInfo source : enabled) {
                String code = source.code();
                futures.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try {
                        return syncOne(code);
                    } catch (RuntimeException e) {
                        return new ExternalJobImportService.SyncReport(
                                code, 0, 0, 0, 0, 0, 0, true,
                                e.getMessage() == null ? "echec" : e.getMessage());
                    }
                }, pool));
            }
            List<ExternalJobImportService.SyncReport> reports = new ArrayList<>();
            for (var f : futures) {
                reports.add(f.join());
            }
            return reports;
        } finally {
            pool.shutdownNow();
        }
    }

    public ExternalJobImportService.SyncReport syncOne(String code) {
        ExternalSourceCatalog.SourceInfo info = catalog.find(code);
        if (info == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Source inconnue.");
        }
        if (!info.enabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "La source " + info.label() + " est desactivee : aucune requete n'a ete envoyee.");
        }
        try {
            ExternalJobConnector connector = connectors.get(info.code());
            if (connector != null) {
                return imports.importSnapshot(info.code(), connector.fetchNormalized());
            }
            if (ExternalSourceCatalog.REMOTE_OK.equals(info.code())) {
                return imports.importSnapshot(info.code(), remoteOkParser.parse(remoteOkClient.fetch()));
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Connecteur non implemente pour " + info.code());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Le flux " + info.label() + " a un format inattendu. Les offres deja importees sont conservees.");
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Impossible de lire le flux " + info.label() + ".");
        }
    }

    /** Sync d'un board ATS allowliste (provider + boardKey). */
    public ExternalJobImportService.SyncReport syncBoard(String provider, String boardKey) {
        ExternalJobConnector connector = connectors.get(provider == null ? "" : provider.trim().toUpperCase());
        if (connector == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Connecteur ATS inconnu.");
        }
        if (!connector.providerEnabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Le provider " + connector.label() + " est desactive.");
        }
        try {
            return imports.importSnapshot(connector.sourceCode(), connector.fetchNormalized(boardKey));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

}