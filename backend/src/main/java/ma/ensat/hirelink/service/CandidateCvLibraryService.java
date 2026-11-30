package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.CandidateCv;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.CandidateCvRepository;
import ma.ensat.hirelink.repository.UserRepository;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class CandidateCvLibraryService {

    private static final int MAX_CVS = 12;
    private static final int MAX_LABEL = 160;

    private final CandidateCvRepository cvs;
    private final UserRepository users;
    private final CvStorage storage;

    public CandidateCvLibraryService(CandidateCvRepository cvs, UserRepository users, CvStorage storage) {
        this.cvs = cvs;
        this.users = users;
        this.storage = storage;
    }

    @Transactional
    public List<Map<String, Object>> list(User user) {
        requireCandidate(user);
        ensureSeeded(user);
        return cvs.findByUserIdOrderByPrimaryDescCreatedAtDesc(user.getId()).stream().map(this::toDto).toList();
    }

    @Transactional
    public Map<String, Object> upload(User user, MultipartFile file, String label, boolean makePrimary) {
        requireCandidate(user);
        ensureSeeded(user);
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choisissez un CV");
        }
        if (cvs.countByUserId(user.getId()) >= MAX_CVS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Limite de " + MAX_CVS + " CV atteinte");
        }
        try {
            String stored = storage.save("library", file.getOriginalFilename(), file.getBytes());
            String fileName = FileSignature.safeName(file.getOriginalFilename());
            CandidateCv row = new CandidateCv();
            row.setUser(user);
            row.setFileName(fileName);
            row.setStorageName(stored);
            row.setLabel(cleanLabel(label, fileName));
            row.setSectionsJson(null);
            row.setPrimary(false);
            row.setCreatedAt(Instant.now());
            row.setUpdatedAt(Instant.now());
            cvs.save(row);
            if (makePrimary || cvs.findFirstByUserIdAndPrimaryTrue(user.getId()).isEmpty()) {
                setPrimaryInternal(user, row);
            }
            return toDto(row);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Enregistrement du CV impossible");
        }
    }

    /**
     * Avant un remplacement de fichier profil : conserve l'ancien storage dans la bibliothèque
     * (sans le supprimer du disque).
     */
    @Transactional
    public void retainCurrentProfileCv(User user) {
        if (user == null || user.getRole() != Role.CANDIDAT) return;
        if (user.getCvStorageName() == null || user.getCvStorageName().isBlank()) return;
        CandidateCv existing = cvs.findFirstByUserIdAndStorageName(user.getId(), user.getCvStorageName()).orElse(null);
        if (existing != null) return;
        CandidateCv row = new CandidateCv();
        row.setUser(user);
        row.setStorageName(user.getCvStorageName());
        row.setFileName(user.getCvFileName() == null || user.getCvFileName().isBlank() ? "cv.pdf" : user.getCvFileName());
        row.setLabel(cleanLabel(null, row.getFileName()));
        row.setSectionsJson(user.getCvSections());
        row.setPrimary(false);
        row.setCreatedAt(Instant.now());
        row.setUpdatedAt(Instant.now());
        cvs.save(row);
    }

    /**
     * Après un import / saveCv classique : aligne la bibliothèque sur le CV du profil
     * sans supprimer les autres entrées.
     */
    @Transactional
    public void syncPrimaryFromUser(User user) {
        if (user == null || user.getRole() != Role.CANDIDAT) return;
        if (user.getCvStorageName() == null || user.getCvStorageName().isBlank()) return;
        CandidateCv existing = cvs.findFirstByUserIdAndStorageName(user.getId(), user.getCvStorageName()).orElse(null);
        if (existing == null) {
            existing = new CandidateCv();
            existing.setUser(user);
            existing.setStorageName(user.getCvStorageName());
            existing.setCreatedAt(Instant.now());
        }
        existing.setFileName(user.getCvFileName() == null || user.getCvFileName().isBlank() ? "cv.pdf" : user.getCvFileName());
        if (existing.getLabel() == null || existing.getLabel().isBlank()) {
            existing.setLabel(cleanLabel(null, existing.getFileName()));
        }
        existing.setSectionsJson(user.getCvSections());
        existing.setUpdatedAt(Instant.now());
        cvs.save(existing);
        setPrimaryInternal(user, existing);
    }

    /** Ajoute un fichier déjà stocké (ex. upload candidature) dans la bibliothèque. */
    @Transactional
    public Map<String, Object> addStoredCopy(User user, String storageName, String fileName, String sections, boolean makePrimary) {
        requireCandidate(user);
        ensureSeeded(user);
        if (storageName == null || storageName.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CV invalide");
        }
        if (cvs.countByUserId(user.getId()) >= MAX_CVS) {
            return Map.of("skipped", true, "reason", "limit");
        }
        try {
            String libraryStorage = storage.copy(storageName, "library");
            CandidateCv row = new CandidateCv();
            row.setUser(user);
            row.setStorageName(libraryStorage);
            row.setFileName(fileName == null || fileName.isBlank() ? "cv.pdf" : FileSignature.safeName(fileName));
            row.setLabel(cleanLabel(null, row.getFileName()));
            row.setSectionsJson(sections);
            row.setPrimary(false);
            row.setCreatedAt(Instant.now());
            row.setUpdatedAt(Instant.now());
            cvs.save(row);
            if (makePrimary || cvs.findFirstByUserIdAndPrimaryTrue(user.getId()).isEmpty()) {
                setPrimaryInternal(user, row);
            }
            return toDto(row);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Ajout à la bibliothèque impossible");
        }
    }

    @Transactional
    public Map<String, Object> rename(User user, Long id, String label) {
        CandidateCv row = owned(user, id);
        row.setLabel(cleanLabel(label, row.getFileName()));
        row.setUpdatedAt(Instant.now());
        cvs.save(row);
        return toDto(row);
    }

    @Transactional
    public Map<String, Object> setPrimary(User user, Long id) {
        CandidateCv row = owned(user, id);
        setPrimaryInternal(user, row);
        return toDto(row);
    }

    @Transactional
    public Map<String, Object> delete(User user, Long id) {
        CandidateCv row = owned(user, id);
        boolean wasPrimary = row.isPrimary();
        String storageName = row.getStorageName();
        cvs.delete(row);
        storage.delete(storageName);
        if (wasPrimary) {
            List<CandidateCv> rest = cvs.findByUserIdOrderByPrimaryDescCreatedAtDesc(user.getId());
            if (rest.isEmpty()) {
                user.setCvStorageName(null);
                user.setCvFileName(null);
                users.save(user);
            } else {
                setPrimaryInternal(user, rest.get(0));
            }
        }
        return Map.of("deleted", true, "id", id);
    }

    @Transactional(readOnly = true)
    public CvStorageFile loadFile(User user, Long id) {
        CandidateCv row = owned(user, id);
        Resource resource = storage.load(row.getStorageName());
        if (resource == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fichier CV introuvable");
        }
        return new CvStorageFile(resource, row.getFileName(), storage.mediaType(row.getStorageName()));
    }

    @Transactional(readOnly = true)
    public CandidateCv requireOwned(User user, Long id) {
        return owned(user, id);
    }

    private void ensureSeeded(User user) {
        if (cvs.countByUserId(user.getId()) > 0) return;
        if (user.getCvStorageName() == null || user.getCvStorageName().isBlank()) return;
        if (storage.load(user.getCvStorageName()) == null) return;
        CandidateCv row = new CandidateCv();
        row.setUser(user);
        row.setStorageName(user.getCvStorageName());
        row.setFileName(user.getCvFileName() == null || user.getCvFileName().isBlank() ? "cv.pdf" : user.getCvFileName());
        row.setLabel(cleanLabel(null, row.getFileName()));
        row.setSectionsJson(user.getCvSections());
        row.setPrimary(true);
        row.setCreatedAt(Instant.now());
        row.setUpdatedAt(Instant.now());
        cvs.save(row);
    }

    private void setPrimaryInternal(User user, CandidateCv row) {
        for (CandidateCv other : cvs.findByUserIdOrderByPrimaryDescCreatedAtDesc(user.getId())) {
            if (other.isPrimary() && !other.getId().equals(row.getId())) {
                other.setPrimary(false);
                other.setUpdatedAt(Instant.now());
                cvs.save(other);
            }
        }
        row.setPrimary(true);
        row.setUpdatedAt(Instant.now());
        cvs.save(row);
        user.setCvStorageName(row.getStorageName());
        user.setCvFileName(row.getFileName());
        if (row.getSectionsJson() != null && !row.getSectionsJson().isBlank()) {
            user.setCvSections(row.getSectionsJson());
        }
        users.save(user);
    }

    private CandidateCv owned(User user, Long id) {
        requireCandidate(user);
        if (id == null || id <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CV invalide");
        }
        return cvs.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "CV introuvable"));
    }

    private static void requireCandidate(User user) {
        if (user == null || user.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
    }

    private static String cleanLabel(String label, String fallback) {
        String raw = label == null || label.isBlank() ? fallback : label.trim();
        if (raw == null || raw.isBlank()) raw = "CV";
        if (raw.length() > MAX_LABEL) raw = raw.substring(0, MAX_LABEL);
        return raw.replaceAll("[\\r\\n\\t]+", " ").trim();
    }

    private Map<String, Object> toDto(CandidateCv row) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", row.getId());
        m.put("label", row.getLabel());
        m.put("fileName", row.getFileName());
        m.put("primary", row.isPrimary());
        m.put("hasSections", row.getSectionsJson() != null && !row.getSectionsJson().isBlank());
        m.put("createdAt", row.getCreatedAt() == null ? null : row.getCreatedAt().toString());
        m.put("updatedAt", row.getUpdatedAt() == null ? null : row.getUpdatedAt().toString());
        return m;
    }

    public record CvStorageFile(Resource resource, String filename, String mediaType) {}
}
