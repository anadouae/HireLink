# Acteurs, fonctionnalités et règles métier — HireLink

Document de référence des acteurs et règles, mis à jour le 30/11/2026 d'après le code actuel.  
L'ancienne mention « Version 4.0 / cahier v4 » ne décrit plus le produit. Formules et quotas : `docs/FORMULES_GRATUIT_PRO_2026-11-30.md` et `PlanSettings.java`.

## 1. Acteurs

### 1.1 Candidat
- Créer / maintenir profil (compétences, métiers, lieux, contrats, niveau).
- Importer un CV en PDF avec texte sélectionnable ou DOCX. Les compétences proposées ne sont enregistrées qu'après confirmation. Les images et PDF scannés ne sont pas acceptés.
- Consulter les offres. Le score de compatibilité, les « offres qui vous correspondent » et l'alerte (cloche + e-mail) pour une offre >= 60 % sont réservés au Pro candidat.
- Postuler via le parcours : Offre (lecture seule : contrat, ville, mode de travail, rémunération) -> CV -> Lettre -> Votre situation (disponibilité une seule fois ; prétentions seulement si le recruteur l'a demandé) -> Questions de cette offre, s'il y en a -> Envoi. Pas de choix du type de contrat, pas d'édition des compétences pendant la candidature, pas de mode de travail souhaité ni de case « déménager ».
- Suivre le kanban de candidatures (mêmes états que le recruteur).
- Voir SLA employeur, détails entretien (type, date, lieu), prep IA freemium.
- Suivre la réactivité des entreprises (« Réactif » / « Attentif », médiane mesurée sur les vraies réponses). *Score de fiabilité personnel et lien de parrainage : spécifiés, non implémentés.*
- Paramètres : notifications, crédits IA, formule Gratuit ou Pro.

### 1.2 Recruteur (organisation RH / entreprise — pas un cabinet juridique)
- Gérer fiche entreprise (ICE, vérification).
- Publier des offres avec compétences + **SLA de réponse**.
- Inbox prioritaire : file triée par délai de réponse restant, tuile « Réponses à risque » sur le dashboard. Le score persisté au dépôt est `applications.match_score`. La lecture recalcule un score actuel, qui reste vide si le candidat n'a aucune compétence confirmée.
- Pipeline par défaut : Reçues / Candidature reçue ; Présélection / En cours d'examen ; Shortlist / Présélectionnée ; Entretien / Entretien. Des étapes personnalisées peuvent être préparées à la création de l’offre (étape « Pipeline » de l’assistant) et complétées ensuite depuis le pipeline. La grille de notes manuelle n'est plus un parcours. Les anciennes notes restent en base.
- Organiser entretiens (ONSITE / VISIO) avec créneau et lien de visio ; PHONE et ASYNC restent lisibles (imports antérieurs) mais ne sont plus planifiables.
- Refus **uniquement** avec motif (anti-ghosting).
- Entreprise & équipe : badge de réactivité mesuré, rôles d’équipe (Créateur, Recruteur ; Accès limité seulement s’il existe déjà) et sièges (1 en Gratuit, 5 en HireLink Pro ; un espace déjà au-delà conserve ses membres). Seul le Créateur invite (Recruteur uniquement), change un rôle, met en pause ou transfère le rôle de créateur. Recruteurs par département : cases colorées, cadenas, consultation de toutes les offres, traitement limité au département (le Créateur et un recruteur sans département traitent tout). Crédits IA selon la formule. *Badge embarquable, onboarding checklist et canaux d’attraction : spécifiés, non implémentés.*
- Détecteur de formulation genrée à la rédaction d’offre ; grille d’entretien structurée (crédits).
- Dashboard « petites victoires » (`#wins-line`) + notification automatique quand un dossier dépasse son délai (`SlaMonitorService`, une alerte par dossier).
- Paramètres : formule Gratuit / HireLink Pro (souscription par le Créateur), notifications.
- Aide RH distincte de l’aide candidat.

### 1.3 Administrateur
- Superviser comptes, cabinets/entreprises, plans.
- Indicateurs de respect des délais.
- Conformité données personnelles.

### 1.4 Accès limité (rôle historique)
- Le rôle `HIRING_MANAGER` est affiché « Accès limité ». Il n'est plus proposé à l'invitation ni au changement de rôle ; les membres qui l'ont déjà le conservent. Ils restent hors de `canManageOffer` (pas de traitement des offres). La scorecard / grille d'entretien n'est plus un parcours proposé.

## 2. Fonctionnalités (socle Séance 1 + enrichissement marché)

| ID | Fonctionnalité | Acteurs | Priorité |
|----|----------------|---------|----------|
| F01 | Auth (OTP email, mot de passe + œil, Google démo) | Tous | Haute |
| F02 | Profil candidat + lecture de CV PDF/DOCX | Candidat | Haute |
| F03 | CRUD offres + SLA | Recruteur | Haute |
| F04 | Candidature multi-étapes (offre en lecture, CV, lettre, situation, questions de l’offre) | Candidat | Haute |
| F05 | Pipeline ATS bilatéral (kanban) | Recruteur, Candidat | Haute |
| F06 | Matching local (Jaccard / couverture skills) | Système | Haute |
| F07 | Motif de refus obligatoire | Recruteur | Haute |
| F08 | Inbox triée par délai restant + tuile « Réponses à risque » | Recruteur | Haute |
| F09 | Avancée sécurisée (checks + transitions verrouillées) | Recruteur | Haute |
| F10 | Organisation entretien typé (ONSITE / VISIO) | Recruteur | Haute |
| F11 | Assist IA freemium (pitch / prep entretien) | Candidat | Moyenne |
| F12 | Facturation (Essentiel→Performance, Accès→Premium) | Candidat, Recruteur | Moyenne |
| F13 | Paramètres + mode sombre | Tous | Moyenne |
| F14 | Aide in-app différenciée RH / candidat | Tous | Moyenne |
| F15 | Grille de notes manuelle — hors parcours. Les tables restent lisibles, les nouvelles écritures sont refusées. | Historique | — |
| F16 | Entretien typé (RH / technique / manager / cas / équipe / final) avec note, participants et accusé de réception — **un seul créneau par dossier** | Recruteur | Haute* |
| F17 | Checklist bloquante par étape (templates) | Recruteur | Haute* |
| F18 | Timeline immuable (ActivityLog append-only) | Système | Haute* |
| F19 | Rappel automatique 24 h avant l’entretien (`InterviewReminderService`) ; alerte quand un dossier dépasse son SLA (`SlaMonitorService`, une fois par dossier) | Système | Moyenne* |
| F20 | ~~Feedback 360 (NPS candidat)~~ — non implémenté | Candidat | — |
| F21 | Signal anti-doublon sur les **offres** (`FraudOfferScanService`). *Blacklist candidat : non implémentée* | Recruteur | Moyenne* |
| F22 | ~~Offre salariale + acceptation électronique~~ — hors parcours HireLink (`OFFER` / `HIRED` dépréciés, transitions bloquées) | Recruteur, Candidat | — |
| F23 | Ancien rôle d'organisation — absent des écrans et des nouvelles attributions. Les appartenances et affectations déjà enregistrées sont conservées, sans nouveau privilège. | Historique | — |
| F25 | Détecteur formulation genrée/excluante (locale) | Recruteur | Haute |
| F26 | Grille d’entretien structurée + crédits IA | Recruteur | Haute |
| F27 | Badge de réactivité mesuré (« Réactif » / « Attentif », médiane des premières réponses) | Recruteur, Candidat | Haute |
| F28 | ~~Parrainage + onboarding checklist org (PLG)~~ — non implémenté (aucune route, aucune table) | Candidat, Recruteur | — |
| F29 | Dashboard « petites victoires » (`#wins-line`) | Recruteur | Moyenne |

\* Modules du socle **HireLink ATS exhaustif** (`hirelink-ats/`) — process + preuves (au-delà d’un kanban).

## 3. Règles métier

| ID | Règle |
|----|-------|
| RM01 | Une seule candidature active par couple (candidat, offre). |
| RM02 | Statuts : SUBMITTED → SCREENING → SHORTLISTED → INTERVIEW (fin positive sur la plateforme). OFFER / HIRED sont dépréciés, conservés pour les données existantes, sans nouvelle transition. |
| RM03 | Passage REJECTED : motif obligatoire (non vide). |
| RM04 | Offre publiée : `response_sla_days` ≥ 1. |
| RM05 | Matching **local** — aucune API IA payante pour le livrable académique. |
| RM06 | Seul le propriétaire de l’offre (ou admin) avance / refuse. |
| RM07 | Avancée d’étape : vérifications identité + CV lu + SLA (API). |
| RM08 | Passage INTERVIEW : type + date/heure obligatoires. |
| RM09 | Avancer un dossier exige la checklist. Le veto d'une ancienne grille de notes ne bloque plus rien : cette grille n'est plus un parcours. |
| RM10 | Timeline append-only : pas d’update/delete des ActivityLog. |
| RM11 | Blacklist soft : signal historique, jamais bloquant auto. |
| RM12 | Loi 09-08 / CNDP : consentement, minimisation, export, rétention. |
| RM13 | SGBD projet pedagogical principal : **MySQL** (HireLink app). Module ATS référence : PostgreSQL configurable. |

## 4. Pipeline (états — application HireLink)

```
SUBMITTED → SCREENING → SHORTLISTED → INTERVIEW → OFFER → ACCEPTED
                                              ↘ REJECTED
                         (à tout moment)      → WITHDRAWN (candidat)
```

## 5. Pipeline exhaustif (référence ATS historique — non implémenté comme tel)

```
SCREEN → ENTRETIEN_RH → ENTRETIEN_METIER → ENTRETIEN_DIRIGEANT → OFFRE → DECISION
```

Chaque transition exige la checklist ; l'entretien se planifie avec un créneau réel ; chaque action est tracée dans la timeline. HireLink s'arrête à la convocation.
