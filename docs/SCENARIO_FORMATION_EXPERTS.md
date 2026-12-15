# Scénario : formation avec des experts partenaires

Ce document décrit le parcours réel des packs de préparation avec des experts partenaires : inscription de l'expert, dépôt des justificatifs, vérification par l'équipe, affectation, planification commune, séance terminée, avis du candidat et paiement de l'expert. Tout est local, sans service payant. L'application n'envoie pas d'e-mail ; l'expert et le candidat échangent par e-mail une fois la demande acceptée.

## 1. En bref

- Un professionnel crée lui-même un compte de rôle expert depuis la page d'authentification (section « Devenir expert partenaire » de l'accueil). Il complète son profil : présentation, façons d'accompagner, domaines et packs.
- Il dépose ses justificatifs dans son espace : une pièce d'identité, un diplôme ou une certification, une référence ou un portfolio. Les prix des packs, eux, sont fixés par HireLink.
- L'équipe vérifie le dossier depuis l'administration : téléchargement des justificatifs, trois contrôles (identité, qualification, expérience), puis validation ou refus motivé. Un profil refusé reçoit le motif dans son espace.
- Les prix des packs sont fixes. Pour chaque séance terminée, l'expert reçoit 85 % du prix payé et la plateforme 15 %.
- Le candidat paie un pack, un expert habilité lui est attribué, l'expert accepte, puis le candidat réserve un créneau commun parmi les créneaux de l'expert.
- Une fois la séance terminée, le candidat donne une note de 1 à 5 étoiles avec un commentaire facultatif, une seule fois par séance. L'expert peut répondre publiquement ; l'administration peut masquer un avis.

## 2. Schéma du parcours

```mermaid
flowchart TD
    A[Creation du compte expert] --> B[Profil : presentation, domaines, packs]
    B --> C[Depot des justificatifs]
    C --> D{Dossier complet}
    D -->|Non| C
    D -->|Oui| E[En attente de verification]
    E -->|Refus motive| F[Profil non retenu]
    E -->|Validation : 3 controles| G[Profil publie sur ses packs]
    G --> H[Expert ajoute ses creneaux]
    I[Candidat paie un pack] --> J[Expert habilite attribue]
    J --> K{Expert accepte}
    K -->|Non| J
    K -->|Oui| L[Candidat indique ses disponibilites]
    H --> M[Creneaux communs]
    L --> M
    M --> N[Candidat reserve un creneau]
    N --> O[Seance reservee]
    O --> P[Expert marque la seance terminee]
    P --> Q[Gain a verser : 85 pour cent expert]
    P --> R[Le candidat note la seance]
    Q --> S[Gain verse par l equipe]
```

## 3. Étapes détaillées

1. **Inscription expert** (page d'authentification, rôle Expert)
   - Un compte est créé avec prénom, nom, téléphone, ville, mot de passe et acceptation des conditions.
   - À la première connexion, le profil expert demande une présentation, au moins une façon d'accompagner et au moins un domaine. Un domaine inconnu est refusé : rien n'est créé.
   - Les packs proposés découlent des domaines choisis.
2. **Dossier de justificatifs** (espace expert, onglet Profil)
   - Trois catégories obligatoires : **pièce d'identité** ; **diplôme ou certification** ; **référence ou portfolio**.
   - Chaque justificatif a un libellé de 3 à 160 caractères et un fichier PDF, JPG ou PNG de 5 Mo au plus, ou un lien commençant par `https://`. Quinze justificatifs au maximum.
   - Les fichiers sont stockés dans le dossier privé de l'application. Seul l'expert propriétaire et l'administration peuvent les télécharger.
3. **Vérification par l'équipe** (administration, Préparation et experts, liste des experts)
   - L'administration ouvre le dossier, télécharge les justificatifs, puis coche les trois contrôles : identité, qualification, expérience.
   - La validation est refusée par le serveur si un justificatif manque ou si un contrôle n'est pas coché : le profil reste en attente.
   - Validation : le profil passe à APPROVED et devient visible des candidats sur les packs choisis par l'expert. Refus : le profil passe à REJECTED avec un motif obligatoire, affiché dans l'espace de l'expert.
   - Les anciennes candidatures reçues par l'ancien formulaire public restent consultables et traitables dans l'onglet Candidatures experts.
4. **Espace expert** (un seul tableau de bord)
   - Demandes : accepter ou refuser, statut, part de l'expert, coordonnées du candidat après acceptation, bouton « Marquer comme terminée » une fois l'heure de la séance passée.
   - Planning : créneaux hebdomadaires, jours fermés, liste des créneaux réservés.
   - Avis : notes reçues, réponse publique possible à chaque avis.
   - Paiements : totaux à verser et versés, détail par séance.
   - Profil : présentation, domaines, façons d'accompagner, téléphone, lien, photo facultative, justificatifs, packs proposés (l'expert les choisit ; l'administration peut seulement l'en retirer). Aucun prix modifiable.
