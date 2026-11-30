# Scénario : formation avec des experts partenaires

Ce document décrit le parcours complet des packs de préparation avec des experts partenaires : candidature de l'expert, validation, lien d'accès, affectation, planification commune, messagerie, séance terminée et paiement de l'expert. Tout est local, sans service payant et sans envoi d'e-mail par l'application.

## 1. En bref

- Un professionnel candidate depuis l'accueil avec un justificatif. Aucun compte n'est créé à ce stade.
- L'équipe HireLink étudie la candidature. La validation crée le compte expert, publie son profil sur les packs de ses domaines et produit un lien d'accès personnel, sans mot de passe, valable 7 jours et utilisable une fois. Ce lien est transmis à la main par e-mail ou WhatsApp.
- Les prix des packs sont fixes. Pour chaque séance terminée, l'expert reçoit 85 % du prix payé et la plateforme 15 %.
- Le candidat paie un pack, un expert habilité lui est attribué, l'expert accepte, puis le candidat réserve un créneau commun parmi les créneaux de l'expert.
- La messagerie de la réservation sert aux échanges et au retour écrit de l'expert. Le contact hors application reste possible une fois la demande acceptée.

## 2. Schéma du parcours

```mermaid
flowchart TD
    A[Formulaire expert sur l accueil] --> B[Candidature a etudier]
    B -->|Refus| R[Candidature refusee]
    B -->|Validation| C[Compte expert et profil publie]
    C --> D[Lien d acces transmis a l expert]
    D --> E[Espace expert ouvert]
    E --> F[Expert ajoute ses creneaux]
    G[Candidat paie un pack] --> H[Expert habilite attribue]
    H --> I{Expert accepte}
    I -->|Non| H
    I -->|Oui| J[Candidat indique ses disponibilites]
    F --> K[Creneaux communs]
    J --> K
    K --> L[Candidat reserve un creneau]
    L --> M[Seance reservee et messagerie]
    M --> N[Expert marque la seance terminee]
    N --> O[Gain a verser 85 pour cent expert]
    O --> P[Gain verse par l equipe]
```

## 3. Étapes détaillées

