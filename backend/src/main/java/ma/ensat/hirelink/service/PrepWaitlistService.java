package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.PrepWaitlist;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.PrepWaitlistRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Liste d'attente « me prévenir » : file d'attente FIFO par pack (et par expert quand il est visé).
 * Chaque événement libère une place ou un créneau : le premier inscrit de la file est prévenu,
 * une seule fois par inscription, puis sort de la file.
 */
@Service
public class PrepWaitlistService {

    /** Un candidat ne suit pas un nombre illimité de packs. */
    public static final int MAX_WAITING = 5;

    private final PrepWaitlistRepository waitlist;
    private final NotificationService notifications;
    private final AuditService audit;

    public PrepWaitlistService(PrepWaitlistRepository waitlist, NotificationService notifications, AuditService audit) {
        this.waitlist = waitlist;
        this.notifications = notifications;
        this.audit = audit;
    }

    /** Inscription idempotente : réinscrire après un avis de place réarme la même ligne. */
    @Transactional
    public PrepWaitlist subscribe(User candidate, ma.ensat.hirelink.model.PrepPack pack, Trainer trainer) {
        Optional<PrepWaitlist> existing = trainer == null
                ? waitlist.findFirstByCandidateIdAndPackIdAndTrainerIsNullOrderByCreatedAtDesc(candidate.getId(), pack.getId())
                : waitlist.findFirstByCandidateIdAndPackIdAndTrainerIdOrderByCreatedAtDesc(candidate.getId(), pack.getId(), trainer.getId());
        PrepWaitlist w = existing.orElseGet(PrepWaitlist::new);
        if (existing.isEmpty() && waitlist.countByCandidateIdAndStatus(candidate.getId(), PrepWaitlist.WAITING) >= MAX_WAITING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Vous suivez déjà " + MAX_WAITING + " packs : retirez une alerte avant d'en ajouter une.");
        }
        w.setCandidate(candidate);
        w.setPack(pack);
        w.setTrainer(trainer);
        w.setStatus(PrepWaitlist.WAITING);
        w.setNotifiedAt(null);
        return waitlist.save(w);
    }

    @Transactional
    public void unsubscribe(Long id, Long candidateId) {
        PrepWaitlist w = waitlist.findByIdAndCandidateId(id, candidateId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Alerte introuvable"));
        waitlist.delete(w);
    }

    @Transactional(readOnly = true)
    public List<PrepWaitlist> mine(Long candidateId) {
        return waitlist.findMineFetched(candidateId);
    }

    /** Rang dans la file (1 = premier servi), parmi les inscriptions encore en attente du même couple pack + expert. */
    @Transactional(readOnly = true)
    public long position(PrepWaitlist w) {
        long before = w.getTrainer() == null
                ? waitlist.countByPackIdAndTrainerIsNullAndStatusAndCreatedAtBefore(
                        w.getPack().getId(), PrepWaitlist.WAITING, w.getCreatedAt())
                : waitlist.countByPackIdAndTrainerIdAndStatusAndCreatedAtBefore(
                        w.getPack().getId(), w.getTrainer().getId(), PrepWaitlist.WAITING, w.getCreatedAt());
        return before + 1;
    }

    /** Une place d'accompagnement s'est libérée chez {@code trainerId} pour {@code packId}. */
    @Transactional
    public int notifySeatFreed(Long packId, Long trainerId) {
        Optional<PrepWaitlist> first = trainerId == null ? Optional.empty()
                : waitlist.findFirstByPackIdAndTrainerIdAndStatusOrderByCreatedAtAsc(packId, trainerId, PrepWaitlist.WAITING);
        if (first.isEmpty()) {
            first = waitlist.findFirstByPackIdAndTrainerIsNullAndStatusOrderByCreatedAtAsc(packId, PrepWaitlist.WAITING);
        }
        if (first.isEmpty()) return 0;
        PrepWaitlist w = first.get();
        String who = w.getTrainer() == null ? "" : " avec " + w.getTrainer().getFullName();
        return notify(w, "Une place s'est libérée",
                "Une place d'accompagnement s'est libérée pour le pack « " + w.getPack().getLabel() + " »" + who + ".",
                "Réservez depuis la page Préparation professionnelle : la place n'est pas retenue pour vous.");
    }

    /**
     * De nouveaux créneaux sont ouverts par l'expert {@code trainerId} (ouverts à un pack précis, ou à tous ses packs).
     */
    @Transactional
    public int notifyNewAvailability(Long trainerId, Long packId) {
        Optional<PrepWaitlist> first = packId == null
                ? waitlist.findFirstByTrainerIdAndStatusOrderByCreatedAtAsc(trainerId, PrepWaitlist.WAITING)
                : waitlist.findFirstByPackIdAndTrainerIdAndStatusOrderByCreatedAtAsc(packId, trainerId, PrepWaitlist.WAITING);
        if (first.isEmpty() && packId != null) {
            first = waitlist.findFirstByPackIdAndTrainerIsNullAndStatusOrderByCreatedAtAsc(packId, PrepWaitlist.WAITING);
        }
        if (first.isEmpty() && packId != null) {
            first = waitlist.findFirstByPackIdAndStatusOrderByCreatedAtAsc(packId, PrepWaitlist.WAITING);
        }
        if (first.isEmpty()) return 0;
        PrepWaitlist w = first.get();
        String who = w.getTrainer() == null ? "" : " avec " + w.getTrainer().getFullName();
        return notify(w, "De nouveaux créneaux sont ouverts",
                "L'expert a ouvert de nouvelles disponibilités pour le pack « " + w.getPack().getLabel() + " »" + who + ".",
                "Réservez depuis la page Préparation professionnelle : le créneau n'est pas retenu pour vous.");
    }

    private int notify(PrepWaitlist w, String title, String line1, String line2) {
        w.setStatus(PrepWaitlist.NOTIFIED);
        w.setNotifiedAt(Instant.now());
        waitlist.save(w);
        notifications.pushAndMail("prep", w.getCandidate().getId(), title, line1 + " " + line2, "PREP_WAITLIST",
                MailService.Kind.APPLICATION, title,
                EmailTemplates.Email.of(title, line1, line2), null);
        audit.ok("PREP_WAITLIST_NOTIFIED", null, "PREP_WAITLIST", w.getId(), w.getPack().getCode());
        return 1;
    }
}
