package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.ExpertProof;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ExpertProofRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Justificatifs des experts : l'expert dépose sa pièce d'identité, ses diplômes, certifications, références et
 * portfolio (fichier PDF/JPG/PNG de 5 Mo maximum ; le lien ne suffit que pour LinkedIn ou un portfolio en ligne) ;
 * l'administration les consulte avant de valider ou refuser le profil. Les fichiers ne sont jamais exposés aux candidats.
 */
@Service
public class ExpertProofService {

    /** Types proposés dans l'espace expert : les documents d'une personne, jamais ceux d'une organisation. */
    static final List<String> KIND_ORDER = List.of("IDENTITY", "DIPLOMA", "CERTIFICATION", "WORK_ATTESTATION",
            "TRAINING_ATTESTATION", "REFERENCE", "PORTFOLIO", "LINKEDIN", "CHARTER_ACCEPTANCE");
    /** Libellés repris du catalogue unique du centre de vérification : une seule liste pilote l'application. */
    public static final Map<String, String> KINDS;

    static {
        Map<String, String> labelled = new LinkedHashMap<>();
        for (String code : KIND_ORDER) labelled.put(code, VerificationService.KINDS.get(code));
        KINDS = java.util.Collections.unmodifiableMap(labelled);
    }

    static final int MAX_BYTES = 5_000_000;
    static final int MAX_PROOFS = 15;

    /**
     * Les trois catégories que l'administration doit pouvoir contrôler avant de valider un profil expert
     * (identité, qualification, expérience). Chaque entrée porte les types qui la satisfont : l'écran expert
     * lit cette liste au lieu de la recopier, pour qu'une preuve acceptée ici et une case du checklist
     * administrateur ne puissent plus diverger.
     */
    public static final List<Map<String, Object>> REQUIRED_DOCUMENTS = List.of(
            requirement("identity", "Pièce d'identité", "Carte d'identité nationale ou passeport en cours de validité.",
                    List.of("IDENTITY")),
            requirement("qualification", "Diplôme ou certification",
                    "Le diplôme ou la certification qui atteste de votre compétence.",
                    List.of("DIPLOMA", "CERTIFICATION", "TRAINING_ATTESTATION", "WORK_ATTESTATION")),
            requirement("experience", "Référence ou portfolio",
                    "Lettre de recommandation, attestation d'employeur, profil LinkedIn ou portfolio de vos accompagnements.",
                    List.of("REFERENCE", "PORTFOLIO", "LINKEDIN")));