1. **Candidature expert** (page d'accueil, section « Devenir expert partenaire »)
   - Champs : nom, e-mail, téléphone facultatif, lien de profil facultatif, domaines (au moins un), façons d'accompagner (au moins une), présentation de 40 à 1 500 caractères, justificatif PDF, JPG ou PNG de 5 Mo au plus, consentement.
   - Pas de champ prix.
   - Protections : 3 envois par heure et par adresse IP, 2 par jour et par e-mail, champ piège invisible, contrôle du type réel du fichier. Une candidature en double reçoit la même réponse neutre.
   - Le justificatif est stocké dans le dossier privé des fichiers, comme les CV. Seule l'administration peut le télécharger.
2. **Étude par l'équipe** (administration, Préparation et experts, onglet Candidatures experts)
   - Lecture du dossier et téléchargement du justificatif.
   - Refus avec note interne : la candidature passe à REJECTED.
   - Validation avec note interne : création d'un compte de rôle FORMATEUR sans mot de passe, création ou mise à jour de la fiche expert publiée, attribution des packs de ses domaines, génération du lien d'accès.
3. **Lien d'accès**
   - Format : `/expert-acces.html#t=…`. Le jeton est dans le fragment de l'adresse, il n'apparaît donc ni dans les journaux du serveur ni dans l'en-tête Referer.
   - Stocké uniquement sous forme d'empreinte SHA-256, valable 7 jours, utilisable une fois. Un nouveau lien annule les précédents.
   - L'administration copie le lien ou prépare un e-mail ou un message WhatsApp pré-rempli ; l'envoi reste manuel.
   - À l'ouverture, une session normale est créée et l'expert arrive sur son espace. Pour un nouvel accès, l'équipe génère un nouveau lien depuis la liste des experts.
4. **Espace expert** (un seul tableau de bord, sélecteur de pack en haut)
   - Demandes : accepter ou refuser, statut, part de l'expert, contact du candidat après acceptation, bouton « Marquer comme terminée » une fois l'heure de la séance passée.
   - Planning : ajout de créneaux (date, début, fin, heure du Maroc), suppression des créneaux libres, liste des créneaux réservés.
   - Messagerie : un fil par candidat accepté, actualisé toutes les 15 secondes.
   - Paiements : totaux à verser et versés, détail par séance.
   - Profil : présentation, domaines, façons d'accompagner, téléphone, lien, photo facultative. Aucun prix modifiable.
5. **Affectation**
   - L'administration n'attribue une réservation payée qu'à un expert habilité sur le pack, c'est-à-dire présent dans `trainer_packs`. Un pack ne peut être attribué qu'à un expert dont les domaines le couvrent : contrôle côté serveur.
   - L'expert est notifié et doit accepter. S'il refuse, la réservation revient à l'équipe pour une nouvelle affectation.
6. **Planification commune**
   - Le candidat indique ses disponibilités sur sa demande.
   - Le système croise ses disponibilités avec les créneaux libres de l'expert : les créneaux entièrement compris dans une disponibilité sont proposés en premier, les autres restent visibles.
   - La réservation d'un créneau est atomique : une mise à jour conditionnelle et une contrainte d'unicité empêchent deux réservations sur le même créneau.
   - La réservation passe à SCHEDULED et les deux parties sont notifiées.
   - Règle des 24 h : le candidat peut libérer ou changer son créneau jusqu'à 24 h avant la séance.
7. **Séance terminée et gains**
   - L'expert marque la séance terminée après l'heure de début : la réservation passe à COMPLETED.
   - Une ligne de gain est créée une seule fois par réservation : prix payé au moment de la réservation, part expert 85 %, part plateforme 15 %, arrondi au centime, en MAD, statut DUE (« à verser »).
   - L'administration marque le gain versé avec une référence facultative : statut PAID, l'expert est notifié.

## 4. Machines à états

**Candidature expert** : PENDING → APPROVED ou REJECTED.

**Lien d'accès** : ouvert → utilisé, expiré après 7 jours, ou annulé par un nouveau lien.

**Réservation de pack**

| De | Vers | Déclencheur |
|---|---|---|
| PENDING / UNPAID | CONFIRMED / PAID | paiement du candidat |
| PAID | expert attribué, en attente d'acceptation | affectation par l'équipe |
| attribué | accepté ou retour sans expert | décision de l'expert |
| CONFIRMED accepté | SCHEDULED | réservation d'un créneau commun |
| SCHEDULED | CONFIRMED | créneau libéré plus de 24 h avant, ou changement d'expert |
| SCHEDULED | COMPLETED | séance indiquée terminée par l'expert |
| tout état ouvert | CANCELLED | annulation : le créneau est libéré |

**Gain expert** : DUE (« à verser ») → PAID (« versé »).

## 5. Modèle de données

| Élément | Statut | Contenu |
|---|---|---|
| `prep_packs` | existant, textes revus en V034 | mêmes identifiants et mêmes prix ; code LINKEDIN renommé ENTRETIEN |
| `prep_reservations` | existant + colonne | `trainer_accepted_at` |
| `trainers` | existant + colonnes | e-mail, téléphone, présentation, lien, domaines, façons d'accompagner, photo, publié |
| `users` | existant | compte de rôle FORMATEUR créé à la validation |
| `notifications` | existant | type `prep` pour chaque étape |
| `expert_applications` | nouveau | candidatures, justificatif privé, décision et note |
| `trainer_packs` | nouveau | packs autorisés par expert |
| `expert_access_tokens` | nouveau | empreinte du lien, expiration, utilisation, annulation |
| `expert_slots` | nouveau | créneaux de l'expert, réservation liée unique |
| `prep_availabilities` | nouveau | disponibilités du candidat par réservation |
| `prep_messages` | nouveau | messagerie de la réservation |
| `prep_earnings` | nouveau | prix payé, part expert, part plateforme, statut, référence de versement |
| pièces jointes, avis, remboursements | plus tard | non promis dans les textes actuels |

Migration : `database/migrations/V034__experts_partners_scheduling_messages_earnings.sql`, appliquée à la main avec le client MySQL après sauvegarde.

## 6. Packs

| Pack | Besoin couvert | Inclus | Prix TTC |
|---|---|---|---|
| CV lisible par les logiciels de tri | CV filtré avant d'être lu | séance sur un créneau commun, revue du CV face à une offre visée, corrections expliquées, retour écrit dans la messagerie | 299 MAD |
| Préparer ses entretiens | savoir répondre aux questions fréquentes | séance sur un créneau commun, questions fréquentes une à une, méthode de réponse avec exemples, questions à poser, retour écrit | 249 MAD |
| Pack premier emploi | viser un premier poste | séance complète, revue du CV, préparation aux questions, entretien blanc, retour écrit sur points forts et axes de travail | 549 MAD |

## 7. Tranches suivantes

- Pièces jointes dans la messagerie, avec stockage privé et analyse du type de fichier.
- Remboursement et annulation par le candidat après paiement, avec règle des 24 h.
- Avis des candidats sur les experts.
- Rappels automatiques avant la séance.
- Export des gains à verser pour la comptabilité.
