package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.ExpertRating;
import ma.ensat.hirelink.model.PrepReservation;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ExpertRatingRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Avis des candidats sur les experts : une note de 1 à 5 et un commentaire facultatif, une seule fois par séance
 * terminée. L'administration peut masquer un avis ; un avis masqué ne compte plus dans la moyenne.
 */
@Service
public class ExpertRatingService {

    private final ExpertRatingRepository ratings;
    private final PrepReservationRepository reservations;
    private final TrainerRepository trainers;
    private final NotificationService notifications;
    private final AuditService audit;

    public ExpertRatingService(ExpertRatingRepository ratings, PrepReservationRepository reservations,
                               TrainerRepository trainers, NotificationService notifications, AuditService audit) {
        this.ratings = ratings;
        this.reservations = reservations;
        this.trainers = trainers;
        this.notifications = notifications;
        this.audit = audit;
    }

    public record Summary(double average, int count) {}

    @Transactional
    public Map<String, Object> rate(User candidate, Long reservationId, Object starsRaw, Object commentRaw) {
        if (candidate == null || candidate.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        PrepReservation r = reservations.findByIdAndCandidateId(reservationId, candidate.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Réservation introuvable"));
        if (!"COMPLETED".equals(r.getStatus()) || r.getTrainer() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Vous pourrez donner votre avis une fois la séance terminée.");
        }
        if (ratings.findByReservationId(r.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Vous avez déjà donné votre avis sur cette séance.");
        }
        int stars;
        try {
            stars = starsRaw instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(starsRaw).trim());
        } catch (NumberFormatException e) {
            stars = 0;
        }
        if (stars < 1 || stars > 5) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choisissez une note de 1 à 5.");
        String comment = commentRaw == null ? "" : String.valueOf(commentRaw).trim();
        if (comment.length() > 1000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Votre commentaire dépasse 1 000 caractères.");
        ExpertRating e = new ExpertRating();
        e.setReservationId(r.getId());
        e.setTrainerId(r.getTrainer().getId());
        e.setCandidateUserId(candidate.getId());
        e.setStars(stars);
        e.setComment(comment.isEmpty() ? null : comment);
        ratings.save(e);
        audit.ok("EXPERT_RATED", candidate, "PREP_RESERVATION", r.getId(), stars + "/5");
        User expert = r.getTrainer().getUser();
        if (expert != null) {
            notifications.push("prep", expert.getId(), "Nouvel avis",
                    "Un candidat a noté votre séance « " + r.getPack().getLabel() + " » : " + stars + "/5.", "INFO");
        }
        return map(e, false);
    }

    /** Note donnée par le candidat pour chaque réservation (clé : id de réservation). */
    @Transactional(readOnly = true)
    public Map<Long, Integer> starsByReservation(Collection<Long> reservationIds) {
        Map<Long, Integer> out = new HashMap<>();
        if (reservationIds == null || reservationIds.isEmpty()) return out;
        ratings.findByReservationIdIn(reservationIds).forEach(e -> out.put(e.getReservationId(), e.getStars()));
        return out;
    }

    /** Moyenne des avis visibles, arrondie au dixième. */
    @Transactional(readOnly = true)
    public Map<Long, Summary> summaries(Collection<Long> trainerIds) {
        Map<Long, Summary> out = new HashMap<>();
        if (trainerIds == null || trainerIds.isEmpty()) return out;
        Map<Long, int[]> acc = new HashMap<>();
        for (ExpertRating e : ratings.findByTrainerIdInAndHiddenFalse(trainerIds)) {
            int[] a = acc.computeIfAbsent(e.getTrainerId(), k -> new int[2]);
            a[0] += e.getStars();
            a[1] += 1;
        }
        acc.forEach((id, a) -> out.put(id, new Summary(Math.round(10.0 * a[0] / a[1]) / 10.0, a[1])));
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> forTrainer(Trainer t) {
        List<ExpertRating> visible = ratings.findByTrainerIdOrderByCreatedAtDesc(t.getId()).stream()
                .filter(e -> !e.isHidden()).toList();
        Map<String, Object> out = header(visible);
        out.put("items", visible.stream().map(e -> map(e, false)).toList());
        return out;
    }

    /**
     * Avis publics d'un expert : moyenne, nombre, répartition de 5 à 1 étoile et derniers commentaires visibles,
     * signés du prénom et de l'initiale du candidat (ou « Candidat »).
     */
    @Transactional(readOnly = true)
    public Map<String, Object> publicReviews(Long trainerId, int limit) {
        List<ExpertRating> visible = ratings.findByTrainerIdOrderByCreatedAtDesc(trainerId).stream()
                .filter(e -> !e.isHidden()).toList();
        Map<String, Object> out = header(visible);
        List<Map<String, Object>> items = new ArrayList<>();
        for (ExpertRating e : visible) {
            if (e.getComment() == null || e.getComment().isBlank()) continue;
            if (items.size() >= limit) break;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.getId());
            m.put("stars", e.getStars());
            m.put("comment", e.getComment());
            m.put("createdAt", e.getCreatedAt());
            m.put("author", "Candidat");
            reservations.findById(e.getReservationId()).ifPresent(r -> {
                m.put("packLabel", r.getPack().getLabel());
                m.put("author", author(r.getCandidate() == null ? null : r.getCandidate().getFullName()));
            });
            m.put("expertReply", e.getExpertReply());
            m.put("repliedAt", e.getRepliedAt());
            items.add(m);
        }
        out.put("items", items);
        return out;
    }

    /** Réponse publique de l'expert à un avis (modifiable ; vide = retirée). */
    @Transactional
    public Map<String, Object> reply(Trainer t, Long ratingId, Object textRaw) {
        ExpertRating e = ratings.findById(ratingId).filter(x -> x.getTrainerId().equals(t.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Avis introuvable"));
        String text = textRaw == null ? "" : String.valueOf(textRaw).trim();
        if (text.length() > 1000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Votre réponse dépasse 1 000 caractères.");
        e.setExpertReply(text.isEmpty() ? null : text);
        e.setRepliedAt(text.isEmpty() ? null : java.time.Instant.now());
        ratings.save(e);
        // t peut venir d'une transaction déjà fermée : on relit l'expert dans la transaction courante
        // pour initialiser son utilisateur avant le journal d'audit.
        Trainer managed = trainers.findById(t.getId()).orElseThrow();
        audit.ok("EXPERT_RATING_REPLY", managed.getUser(), "EXPERT_RATING", e.getId(), null);
        return map(e, false);
    }

    /** « Prénom I. » à partir du nom complet ; « Candidat » sinon. */
    static String author(String fullName) {
        if (fullName == null || fullName.isBlank()) return "Candidat";
        String[] p = fullName.trim().split("\\s+");
        String first = p[0].substring(0, 1).toUpperCase(Locale.ROOT) + p[0].substring(1).toLowerCase(Locale.ROOT);
        return p.length > 1 ? first + " " + p[p.length - 1].substring(0, 1).toUpperCase(Locale.ROOT) + "." : first;
    }

    private static Map<String, Object> header(List<ExpertRating> visible) {
        int[] breakdown = new int[6];
        int sum = 0;
        for (ExpertRating e : visible) {
            breakdown[e.getStars()]++;
            sum += e.getStars();
        }
        Map<String, Integer> dist = new LinkedHashMap<>();
        for (int s = 5; s >= 1; s--) dist.put(String.valueOf(s), breakdown[s]);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("average", visible.isEmpty() ? null : Math.round(10.0 * sum / visible.size()) / 10.0);
        out.put("count", visible.size());
        out.put("breakdown", dist);
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listAdmin() {
        Map<Long, String> names = new HashMap<>();
        trainers.findAll().forEach(t -> names.put(t.getId(), t.getFullName()));
        return ratings.findAllByOrderByCreatedAtDesc().stream().map(e -> {
            Map<String, Object> m = map(e, true);
            m.put("trainerName", names.get(e.getTrainerId()));
            return m;
        }).toList();
    }

    @Transactional
    public Map<String, Object> setHidden(User admin, Long id, boolean hidden) {
        ExpertRating e = ratings.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Avis introuvable"));
        e.setHidden(hidden);
        ratings.save(e);
        audit.ok(hidden ? "EXPERT_RATING_HIDDEN" : "EXPERT_RATING_SHOWN", admin, "EXPERT_RATING", e.getId(), null);
        return map(e, true);
    }

    private Map<String, Object> map(ExpertRating e, boolean admin) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("reservationId", e.getReservationId());
        m.put("trainerId", e.getTrainerId());
        m.put("stars", e.getStars());
        m.put("comment", e.getComment());
        m.put("createdAt", e.getCreatedAt());
        reservations.findById(e.getReservationId()).ifPresent(r -> {
            m.put("packLabel", r.getPack().getLabel());
            if (admin) m.put("candidateName", r.getCandidate().getFullName());
        });
        m.put("expertReply", e.getExpertReply());
        m.put("repliedAt", e.getRepliedAt());
        if (admin) m.put("hidden", e.isHidden());
        return m;
    }
}