    private static Map<String, Object> requirement(String key, String label, String hint, List<String> kinds) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        m.put("hint", hint);
        m.put("kinds", kinds);
        return m;
    }

    private final ExpertProofRepository proofs;
    private final TrainerRepository trainers;
    private final CvStorage storage;
    private final AuditService audit;
    private final VerificationService verification;

    public ExpertProofService(ExpertProofRepository proofs, TrainerRepository trainers, CvStorage storage,
                              AuditService audit, VerificationService verification) {
        this.proofs = proofs;
        this.trainers = trainers;
        this.storage = storage;
        this.audit = audit;
        this.verification = verification;
    }

    private Trainer own(User u) {
        if (u == null || u.getRole() != Role.FORMATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux experts partenaires");
        }
        return trainers.findByUser_Id(u.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Aucun profil expert n'est lié à ce compte"));
    }

    private static void requireAdmin(User u) {
        if (u == null || u.getRole() != Role.ADMINISTRATEUR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé à l'administration");
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> mine(User u) {
        return proofs.findByTrainerIdOrderByCreatedAtAsc(own(u).getId()).stream().map(this::view).toList();
    }

    @Transactional
    public Map<String, Object> add(User u, String kind, String label, String url, MultipartFile file) {
        Trainer t = own(u);
        String k = kind == null ? "" : kind.trim().toUpperCase(java.util.Locale.ROOT);
        if (!KINDS.containsKey(k)) throw bad("Type de justificatif inconnu.");
        String l = label == null ? "" : label.trim();
        if (l.length() < 3) throw bad("Décrivez le justificatif (ex. « Master GRH, Université Hassan II, 2015 »).");
        if (l.length() > 160) l = l.substring(0, 160);
        String link = url == null || url.isBlank() ? null : url.trim();
        if (link != null && !(link.startsWith("https://") || link.startsWith("http://")) ) throw bad("Le lien doit commencer par https://");
        if (link != null && link.length() > 500) throw bad("Lien trop long.");
        boolean hasFile = file != null && !file.isEmpty();
        if (link != null && VerificationService.DOCUMENT_ONLY_KINDS.contains(k)) {
            throw bad("« " + KINDS.get(k) + " » se dépose en fichier : un lien ne peut pas être vérifié.");
        }
        if ("LINKEDIN".equals(k) && link != null && !VerificationService.isLinkedInUrl(link)) {
            throw bad("Le lien doit pointer vers un profil LinkedIn (linkedin.com/in/…).");
        }
        if (!hasFile && !VerificationService.LINK_PROOF_KINDS.contains(k)) {
            throw bad("Ajoutez le document « " + KINDS.get(k) + " » : formats acceptés PDF, JPG, PNG (5 Mo maximum).");
        }
        if (!hasFile && link == null) throw bad("Le profil LinkedIn et le portfolio se justifient par un lien.");
        if (proofs.countByTrainerId(t.getId()) >= MAX_PROOFS) throw bad("Quinze justificatifs au maximum.");
        ExpertProof p = new ExpertProof();
        p.setTrainerId(t.getId());
        p.setKind(k);
        p.setLabel(l);
        p.setUrl(link);
        if (hasFile) {
            try {
                p.setStorageKey(storage.saveDocument("expertproofs", file.getBytes(),
                        Set.of(FileSignature.PDF, FileSignature.PNG, FileSignature.JPEG), MAX_BYTES, "Justificatif"));
            } catch (IllegalArgumentException e) {
                throw bad(e.getMessage() + ". Formats acceptés : PDF, JPG, PNG (5 Mo maximum).");
            } catch (java.io.IOException e) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Enregistrement du justificatif impossible.");
            }
            String name = file.getOriginalFilename() == null ? "justificatif" : file.getOriginalFilename();
            p.setFileName(name.length() > 200 ? name.substring(0, 200) : name);
            p.setFileSize((int) Math.min(Integer.MAX_VALUE, file.getSize()));
        }
        proofs.save(p);
        verification.recordExpertProof(u, k, l, p.getStorageKey(), p.getFileName(), p.getFileSize(), p.getUrl(), p.getCreatedAt());
        audit.ok("EXPERT_PROOF_ADDED", u, "TRAINER", t.getId(), k + " · " + l);
        return view(p);
    }

    @Transactional
    public void delete(User u, Long proofId) {
        Trainer t = own(u);
        ExpertProof p = proofs.findById(proofId).filter(x -> x.getTrainerId().equals(t.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Justificatif introuvable"));
        // Le miroir du centre de vérification décide d'abord : une preuve validée ou citée dans
        // l'historique interdit la suppression, et le fichier ne doit pas être effacé.
        if (!verification.removeExpertProof(u, p.getStorageKey(), p.getUrl())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ce justificatif a été validé ou examiné par l'équipe : il ne peut plus être supprimé.");
        }
        proofs.delete(p);
        if (p.getStorageKey() != null) storage.delete(p.getStorageKey());
        audit.ok("EXPERT_PROOF_REMOVED", u, "TRAINER", t.getId(), p.getKind() + " · " + p.getLabel());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> forAdmin(User admin, Long trainerId) {
        requireAdmin(admin);
        return proofs.findByTrainerIdOrderByCreatedAtAsc(trainerId).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public ExpertService.FileOut file(User viewer, Long proofId) {
        ExpertProof p = proofs.findById(proofId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Justificatif introuvable"));
        boolean admin = viewer != null && viewer.getRole() == Role.ADMINISTRATEUR;
        boolean own = viewer != null && viewer.getRole() == Role.FORMATEUR
                && trainers.findByUser_Id(viewer.getId()).map(t -> t.getId().equals(p.getTrainerId())).orElse(false);
        if (!(admin || own) || p.getStorageKey() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Justificatif introuvable");
        }
        Resource r = storage.load(p.getStorageKey());
        if (r == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fichier introuvable");
        return new ExpertService.FileOut(r, storage.mediaType(p.getStorageKey()), p.getFileName());
    }

    /** Nombre de justificatifs par expert (colonne de la liste d'administration). */
    @Transactional(readOnly = true)
    public Map<Long, Long> counts(List<Long> trainerIds) {
        Map<Long, Long> out = new LinkedHashMap<>();
        for (ExpertProof p : proofs.findByTrainerIdIn(trainerIds)) out.merge(p.getTrainerId(), 1L, Long::sum);
        return out;
    }

    private Map<String, Object> view(ExpertProof p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("kind", p.getKind());
        m.put("kindLabel", KINDS.getOrDefault(p.getKind(), p.getKind()));
        m.put("label", p.getLabel());
        m.put("url", p.getUrl());
        m.put("hasFile", p.getStorageKey() != null);
        m.put("fileName", p.getFileName());
        m.put("fileSize", p.getFileSize());
        m.put("createdAt", p.getCreatedAt() == null ? null : p.getCreatedAt().toString());
        return m;
    }

    private static ResponseStatusException bad(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }
}