5. **Affectation**
   - L'administration n'attribue une réservation payée qu'à un expert habilité sur le pack, c'est-à-dire présent dans `trainer_packs`. Un pack ne peut être attribué qu'à un expert dont les domaines le couvrent : contrôle côté serveur.
   - L'expert est notifié et doit accepter. S'il refuse, la réservation revient à l'équipe pour une nouvelle affectation.
6. **Planification commune**
   - Le candidat indique ses disponibilités sur sa demande.
   - Le système croise ses disponibilités avec les créneaux libres de l'expert : les créneaux entièrement compris dans une disponibilité sont proposés en premier, les autres restent visibles.
   - Un créneau doit commencer au moins 12 heures à l'avance et être assez long pour la séance du pack.
   - La réservation d'un créneau est atomique : une mise à jour conditionnelle et une contrainte d'unicité empêchent deux réservations sur le même créneau.
   - La réservation passe à SCHEDULED et les deux parties sont notifiées.
   - Règle des 24 h : le candidat peut libérer ou changer son créneau jusqu'à 24 h avant la séance.
7. **Séance terminée, avis et gains**
   - L'expert marque la séance terminée après l'heure de début : la réservation passe à COMPLETED.
   - Le candidat peut alors noter la séance de 1 à 5 étoiles avec un commentaire de 1 000 caractères au plus, une seule fois. L'avis public est signé du prénom et de l'initiale du candidat.
   - L'expert peut répondre publiquement à un avis. L'administration peut masquer un avis ; un avis masqué ne compte plus dans la moyenne.
   - Une ligne de gain est créée une seule fois par réservation : prix payé au moment de la réservation, part expert 85 %, part plateforme 15 %, arrondi au centime, en MAD, statut DUE (« à verser »).
   - L'administration marque le gain versé avec une référence facultative : statut PAID, l'expert est notifié.

## 4. Machines à états

**Profil expert** : PENDING (en attente) → APPROVED (vérifié et publié) ou REJECTED (non retenu, motif obligatoire).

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
| `prep_packs` | existant | identifiants et prix ; code LINKEDIN renommé ENTRETIEN |
| `prep_reservations` | existant + colonne | `trainer_accepted_at` |
| `trainers` | existant + colonnes | e-mail, téléphone, présentation, lien, domaines, façons d'accompagner, photo, statut de vérification, publié |
| `users` | existant | compte de rôle FORMATEUR créé par l'inscription |
| `notifications` | existant | type `prep` pour chaque étape |
| `expert_proofs` | nouveau | justificatifs (identité, diplôme, certification, référence, portfolio), fichier privé ou lien |
| `trainer_packs` | nouveau | packs autorisés par expert |
| `expert_skills`, `expert_education`, `expert_interests` | nouveau | éléments détaillés du profil public |
| `expert_weekly_hours`, `expert_blocked_days` | nouveau | disponibilités récurrentes et jours fermés de l'expert |
| `expert_slots` | nouveau | créneaux de l'expert, réservation liée unique |
| `prep_availabilities` | nouveau | disponibilités du candidat par réservation |
| `prep_earnings` | nouveau | prix payé, part expert, part plateforme, statut, référence de versement |
| `expert_ratings` | nouveau | note de 1 à 5, commentaire, réponse de l'expert, masquage par l'administration |
| `expert_applications`, `expert_access_tokens` | héritées | anciennes candidatures et liens d'accès à usage unique |
| `prep_messages` | héritée, plus utilisée | messagerie retirée : les coordonnées sont échangées par e-mail après acceptation |

## 6. Packs

| Pack | Besoin couvert | Inclus | Prix TTC |
|---|---|---|---|
| CV ciblé pour chaque offre | CV filtré avant d'être lu | 3 séances de 45 min sur 2 semaines : diagnostic, réécriture ciblée pour l'offre visée, relecture finale et méthode d'adaptation | 299 MAD |
| Réussir ses entretiens | savoir répondre aux questions du poste | 3 séances de 60 min sur 3 semaines : méthode, pitch, document exclusif de questions rares, entretien blanc et débriefing | 249 MAD |
| Accompagnement complet | viser un premier poste | 5 séances sur 4 semaines, jusqu'à 3 offres visées : CV, entretiens, entretien blanc final et plan d'action | 549 MAD |

Les prix sont fixés par HireLink ; l'expert reçoit 85 % de chaque séance terminée. L'application ne promet aucune fonctionnalité absente du code.
