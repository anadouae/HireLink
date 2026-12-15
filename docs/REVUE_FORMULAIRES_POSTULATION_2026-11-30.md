# Revue des formulaires de postulation HireLink

**Date :** 30 novembre 2026, vers 23:50 (heure de Casablanca, Africa/Casablanca)  
**Nature :** revue uniquement. Aucun fichier source n’a été modifié. Le backend n’a pas été relancé. La suite Maven n’a pas été exécutée. L’interface en cours d’exécution n’a pas été ouverte : les libellés ci-dessous sont ceux des fichiers JS/HTML, cités tels quels.  
**Périmètre lu :** PC de EL, dépôt `C:\Users\daurinia\Desktop\HireLink`, fichiers datés du 30 novembre 2026 entre 23:38 et 23:39 (heure de Casablanca), plus les fichiers liés nécessaires au rapprochement (profil candidat, cartes d’offre, éditeur de pipeline, services Java).

**Fichiers principaux (horodatage sur le PC) :**

| Fichier | Dernière écriture (heure de Casablanca) |
|---|---|
| `frontend/js/apply-wizard.js` | 30 nov. 2026, 23:38:16 |
| `frontend/js/apply-profile-gate.js` | 30 nov. 2026, 23:38:17 |
| `frontend/js/offer-wizard.js` | 30 nov. 2026, 23:38:17 |
| `frontend/js/candidate-applications.js` | 30 nov. 2026, 23:38:17 |
| `frontend/app/candidate.html` (hôte du parcours candidat) | 30 nov. 2026, 23:38:47 |
| `frontend/app/candidate-applications.html` | 30 nov. 2026, 23:38:55 |
| `frontend/app/recruiter-offers.html` (hôte de l’assistant d’offre) | 30 nov. 2026, 23:38:55 |
| `frontend/js/recruiter-pipeline.js` | 30 nov. 2026, 23:39:00 |
| `frontend/app/recruiter-pipeline.html` | 30 nov. 2026, 23:39:13 |

**Lecture complémentaire (non modifiée) :** `frontend/js/offer-card.js` (libellés `LABELS`), `frontend/js/pipeline-stage-editor.js`, `frontend/app/candidate-profile.html`, `backend/src/main/java/ma/ensat/hirelink/service/ApplicationService.java` (`cleanDetails`), `backend/src/main/java/ma/ensat/hirelink/service/OfferApplicationQuestionService.java`, `backend/src/main/java/ma/ensat/hirelink/model/JobOffer.java` (défaut `askSalaryExpectation`).

**Comment lire ce rapport.** La partie **A** décrit uniquement ce que les fichiers contiennent aujourd’hui, avec le libellé exact à l’écran, l’étape, le caractère obligatoire ou facultatif, et le fichier + la ligne. La partie **B** isole les modifications déjà visibles dans ces fichiers (travaux en cours déjà présents dans le code). La partie **C** liste les anomalies et une correction proposée pour chaque point, **sans les implémenter**. Un travail uniquement prévu, mais absent du code, n’est jamais traité comme fait.

Aucun mot de passe n’est reproduit ici.

---

## Synthèse

Le parcours candidat actuel, tel qu’il est dans les fichiers, est : éventuellement un **portail de profil** (formation + disponibilité, qui enregistre sur `/me`), puis l’assistant **Postuler sur HireLink** : **Offre** (lecture) → **CV** → **Lettre** → **Votre situation** → **Questions** (seulement si l’offre en a) → **Envoi**.

Plusieurs demandes déjà formulées sont **déjà dans le code** (partie B) : plus de choix du voir le fichier d'identifiants local (non versionné, non servi par l'application) de contrat, plus de champs « mode de travail souhaité » ni « déménager » dans le formulaire de candidature, disponibilité non redemandée si le profil a une valeur reconnue, compétences plus éditables pendant la candidature, questions personnalisées par offre, interrupteur **« Demander ses prétentions au candidat »**, et le serveur retire le montant si l’interrupteur est coupé.

Il reste toutefois des libellés corrompus (caractères `U+FFFD` dans l’étape CV, point d’interrogation à la place d’une coche ou d’une flèche dans le portail), des décalages de vocabulaire entre le profil, le portail et l’assistant (disponibilité surtout), des champs encore stockés ou affichés d’un seul côté (source, lettre, formation), un écart d’origine du CV bibliothèque côté recruteur, et des restes de l’ancien formulaire (constante `MODES`, brouillons locaux).

---

## A. Ce que les fichiers contiennent aujourd’hui

### A1. Portail de profil avant candidature — `apply-profile-gate.js`

Hôte : `frontend/app/candidate.html` (le formulaire n’est pas dans le HTML : il est construit par le script). Le portail ne s’ouvre que si le profil est incomplet : école, niveau d’expérience, domaine de formation et année d’obtention manquants, ou disponibilité vide (`needsGate`, l. 29–31). Sinon, il enchaîne directement sur `HireLinkApply.start`.

Les deux « étapes » métier s’appellent en interne `formation` et `availability`. Il n’y a pas de pastilles nommées à l’écran, seulement une barre de progression. Boutons communs : **« Annuler »** (l. 307), **« Précédent »** (l. 309, à partir de la formation ou de la disponibilité), **« Fermer »** (`aria-label`, l. 291). Le bouton principal est écrit `esc(primary) + " ?"` (l. 310–312) : le texte visible est donc **« Continuer ? »** ou **« Valider ? »**, avec un point d’interrogation littéral (U+003F).

Mention d’offre, sur chaque écran (l. 197–203) : **« Offre : »** + titre, et le cas échéant **« · Contrat de l'offre : »** + voir le fichier d'identifiants local (non versionné, non servi par l'application) de contrat + **« (déjà pris en compte) »**. Le voir le fichier d'identifiants local (non versionné, non servi par l'application) de contrat n’est pas un champ saisissable.

#### Écran d’accueil (pas un formulaire de saisie)

- Titre : **« Complétez votre profil »** (l. 190)
- Sous-titre : **« Pour postuler à cette offre, nous avons besoin de quelques informations supplémentaires sur votre profil. »** (l. 191–192)
- Ligne de contrôle 1 : **« Formation et expérience »** — aide : **« École, domaine, année et niveau d'expérience »** (l. 214)
- Ligne de contrôle 2 : **« Votre disponibilité »** — aide : **« Date de démarrage souhaitée »** (l. 221)
- Phrase de pied : **« Cela ne vous prendra que quelques minutes ! »** (l. 227), précédée d’une icône
- Si la ligne est déjà complète, un caractère **« ? »** (point d’interrogation ASCII, l. 215 et 222) s’affiche dans le pastille verte (`.mark`, couleur blanche, l. 75)
- Bouton principal : **« Continuer ? »**

#### Étape « Votre formation et votre expérience »

- Titre : **« Votre formation et votre expérience »** (l. 229)
- Sous-titre : **« Votre niveau d'expérience sert au calcul de compatibilité ; le reste décrit votre dernière formation. »** (l. 230–231)
- Tous les champs ci-dessous sont **obligatoires** (message d’erreur l. 375 : **« Renseignez l'école, le niveau, le domaine et l'année. »**)
- **« 1. Nom de l'école »** — `input`, placeholder **« Recherchez votre école »** (l. 247)
- **« 2. Votre niveau d'expérience »** — `select`, option vide **« — »**, puis **« Stagiaire »**, **« Junior »**, **« Confirmé »**, **« Senior »**, **« Lead »**, **« Manager »** (l. 236–250). Si le profil a une autre valeur, elle est ajoutée telle quelle.
- **« 3. Votre domaine de formation »** — `input`, placeholder **« Choisissez un domaine de formation »** (l. 253)
- **« 4. Année d'obtention (ou prévue) »** — `input type="number"`, min 1950, max 2100, placeholder **« Ex. 2026 »** (l. 256). Erreur si hors plage : **« Indiquez une année entre 1950 et 2100. »** (l. 380)
- Bouton principal : **« Valider ? »** (primary = **« Valider »**, l. 232, plus le « ? » du pied)
- Enregistrement : `PATCH /me` avec `school`, `experienceLevel`, `educationDomain`, `graduationYear` (l. 385–390)

#### Étape « Votre disponibilité »

- Titre : **« Votre disponibilité »** (l. 261)
- Sous-titre : **« Indiquez à partir de quand vous pouvez commencer »**, éventuellement suivi de **« pour ce »** + voir le fichier d'identifiants local (non versionné, non servi par l'application) de contrat, puis **« . »** (l. 262–265)
- Choix 1 : **« Immédiatement »** — aide : **« Disponible dès maintenant »** (l. 275)
- Choix 2 : **« À partir d'une date »** — aide : **« Choisissez la date à partir de laquelle vous serez disponible »** (l. 280)
- Si le second choix est actif : **« Date de disponibilité »** — `input type="date"` (l. 282), obligatoire dans ce mode. Erreurs : **« Choisissez une date de disponibilité. »** (l. 408) ou **« Indiquez votre disponibilité. »** (l. 413)
- Bouton principal : **« Continuer ? »**
- Enregistrement : `PATCH /me` avec `availability` valant **« Immédiatement »** ou la date `YYYY-MM-DD` (l. 401–418)

Le portail **ne demande pas** le voir le fichier d'identifiants local (non versionné, non servi par l'application) de contrat, les compétences, le mode de travail, la mobilité, ni les prétentions.

---

### A2. Assistant de candidature — `apply-wizard.js`

Titre de la fenêtre : **« Postuler sur HireLink »** (l. 782). Sous-titre : l’intitulé de l’offre. Pastilles d’étapes (l. 7–11 et 18) : **« Offre »**, **« CV »**, **« Lettre »**, **« Votre situation »**, **« Questions »** (uniquement si `offer.applicationQuestions` n’est pas vide), **« Envoi »**.

Boutons de pied (l. 796–807) : **« Annuler »**, **« Retour »**, **« Passer »** (étape Lettre seulement), **« Continuer »** ou, à la dernière étape, **« Envoyer ma candidature »**, ou **« Envoi… »** pendant l’envoi. Contrairement au portail, ces boutons n’ont pas de « ? » ajouté.

#### Étape « Offre » (lecture seule, rien à saisir)

- Titre de l’offre (`h3`, l. 234)
- Ligne d’information : nom du recruteur ou **« Entreprise »**, ville, voir le fichier d'identifiants local (non versionné, non servi par l'application) de contrat brut (`o.contractType`, ou **« — »**) (l. 237–245)
- Pastille de correspondance : **« N % de correspondance »** ou **« Correspondance non disponible »** (l. 229), masquée si `matchLocked`
- Pastille de délai (`pace.badge` / `pace.title`), le cas échéant
- Pastilles des compétences demandées par l’offre (`requiredSkills`, jusqu’à 12)
- Fiche des faits de l’offre (`offerFactsHtml`, l. 49–54), uniquement les lignes renseignées :
  - **« Contrat »**
  - **« Ville »**
  - **« Mode de travail »** — valeurs affichées : **« Télétravail »**, **« Hybride »**, **« Sur site »** (l. 38)
  - **« Rémunération »** — **« Négociable »**, **« Non rémunéré »**, ou un montant / fourchette avec devise et période (**« / an »**, **« / jour »**, **« / h »**, **« / mois »**)
- Phrase : **« Ces éléments viennent de l’offre, vous n’avez rien à y choisir. »** (l. 252)
- Titre de bloc : **« Description »** (l. 253) — texte de l’offre, ou **« Aucune description. »**

Pas de champ à choisir. Le voir le fichier d'identifiants local (non versionné, non servi par l'application) de contrat, la ville, le mode de travail et la rémunération de l’offre ne sont pas redemandés.

#### Étape « CV » (un choix obligatoire)

- Question : **« Quel CV le recruteur verra-t-il ? »** (l. 273)
- Sous-titre de groupe, s’il y a des CV en bibliothèque : **« Bibliothèque »** (l. 275) — le mot dans le fichier contient un caractère de remplacement `U+FFFD` à la place du « è » (**« Biblioth�que »**)
- Pour chaque CV de bibliothèque : libellé = `c.label` ou `c.fileName` ; sous-texte = nom de fichier, plus **« � principal »** si `c.primary` (l. 266–267, tiret typographique corrompu)
- **« CV principal du profil »** (l. 279)
  - Si un CV de profil existe : **« CV principal : »** + nom de fichier + **« � compétences : »** + liste issue de `profile.skills`, ou, si vide, **« Aucune compétence sélectionnée »** (l. 260 et 270 — « compétence », « sélectionnée », et le séparateur sont corrompus par `U+FFFD`)
  - Sinon : **« Aucun CV principal. Choisissez un CV de la bibliothèque ou téléversez-en un. »** (l. 271, « bibliothèque » et « téléversez » corrompus)
- **« Nouveau CV »** — aide : **« PDF texte ou DOCX � ajouté � la bibliothèque »** (l. 283, trois `U+FFFD`)
- Si « Nouveau CV » est choisi : bouton **« Choisir un fichier »** (l. 286), accept `.pdf,.docx` ; état **« Fichier : »** + nom, ou **« Aucun fichier »** (l. 288)
- Bouton **« Aperçu du CV »** (l. 290) — le « ç » de « Aperçu » est un `U+FFFD` dans cette occurrence (`Aper�u du CV`). D’autres occurrences plus bas dans le même fichier sont correctement encodées (`Aperçu du CV`, l. 630)
- Obligatoire : un CV (profil, bibliothèque ou fichier). Toasts : **« Le profil HireLink n'a pas de CV. Déposez-en un ou choisissez « Nouveau CV ». »** (l. 692) ; **« Choisissez un CV de votre bibliothèque »** (l. 698, « bibliothèque » corrompu) ; **« Choisissez un fichier PDF ou DOCX »** (l. 702)

L’étape **n’offre plus d’éditeur de compétences**. Le texte des compétences du profil reste toutefois affiché à côté du CV principal. Un envoi vers `/cv/read` met à jour `state.skillsCsv` en mémoire et affiche le toast **« CV analysé »** (l. 607–615), mais ce champ n’est **pas** envoyé avec la candidature et n’est **pas** écrit sur le profil dans `submit()`.

#### Étape « Lettre » (facultative)

- Phrase : **« Optionnel »** (pastille) + **« — Lettre de motivation : rédigez-la ou importez un fichier (PDF, TXT, MD) »** (l. 297)
- Zone de texte, `maxlength="5000"`, placeholder **« Pourquoi ce poste, pourquoi vous ? »** (l. 298)
- Bouton **« Importer une lettre »** (l. 302) — accept PDF, DOCX, TXT, MD
- Bouton **« Aperçu »** (l. 304–308)
- Aide fichier : **« Fichier : »** + nom + **« (texte importé dans la zone ci-dessus) »**, ou **« Formats : PDF texte, DOCX, TXT, MD — ou rédigez directement »** (l. 307–310)
- Bouton de pied **« Passer »** : vide la lettre et le fichier, puis avance (l. 820–828)

Un PDF ou un DOCX est lu via `/cv/read` ; seul le **texte extrait** (tronqué à 5 000 caractères) est ensuite envoyé dans `coverLetter`. Le fichier original n’est pas joint à la candidature. Message d’échec (l. 531) : **« Formats lus : PDF et TXT. Collez le texte ou convertissez en PDF. »** (le DOCX n’y figure pas).

#### Étape « Votre situation »

Intro : **« Ces informations aident le recruteur à vous proposer le bon calendrier. »** (l. 326)

1. **Disponibilité**
   - Si le profil a une valeur **reconnue** (`Immédiatement` / `now`, ou une date `YYYY-MM-DD`, fonction `profileAvailability`, l. 27–32) : texte en lecture seule **« Disponibilité déjà renseignée sur votre profil : »** + **« Immédiatement »** ou **« À partir du »** + date en français + **« . Elle est transmise avec cette candidature, sans être redemandée. »** (l. 318). Le flag `availFromProfile` est alors vrai.
   - Sinon, champ **obligatoire** pour avancer si le mode date n’a pas de jour (toast l. 678 : **« Choisissez la date à partir de laquelle vous êtes disponible. »**) :
     - Légende : **« Disponibilité »** (l. 319)
     - **« Immédiatement »**
     - **« À partir d’une date »**
     - Un `input type="date"` (`#hl-av-date`, l. 321–324) **sans libellé visible** (pas de « Date de disponibilité »). `min` = aujourd’hui.
   - Si une disponibilité est saisie ici (et non reprise du profil), `submit()` fait aussi un `PATCH /me` avec `availability` = **« Immédiatement »** ou la date (l. 714–720).

2. **« Préavis »** (l. 329) — `select`, toujours affiché, même si la disponibilité vient du profil. Options : **« Aucun »**, **« 1 semaine »**, **« 2 semaines »**, **« 1 mois »**, **« 2 mois »**, **« 3 mois »** (l. 117). Valeur par défaut : **« Aucun »**. `title` : **« Délai avant de pouvoir commencer, transmis au recruteur. Il n’entre pas dans le score. »** Aide sous le champ : **« Délai avant de commencer. Le recruteur le voit ; le score ne l’utilise pas. »** Non marqué obligatoire (une valeur est toujours sélectionnée).

3. **« Prétentions salariales »** + petit texte **« (MAD net / mois, facultatif) »** (l. 324) — **uniquement si** `offer.askSalaryExpectation` est vrai. `input type="number"`, min 0, max 500000, pas 500, placeholder **« ex. 12 000 »**. `title` : **« Montant indicatif pour le recruteur. Il n’entre pas dans le score. »** Aide : **« Indicatif, visible par le recruteur. Il ne change pas le pourcentage de correspondance. »** Si l’interrupteur de l’offre est à l’off, le champ n’est pas rendu, et `capture()` vide `d.salary` (l. 391–392). Seul un montant non vide est envoyé (l. 728–730).

4. **« Comment avez-vous connu l’offre ? »** (l. 331) — `select`, toujours affiché. Options (l. 119) : **« Site HireLink »**, **« LinkedIn »**, **« Recommandation »**, **« Site de l’entreprise »**, **« Salon ou école »**, **« Autre »**. Défaut : **« Site HireLink »**. Pas d’indication facultatif / obligatoire (une valeur est toujours sélectionnée).

Il n’y a **plus**, dans le HTML de cette étape, de champ « Mode de travail souhaité » ni de case « déménager ». La constante `MODES` (l. 118 : **« Indifférent »**, **« Sur site »**, **« Hybride »**, **« Télétravail »**) et les clés `workMode` / `relocation` existent encore dans le brouillon local (`loadDetails`, l. 121), mais elles ne sont ni affichées ni envoyées dans `details` (l. 722–727). Le serveur les retire aussi (`ApplicationService.cleanDetails`, l. 866–867).

#### Étape « Questions » (présente seulement si l’offre a des questions)

- Intro : **« Le recruteur a ajouté ces questions pour cette offre seulement. Une réponse est requise pour chacune. »** (l. 342)
- Chaque question affiche son libellé (`q.question`) en gras, puis des boutons radio pour chaque `q.choices` (l. 335–340)
- Toutes **obligatoires**. Toast : **« Répondez à la question « … ». »** (l. 684)
- Le serveur refuse également une candidature incomplète ou un choix hors liste (`OfferApplicationQuestionService.saveAnswers`)

#### Étape « Envoi » (récapitulatif, pas de nouveau champ)

- Intro : **« Dernière vérif — la réponse de l’entreprise arrive dans votre espace candidat. »** + phrase de délai de l’offre (l. 351–352)
- Lignes :
  - **« Poste »** — titre de l’offre
  - **« CV »** — **« Nouveau · »** + nom, ou **« Bibliothèque »**, ou **« Profil HireLink »** (l. 358–359)
  - **« Lettre »** — **« Oui (N / 5000 car. »)**, éventuellement avec le nom de fichier, ou **« Non jointe »** (l. 361–364)
  - **« Disponibilité »** — texte +, si le préavis n’est pas **« Aucun »**, **« · préavis »** + valeur (l. 366)
  - **« Prétentions »** — uniquement si l’offre demande le champ **et** qu’un montant a été saisi : montant + **« MAD / mois »** (l. 367)
  - **« Source »** — si `dd.source` est rempli (l. 368) ; comme la valeur par défaut est **« Site HireLink »**, cette ligne apparaît presque toujours
  - Puis chaque question, avec la réponse, ou **« — »**

Payload envoyé à `POST /applications` (l. 731–746) : `jobOfferId`, `cvSource`, `cvId`, `cvFileName`, `coverLetter`, `details` (JSON : `availability`, `availableFrom`, `notice`, `source`, et `salary` seulement si demandé et renseigné), `questionAnswers`. Un fichier CV n’est posté ensuite que pour la source `UPLOAD`.

---

### A3. Côté recruteur — ce qui façonne le formulaire de candidature (`offer-wizard.js`)

Hôte : `frontend/app/recruiter-offers.html`. Titre : **« Nouvelle offre »** ou **« Modifier l’offre »** (l. 824). Étapes à la création : **« Poste »**, **« Conditions »**, **« Profil recherché »**, **« Pipeline »**, **« Publication »** (l. 9). À la modification, **« Pipeline »** est absent (géré depuis le Kanban). Boutons : **« Annuler »**, **« Retour »**, **« Continuer »**, puis **« Créer l’offre »** ou **« Enregistrer les modifications »**, ou **« Enregistrement… »**.

Seuls les champs qui **dupliquent** une information vue par le candidat, ou qui **piloten** le formulaire de candidature, sont détaillés ici. Les autres champs de l’offre sont listés ensuite, plus brièvement, parce qu’ils définissent l’annonce lue à l’étape « Offre ».

#### Étape « Poste »

- **« Intitulé du poste »** — obligatoire (` *`), placeholder **« Ex. Développeur Full-Stack Java »** (l. 472–453)
- **« Description »** — obligatoire, placeholder **« Missions, contexte de l’équipe, environnement technique, ce que vous offrez… »**. Aide : **« Assistant IA : prévisualisez puis acceptez ou refusez. Aucune invention de salaire ou d’entreprise. »** Boutons IA : **« Générer »**, **« Corriger »**, **« Reformuler »**, **« Structurer »** (l. 457–473)
- Section **« Type de contrat »** — intro : **« Les champs de l’étape suivante s’adaptent à votre choix. »** (l. 476–477). Valeurs : **« CDI »** (aide **« Durée indéterminée »**), **« CDD »** (**« Durée déterminée »**), **« Stage »** (**« Stage classique »**), **« PFE »** (**« Projet de fin d’études »**), **« PFA »** (**« Projet de fin d’année »**), libellé affiché **« Stage d’été »** (valeur stockée `Stage d'été`, l. 35), **« Alternance »** (**« École + entreprise »**), **« Freelance »** (**« Mission indépendante »**), **« Temps partiel »** (**« Moins de 35 h / semaine »**)
- **« Ville du poste »** — obligatoire sauf en télétravail. Placeholder **« Ville du poste : Tétouan, Casablanca, Paris… »**. Aide : **« Une ville, jamais un pays : le drapeau et le pays sont déduits de cette ville. En télétravail, indiquez la ville de rattachement de l’équipe. »** Info : **« La ville sert à comparer le poste aux lieux que le candidat a indiqués. Ce n’est pas un pays. »** (l. 481)
- **« Mode de travail »** — **« Sur site »**, **« Hybride »**, **« Télétravail »** (`LABELS.workMode` dans `offer-card.js`, l. 25). Info : **« Sur site, à distance ou hybride. Ce choix entre dans le score de correspondance avec les préférences du candidat. »** (l. 482). Défaut d’une offre neuve : `HYBRID`
- **« Département »** — soit un `select` (option **« Sans département »** + les départements), aide **« Gérez les départements depuis Entreprise & équipe. »** ; soit, pour un recruteur non propriétaire déjà rattaché, un texte verrouillé **« Rattaché automatiquement à « … ». Vous ne pouvez pas choisir un autre département. »**, aide **« Ce rattachement suit le département qui vous a été assigné à l’invitation. »** (l. 483–489)

#### Étape « Conditions » — rémunération et interrupteur des prétentions

Section **« Rémunération »** (l. 533). Intro : **« Pour un stage, indiquez la gratification mensuelle. »** ou **« Une fourchette aide les candidats à se projeter. »**

- Libellé de groupe **« Rémunération »** — choix : **« Rémunéré »**, **« Non rémunéré »** (stages seulement), **« Négociable »**, **« Non précisé »** (l. 504–510)
- Si « Rémunéré » : **« Salaire minimum »** / **« Gratification minimum »** / **« Taux journalier (TJM) »** (obligatoire), **« Salaire maximum »** / équivalent (aide **« Facultatif : laissez vide pour un montant fixe. »**), **« Devise »** (**« MAD — dirham »**, **« EUR — euro »**, **« USD — dollar »**), **« Période »** (selon le contrat : **« par mois »**, **« par an »**, **« par jour (TJM) »**, **« par heure »**), et hors stage **« Montant »** : **« Brut »** / **« Net »** (l. 517–526)
- Interrupteur **« Demander ses prétentions au candidat »** (l. 537), sous la rémunération. Aide : **« Le candidat pourra indiquer un montant indicatif, en MAD net par mois. Vous le verrez dans son dossier. Ça n’entre pas dans le score. »** (l. 538)
  - Comportement actuel : tant que le recruteur n’a pas touché l’interrupteur sur une **nouvelle** offre, `defaultAskSalary` (l. 159–163) le met à **coché** si la rémunération est négociable, non précisée ou non rémunérée, et à **décoché** si l’offre est rémunérée avec un montant. À la **modification**, la valeur stockée est conservée (`askSalaryTouched: !!editId`, l. 248). Dans le modèle Java, le défaut d’entité est `true` (`JobOffer.java`, l. 196–197). Aucune migration SQL n’a été trouvée dans `backend/src/main/resources` : les offres déjà en base, si la colonne est créée avec ce défaut, **demandent encore les prétentions**, y compris quand un salaire est déjà affiché. C’est cohérent avec l’intention déjà exprimée de ne pas faire disparaître le champ des offres existantes d’un coup.
  - Le serveur retire `salary` des détails si l’interrupteur est à l’off (`cleanDetails`, l. 868–869). Il ne retire pas un montant déjà enregistré sur une candidature antérieure.

Autres champs de « Conditions » (calendrier et avantages de l’offre, lus par le candidat sur l’annonce, pas redemandés dans le formulaire de candidature) :

- **« Durée du stage (mois) »** / **« Durée du contrat (mois) »** / **« Durée de l’alternance (mois) »** / **« Durée de la mission (mois) »** — obligatoire si le contrat a une durée (l. 546)
- Interrupteur **« Début dès que possible »** (l. 552) ; sinon **« Date de début »**
- **« Date limite de candidature »** — aide : **« L’offre n’est plus affichée après cette date. »** (l. 556)
- **« Rythme d’alternance »** (obligatoire pour l’alternance), presets listés l. 41
- **« Heures par semaine »** (obligatoire pour le temps partiel)
- **« Période d’essai »** — **« Non précisée »**, **« Aucune »**, **« 1 mois »**, **« 2 mois »**, **« 3 mois »**, **« 4 mois »**, **« 6 mois »** (l. 572–573)
- **« Convention de stage »** : **« Obligatoire »** / **« Non exigée »**
- **« Embauche possible à l’issue »** : **« Oui »** / **« Non »**
- Section **« Avantages »** — intro : **« Facultatif : ce qui rend le poste attractif. »** Pastilles : **« Transport »**, **« Tickets restaurant »**, **« Assurance santé »**, **« Primes »**, **« Télétravail partiel »**, **« Formation »**, **« Matériel fourni »**, **« Mutuelle »**, plus saisie **« Autre avantage (Entrée pour ajouter) »** (`aria-label` **« Ajouter un autre avantage »**, l. 600)

#### Étape « Profil recherché » — questions au candidat

- **« Compétences et langues demandées »** — obligatoire (` *`). Info : **« Compétences indispensables. Elles pèsent le plus dans le score (45 sur 100 au départ). Les langues saisies ici sont notées à part. »** (l. 622–623)
- **« Compétences appréciées (facultatif) »**. Info : **« Utiles, pas obligatoires. Poids de départ 10 sur 100. … »** Aide : **« Un plus, pas un prérequis : elles pèsent moins que les compétences demandées dans le score de compatibilité. »** (l. 632–636)
- **« Niveau d’expérience »** — **« Non précisé »**, puis les libellés d’offre : **« Aucune expérience requise »**, **« Débutant (moins de 2 ans) »**, **« Confirmé (2 à 5 ans) »**, **« Senior (5 à 10 ans) »**, **« Expert (plus de 10 ans) »** (`offer-card.js`, l. 26–28). Info : **« Niveau attendu pour le poste. Exemple : Junior pour un premier emploi, Confirmé pour plusieurs années de pratique. Comparé au niveau indiqué dans le profil du candidat. Poids de départ 15 sur 100. »** (l. 651)
- **« Niveau d’études »** — **« Non précisé »**, **« Bac »**, **« Bac+2 »**, **« Bac+3 (licence) »**, **« Bac+4 »**, **« Bac+5 (master, ingénieur) »**, **« Doctorat »**
- **« Nombre de postes »**

Section **« Questions au candidat »** (l. 736) — c’est l’éditeur qui alimente l’étape « Questions » du candidat.

- Intro (offre non encore publiée, ou création) : **« Questions posées au candidat lorsqu’il postule à cette offre seulement. Chaque question propose des choix que vous saisissez. Le candidat doit y répondre pour envoyer sa candidature. »** (l. 734)
- Intro (offre déjà publiée, édition verrouillée) : **« Ces questions ne peuvent plus être modifiées une fois l’offre publiée. Les candidats les voient uniquement pour cette offre. »** (l. 733)
- Carte : **« Question N »** (l. 715)
- Champ **« Question »** — placeholder **« Ex. Avez-vous le permis ? »**, `aria-label` **« Libellé de la question N »**, max 200 (l. 666, 716). Obligatoire dès qu’une carte existe (**« Donnez un libellé à cette question. »**)
- Groupe **« Choix »** (l. 717) — au moins deux choix, max 10, max 120 caractères, placeholders **« Ex. Oui »** / **« Ex. Non »**, `aria-label` **« Choix J de la question N »**. Bouton **« Retirer »**, **« Ajouter un choix »**. Erreurs : **« Chaque choix doit avoir un libellé. »**, **« Indiquez au moins deux choix. »**, **« Le choix « … » est en double. »**, **« Une question « … » existe déjà. »**
- Actions : **« Monter la question »** / **« Descendre la question »** (`aria-label`, boutons **« ↑ »** / **« ↓ »**), **« Supprimer la question »**
- Bouton **« Ajouter une question »** (l. 724), maximum 15

#### Étape « Pipeline » (création seulement) — `pipeline-stage-editor.js`

Section **« Pipeline de candidature »** (offer-wizard.js, l. 766). Intro : **« Les étapes que suivront les candidatures de cette offre, dans l’ordre. Ajoutez celles propres au poste (test technique, étude de cas…) : chacune devient une colonne de votre Kanban et une étape du suivi du candidat. »** Aide : **« Rien n’est enregistré avant « Créer l’offre ». Vous pourrez encore modifier ces étapes ensuite, depuis Pipeline → Étapes. »**

Étapes par défaut (éditeur, l. 310–313) :

| Nom recruteur (`label`) | Intitulé vu par le candidat (`candidateLabel`) |
|---|---|
| **« Reçues »** | **« Candidature reçue »** |
| **« Présélection »** | **« En cours d’examen »** |
| **« Shortlist »** | **« Présélectionnée »** |
| **« Entretien »** | **« Entretien »** |

Formulaire **« Nouvelle étape personnalisée »** : **« Nom de l’étape »** (placeholder **« Ex. Test technique »**, aide **« 80 caractères au maximum. Ex. : Test technique, Étude de cas, Échange avec l’équipe. »**), **« Position »** (aide **« Par défaut, juste avant l’entretien. »**, option **« En tête du pipeline »**), **« Intitulé vu par le candidat (facultatif) »** (placeholder **« Par défaut : le nom de l’étape »**, aide **« Laissez vide pour afficher le nom de l’étape. »**). Boutons **« + Ajouter une étape »**, **« Ajouter l’étape »**, **« Annuler »**. Renommage : **« Nouveau nom »**, **« Intitulé vu par le candidat (facultatif) »**, **« Enregistrer »**. Étapes par défaut : pastille **« Par défaut »**, mention **« 🔒 Non supprimable »**.

#### Étape « Publication »

- **« Aperçu de votre offre »** — intro : **« Voici comment les candidats la verront dans la liste. »**
- Interrupteur **« Publier immédiatement »**, avec les aides sur la vérification d’entreprise (l. 788–792)

---

### A4. Côté recruteur — dossier d’une candidature soumise (`recruiter-pipeline.js`)

Fonction `dossierHtml` / `detailsHtml` (l. 599–745). Ce n’est pas un formulaire de saisie, c’est l’affichage de ce que le candidat a envoyé.

#### Section **« 1. Candidature »** (l. 680)

- **« Poste »**
- **« Envoyée le »**
- **« Statut »**
- Si le score est verrouillé : **« Compatibilité »** = **« Incluse dans HireLink Pro »**
- Sinon : **« Score actuel »** (**« N % »** ou **« Correspondance non disponible »**) et **« Score au dépôt »** (**« N % »** ou **« Non enregistré »**)

#### Section **« 2. Profil »** (l. 691)

- **« Nom »**
- **« E-mail »**
- Compétences du candidat, ou phrase **« Aucune compétence renseignée. »**
- Dans le bandeau du dossier : e-mail, ou **« Email non renseigné »** (l. 660, « Email » sans trait d’union, contrairement à **« E-mail »** ci-dessus)

L’école, le domaine, l’année d’obtention et le niveau d’expérience — pourtant exigés par le portail et enregistrés sur le profil — **n’apparaissent pas** dans ce dossier.

#### `detailsHtml` — section **« Disponibilité et attentes »** (l. 609)

- **« Disponible »** — **« Immédiatement »**, **« À partir du »** + date, ou **« — »**
- **« Préavis »** — valeur ou **« — »**
- **« Prétentions »** — seulement si un montant est stocké : montant + **« MAD / mois »** (l. 612)
- **« Mode de travail »** — seulement si `d.workMode` est encore présent dans d’anciens détails (l. 613) ; les nouvelles candidatures ne l’envoient plus
- **« Mobilité »** — **« Prêt(e) à déménager »**, seulement si `d.relocation` est vrai (anciens dossiers) (l. 614)
- **« Source »** — toujours affiché, valeur ou **« — »** (l. 615)

#### Section **« Réponses aux questions »** (l. 619)

- Une ligne par réponse : libellé = `a.question` ou **« Question »**, valeur = `a.choice` ou **« — »**

#### Section **« 3. CV »** (l. 700)

- Nom du fichier, ou la valeur brute de `cvSource`, ou **« Non fourni »**
- Origine : **« Fichier envoyé avec la candidature »** si `cvSource === "UPLOAD"`, **sinon** **« Profil HireLink »** (l. 678) — un CV de **bibliothèque** est donc étiqueté « Profil HireLink »
- Boutons **« Aperçu »**, **« Télécharger »** si un fichier est présent

#### Section **« 4. Lettre de motivation »** (l. 724)

- Texte de la lettre, boutons **« Aperçu »** et **« Télécharger »**, ou **« Fichier joint (nom enregistré) »** si `coverLetter` ressemble à un nom de fichier, ou **« Aucune lettre jointe. »**

#### Sections suivantes (hors formulaire de postulation, pour mémoire)

- **« 5. Entretien »** le cas échéant
- **« 6. Suivi »** : **« Motif de refus. »**, note d’avancement

Le titre du bandeau de prévisualisation de la lettre : **« Aperçu — Lettre de motivation »** (l. 586).

---

### A5. Côté candidat — « Mes candidatures », même détails (`candidate-applications.js`, `paintDetails`)

Page `frontend/app/candidate-applications.html` : titre **« Mes candidatures »**, lien **« Trouver une offre »**, filtres **« Toutes »**, **« En cours »**, **« Entretien »**, **« Refusées »**, **« Retirées »**. Dans le détail : **« Avancement du dossier »**, **« Compatibilité profil × offre »**, résumé **« Voir le détail du score »**, boutons **« Consulter le CV envoyé »**, **« Synthèse de mon CV »**, **« Retirer ma candidature »**.

Sous-titre du détail (l. 354–359) : **« CV envoyé : »** + nom, ou **« CV joint »**, ou **« CV bibliothèque »**, ou **« Profil HireLink »**, puis **« · déposée »** + date. Ici, la bibliothèque est correctement distinguée.

`paintDetails` (l. 198–236) :

- Titre de bloc : **« Mes souhaits & disponibilité transmis »** (l. 224)
  - **« Disponibilité »** (pas **« Disponible »**)
  - **« Préavis »**
  - **« Prétentions »** — si un montant est stocké, + **« MAD / mois »**
  - **« Mode de travail »** / **« Mobilité »** — seulement pour d’anciens dossiers qui ont encore ces clés
  - **La source n’est pas affichée** au candidat, alors que le recruteur la voit toujours
- Titre de bloc : **« Mes réponses aux questions »** (l. 230) — mêmes question / choix que le recruteur

La **lettre de motivation** n’est pas réaffichée dans « Mes candidatures ». Le candidat ne revoit pas non plus le récapitulatif contrat / ville / rémunération de l’offre dans ce panneau.

---

### A6. Rapprochement recruteur ↔ candidat (mêmes données)

| Donnée | Saisie candidat | Dossier recruteur | Mes candidatures |
|---|---|---|---|
| Disponibilité | **« Disponibilité »** / texte profil | **« Disponible »** | **« Disponibilité »** |
| Préavis | **« Préavis »** | **« Préavis »** | **« Préavis »** |
| Prétentions | **« Prétentions salariales »** | **« Prétentions »** | **« Prétentions »** |
| Source | **« Comment avez-vous connu l’offre ? »** | **« Source »** (toujours) | non affiché |
| Questions | libellé de l’offre | **« Réponses aux questions »** | **« Mes réponses aux questions »** |
| Mode de travail / mobilité (candidature) | plus demandés | affichés seulement si encore stockés | idem |
| CV bibliothèque | **« Bibliothèque »** (étape Envoi) | étiqueté **« Profil HireLink »** | **« CV bibliothèque »** |
| Lettre | étape **« Lettre »** | **« 4. Lettre de motivation »** | non affichée |
| Formation (école, domaine, année, niveau) | portail, écriture sur le profil | absente du dossier | absente |

---

## B. Travaux déjà visibles dans les fichiers (ne pas les traiter comme « encore à faire »)

Ces points sont **déjà présents** dans le code relu le 30 novembre 2026 à 23:38–23:39 (heure de Casablanca). Ce n’est pas une garantie qu’ils aient été testés de bout en bout dans l’UI (cette revue n’a pas ouvert l’application ni relancé le serveur).

1. **Plus de choix du voir le fichier d'identifiants local (non versionné, non servi par l'application) de contrat** dans le portail ni dans l’assistant de candidature. Il est montré en lecture (**« Contrat de l'offre »**, **« Contrat »**).
2. **Plus de champs « mode de travail souhaité » ni « déménager »** dans le HTML de candidature. Le serveur retire `workMode` et `relocation` des détails reçus. L’affichage de ces deux lignes dans les dossiers ne concerne que d’anciennes candidatures.
3. **Disponibilité demandée une seule fois** *si* le profil a une valeur au format reconnu (`Immédiatement` / date ISO). Le portail le dit dans son en-tête de fichier (l. 4) ; l’assistant affiche alors le paragraphe **« Disponibilité déjà renseignée sur votre profil… »**.
4. **Plus d’éditeur de compétences** dans l’assistant de candidature. Le commentaire en tête d’`apply-wizard.js` (l. 3) l’annonce. Il reste un **affichage** des compétences du profil à l’étape CV, et une mise à jour mémoire après `/cv/read`.
5. **Questions personnalisées par offre** : éditeur **« Questions au candidat »** à l’étape **« Profil recherché »**, étape candidat **« Questions »**, validation des deux côtés, affichage recruteur et candidat. Verrouillage une fois l’offre publiée.
6. **Interrupteur « Demander ses prétentions au candidat »** à l’étape **« Conditions »**, champ candidat conditionnel, récapitulatif conditionnel, retrait serveur du montant si l’interrupteur est à l’off. Un montant déjà enregistré sur une candidature antérieure n’est pas effacé.
7. **Pipeline personnalisable à la création**, avec intitulé distinct pour le candidat.
8. Restes **non nettoyés** de l’ancien formulaire, encore dans les fichiers : constante `MODES` (l. 118), clés `workMode` / `relocation` dans le brouillon `localStorage` (l. 121), règle CSS `.hl-av-check` (l. 105, plus aucun champ ne l’utilise).

---

## C. Anomalies, redondances, illogismes — et corrections proposées

Chaque point distingue ce qui est déjà partiellement traité (B) de ce qui reste. Aucune de ces corrections n’a été appliquée.

### C1. Encodage et libellés cassés

**C1.1 — Caractères `U+FFFD` dans l’étape CV**  
Fichier : `apply-wizard.js`, l. 260, 267, 270, 271, 275, 283, 290, 449, 452, 454, 698 (19 occurrences au total dans ce fichier ; le reste du fichier, y compris « Aperçu » à l’étape Lettre, est correctement en UTF-8).  
À l’écran, le candidat lit des mots cassés : **« Biblioth�que »**, **« Aper�u du CV »**, **« Aucune comp�tence s�lectionn�e »**, **« PDF texte ou DOCX � ajout� � la biblioth�que »**, etc.  
**Correction proposée :** réécrire ces chaînes en UTF-8 valide, avec les mots attendus (**« Bibliothèque »**, **« Aperçu du CV »**, **« Aucune compétence sélectionnée »**, **« — compétences : »**, **« — principal »**, **« PDF texte ou DOCX — ajouté à la bibliothèque »**, **« téléversez »**, **« Aperçu impossible »**). Vérifier ensuite qu’aucun autre fichier du parcours n’a de `U+FFFD` (les autres fichiers relus ici n’en ont pas).

**C1.2 — Bouton du portail « Continuer ? » / « Valider ? »**  
Fichier : `apply-profile-gate.js`, l. 310–312. Le suffixe `" ?"` est un point d’interrogation ASCII, pas une flèche ni une coche.  
**Correction proposée :** retirer ce suffixe, pour aligner sur l’assistant de candidature (**« Continuer »**, **« Valider »**). Si l’intention était une flèche (→) ou une coche, la remettre en caractère Unicode explicite, en UTF-8.

**C1.3 — Coche de complétude remplacée par un « ? »**  
Fichier : `apply-profile-gate.js`, l. 215 et 222. Quand une ligne du portail est complète, le pastille verte affiche le caractère **« ? »** en blanc (le style `.is-ok .mark` rend la couleur visible, l. 75).  
**Correction proposée :** y mettre une vraie coche (par exemple `✓`, comme l’éditeur de pipeline, ou l’icône déjà utilisée pour `.tick::after` : `content:'\2713'`).

### C2. Disponibilité demandée deux fois, ou dans des formats incompatibles

**C2.1 — Trois vocabulaires pour la même idée**  
- Profil (`candidate-profile.html`, l. 170–171) : libellé **« Disponibilité »**, champ **texte libre**, placeholder **« ex. Immédiate, 1 mois »**, max 40 caractères.  
- Portail : **« Votre disponibilité »** / **« Date de démarrage souhaitée »**, uniquement **« Immédiatement »** ou une date.  
- Assistant : **« Disponibilité »**, mêmes deux modes, plus le préavis.  
`profileAvailability` (apply-wizard.js, l. 27–32) ne reconnaît que `/^imm[eé]diatement$/i`, `/^now$/i`, ou `YYYY-MM-DD`. Une valeur typique du profil, **« Immédiate »** ou **« 1 mois »**, fait **passer le portail** (`availabilityOk` accepte toute chaîne non vide, l. 25–27) **puis rouvre la question** dans l’assistant. C’est une vraie redemande, malgré le commentaire du portail (l. 4) et le travail déjà en place en B.3.  
**Correction proposée :** unifier le format. Soit le profil reprend les deux mêmes choix que le portail et l’assistant (**« Immédiatement »** / date), soit l’assistant reconnaît aussi les formulations déjà proposées sur le profil (**« Immédiate »**, délais du voir le fichier d'identifiants local (non versionné, non servi par l'application) « 1 mois ») et les convertit. Adapter le placeholder du profil pour qu’il ne pousse plus une valeur que l’assistant ne comprend pas. Conserver ensuite la règle « une seule demande ».

**C2.2 — La disponibilité du profil n’est pas ajustable pour cette offre**  
Si le profil a **« Immédiatement »**, l’assistant l’affiche en lecture seule et la transmet. Le candidat ne peut pas indiquer une date différente pour cette offre, alors que le préavis, lui, reste saisissable.  
**Correction proposée :** garder la valeur du profil préremplie, mais offrir un lien du voir le fichier d'identifiants local (non versionné, non servi par l'application) **« Modifier pour cette candidature seulement »** (sans `PATCH /me`), ou expliquer clairement que la disponibilité est celle du profil et pointer vers **Mon profil**.

**C2.3 — L’assistant écrit encore sur le profil**  
`submit()` fait un `PATCH /me` de la disponibilité quand elle n’est pas reprise du profil (apply-wizard.js, l. 714–720). Postuler à une offre change donc la fiche du candidat. Le portail le fait déjà, de façon explicite ; ici, le candidat n’est pas prévenu.  
**Correction proposée :** soit ne plus faire ce `PATCH` depuis l’assistant (la disponibilité voyage dans `details`), soit l’annoncer (« Cette date sera aussi enregistrée sur votre profil »).

**C2.4 — Sous-titre du portail « pour ce [contrat] »**  
`apply-profile-gate.js`, l. 262–265 : **« Indiquez à partir de quand vous pouvez commencer pour ce CDI. »** (exemple). La valeur est pourtant écrite sur le **profil global**.  
**Correction proposée :** retirer **« pour ce » + contrat**, ou préciser que la disponibilité sert à toutes les candidatures.

**C2.5 — Date sans libellé dans l’assistant**  
Le portail a **« Date de disponibilité »**. L’assistant n’a qu’un `input type="date"` anonyme (l. 324).  
**Correction proposée :** reprendre le libellé **« Date de disponibilité »** (accessibilité comprise : un `<label for="hl-av-date">`).

### C3. Champs redondants, hors sujet, ou mal ordonnés

**C3.1 — L’étape « Votre situation » mélange calendrier, argent et marketing**  
L’intro parle du **« bon calendrier »**, mais la source de découverte et les prétentions n’ont rien à voir avec un calendrier. Le préavis reste demandé même quand la disponibilité vient déjà du profil.  
**Correction proposée :** scinder clairement, ou adapter l’intro. Exemple : garder disponibilité + préavis sous l’intro calendrier ; déplacer la source en bas, éventuellement en **« Facultatif »** ; laisser les prétentions dans leur bloc conditionnel, sans les rattacher au calendrier. Si la disponibilité vient du profil, on peut préremplir le préavis et alléger l’étape.

**C3.2 — « Comment avez-vous connu l’offre ? » toujours prérempli**  
Défaut **« Site HireLink »**, toujours envoyé, toujours montré au recruteur sous **« Source »**, presque toujours au récapitulatif **« Source »**, jamais dans « Mes candidatures ». Un candidat qui clique Continuer sans lire envoie une source peut-être fausse.  
**Correction proposée :** commencer par une option vide **« — »** / **« Choisir »**, rendre le champ clairement facultatif, ou l’exiger vraiment. Afficher la même ligne des deux côtés, ou des deux côtés uniquement si une source a été choisie. Harmoniser les libellés (**« Source »** vs **« Comment avez-vous connu l’offre ? »**).

**C3.3 — Compétences encore visibles à l’étape CV**  
Malgré B.4, le candidat lit **« compétences : »** + la liste du profil, et peut recevoir **« CV analysé »** avec des compétences qui ne sont ni sauvées ni envoyées. Le commentaire du fichier dit qu’il n’y a plus de choix des compétences.  
**Correction proposée :** retirer l’affichage des compétences de cette étape (renvoyer vers **Mon profil** si besoin) et ne plus enrichir `skillsCsv` ni toaster des compétences pendant la candidature. Si l’analyse doit rester, l’écrire vraiment sur le profil, avec accord explicite.

**C3.4 — Ordre des champs de formation dans le portail**  
L’ordre est : école, **niveau d’expérience**, domaine, année. Le niveau d’expérience s’intercale au milieu de la formation, alors que le sous-titre distingue bien les deux.  
**Correction proposée :** regrouper 1. école, 2. domaine, 3. année, puis 4. niveau d’expérience — ou l’inverse, mais sans mélanger.

**C3.5 — Libellés du portail ≠ libellés du profil**  
Même données, noms différents : **« 1. Nom de l'école »** vs **« École ou université principale »** ; placeholders **« Recherchez votre école »** vs **« Rechercher une école »** ; **« Choisissez un domaine de formation »** vs **« Informatique, Finance… »** ; **« Ex. 2026 »** vs **« 2026 »**.  
**Correction proposée :** réutiliser les libellés et placeholders du profil, déjà connus du candidat.

**C3.6 — Récapitulatif d’offre incomplet à l’étape « Offre »**  
Seuls contrat, ville, mode de travail et rémunération sont rappelés. Durée, date de début, date limite, avantages, convention, rythme, niveau demandé, etc. sont absents, alors que la phrase **« Ces éléments viennent de l’offre, vous n’avez rien à y choisir. »** laisse penser que l’essentiel est là.  
**Correction proposée :** reprendre la même fiche que la carte d’offre publique (`HireLinkOffer.facts`), ou un lien **« Voir l’annonce complète »**, plutôt qu’un extrait partiel.

### C4. Incohérences recruteur ↔ candidat, stocké / affiché

**C4.1 — CV de bibliothèque mal étiqueté chez le recruteur**  
`recruiter-pipeline.js`, l. 678 : toute source autre que `UPLOAD` devient **« Profil HireLink »**. Le candidat, lui, voit **« CV bibliothèque »** / **« Bibliothèque »**.  
**Correction proposée :** reprendre la même logique que « Mes candidatures » : **« Fichier envoyé avec la candidature »**, **« Bibliothèque »**, **« Profil HireLink »**.

**C4.2 — Formation collectée au portail, invisible dans le dossier**  
Le portail voir le fichier d'identifiants local (non versionné, non servi par l'application) école, domaine, année et niveau, et les écrit sur `/me`, avec pour argument le **« calcul de compatibilité »**. Le dossier recruteur (section **« 2. Profil »**) ne montre que nom, e-mail et compétences.  
**Correction proposée :** afficher dans le dossier, en lecture, **« École ou université principale »**, **« Domaine de formation »**, **« Année d’obtention (ou prévue) »**, **« Niveau d'expérience »**. Sans cela, le portail oblige le candidat à renseigner des données que le recruteur ne voit pas (sauf peut-être via le score, sans détail).

**C4.3 — Lettre visible chez le recruteur, pas chez le candidat**  
La lettre est stockée et ouverte dans **« 4. Lettre de motivation »**. « Mes candidatures » ne la réaffiche pas.  
**Correction proposée :** ajouter un bloc **« Ma lettre de motivation »** (aperçu du texte envoyé), pour que les deux bords voient la même pièce.

**C4.4 — Source visible seulement chez le recruteur**  
Voir C3.2.

**C4.5 — Numérotation du dossier cassée**  
« 1. Candidature », « 2. Profil », puis des sections non numérotées (**« Disponibilité et attentes »**, **« Réponses aux questions »**), puis **« 3. CV »**, **« 4. Lettre de motivation »**.  
**Correction proposée :** numéroter à la suite (3. disponibilité, 4. questions, 5. CV, 6. lettre), ou laisser des titres sans numéro partout.

**C4.6 — « Email » vs « E-mail »**  
`recruiter-pipeline.js`, l. 660 et 693.  
**Correction proposée :** un seul libellé, **« E-mail »**.

**C4.7 — Anciens dossiers « Mode de travail » / « Mobilité »**  
L’affichage conditionnel (pipeline l. 613–614, paintDetails l. 217–218) est volontaire pour ne pas perdre d’anciennes candidatures. Le libellé **« Mes souhaits & disponibilité transmis »** devient cependant trompeur pour les nouvelles candidatures, qui n’expriment plus de « souhait » de mode de travail.  
**Correction proposée :** garder l’affichage défensif des anciens champs ; renommer le bloc candidat en **« Disponibilité transmise »** (ou équivalent), aligné sur le recruteur **« Disponibilité et attentes »**.

### C5. Prétentions et rémunération : unités et défauts

**C5.1 — Toujours « MAD net / mois », même si l’offre est en EUR, en brut, ou à l’année**  
Candidat : **« Prétentions salariales (MAD net / mois, facultatif) »**. Recruteur : aide identique, affichage **« MAD / mois »** (le « net » disparaît au dossier). Une offre peut pourtant être en EUR, en brut, au jour (TJM) ou à l’année.  
**Correction proposée :** soit voir le fichier d'identifiants local (non versionné, non servi par l'application)r vraiment le MAD net / mois et le rappeler à côté de la rémunération de l’offre (« votre fourchette : … ; le candidat répond en MAD net / mois »), soit aligner l’unité du champ sur celle de l’offre (devise, brut/net, période). Dans tous les cas, afficher **« MAD net / mois »** des deux côtés, ou nulle part de façon incomplète.

**C5.2 — Défaut de l’interrupteur : nouvelle offre vs offres déjà en base**  
Déjà décrit en A3 : nouvelle offre rémunérée → interrupteur proposé décoché ; entité Java et offres existantes → défaut `true`. Ce n’est pas forcément une erreur (volonté de ne pas retirer le champ aux anciennes offres).  
**Correction proposée :** le documenter pour la démo ; si le produit doit au contraire cesser de demander un salaire quand l’annonce en a déjà un, prévoir un passage en revue des offres existantes, sans l’improviser dans le formulaire candidat.

### C6. Lettre de motivation : acceptation, stockage, messages

**C6.1 — DOCX annoncé, mal couvert par les messages**  
L’aide de l’étape cite **« PDF, TXT, MD »** dans la phrase d’intro, puis **« PDF texte, DOCX, TXT, MD »** plus bas. L’`accept` inclut le DOCX. Le toast d’échec dit **« Formats lus : PDF et TXT. »**  
**Correction proposée :** une seule liste, identique dans l’intro, l’aide, l’`accept` et les erreurs (décider si le DOCX et le MD sont vraiment supportés).

**C6.2 — Le fichier de lettre n’est pas joint, seul le texte l’est**  
Un PDF importé est transcrit, tronqué à 5 000 caractères, et c’est ce texte qui part. Le recruteur n’a pas le PDF original. Le récapitulatif **« Oui (N / 5000 car. · fichier.pdf) »** peut laisser croire que le fichier est joint.  
**Correction proposée :** soit joindre vraiment le fichier (comme le CV), soit dire clairement **« Le texte extrait sera envoyé, pas le fichier. »** avant l’envoi.

### C7. Niveaux d’expérience incompatibles (impact score)

Le portail et le profil candidat enregistrent **« Stagiaire »**, **« Junior »**, **« Confirmé »**, **« Senior »**, **« Lead »**, **« Manager »**. L’offre compare, elle, **« Aucune expérience requise »**, **« Débutant (moins de 2 ans) »**, **« Confirmé (2 à 5 ans) »**, **« Senior (5 à 10 ans) »**, **« Expert (plus de 10 ans) »**, avec les codes `NONE`, `JUNIOR`, `INTERMEDIATE`, `SENIOR`, `EXPERT`. L’info de l’offre dit pourtant : **« Comparé au niveau indiqué dans le profil du candidat. »** Les jeux de valeurs ne se recouvrent pas (pas de « Lead » / « Manager » / « Stagiaire » côté offre ; pas de « Débutant » / « Expert » côté candidat). Le sous-titre du portail (**« sert au calcul de compatibilité »**) promet donc un calcul sur des échelles différentes.  
**Correction proposée :** une seule échelle, des deux côtés, avec les mêmes codes et les mêmes libellés. Tant que ce n’est pas fait, ne pas laisser croire au candidat que ce champ alimente un score fiable.

### C8. Restes de code et commentaires

**C8.1 — Constante `MODES`, brouillon `workMode` / `relocation`, CSS `.hl-av-check`**  
`apply-wizard.js`, l. 105, 118, 121. Après envoi, `hirelink.apply.prefs` peut encore contenir ces clés (l. 759).  
**Correction proposée :** supprimer la constante et le CSS inutilisés ; cesser d’écrire ces clés dans le brouillon et les préférences. Conserver l’affichage défensif dans les dossiers pour les anciennes candidatures.

**C8.2 — Commentaire d’`offer-wizard.js` l. 2**  
Il parle d’abord de « 4 étapes », puis précise « plus Pipeline à la création ». C’est juste, mais facile à mal lire.  
**Correction proposée :** écrire d’emblée « 5 étapes à la création, 4 à la modification ».

**C8.3 — Avoir le fichier d'identifiants local (non versionné, non servi par l'application)rophe de « Stage d’été »**  
Valeur stockée `Stage d'été` (apostrophe droite, CONTRACTS l. 35), libellé affiché au recruteur **« Stage d’été »** (apostrophe typographique). Le candidat, à l’étape Offre, voit la valeur brute `o.contractType`, donc potentiellement **« Stage d'été »**.  
**Correction proposée :** afficher partout le libellé (`label` ou une table de correspondance), jamais la valeur interne.

### C9. Points d’attention, sans en faire des défauts de libellé

- Les questions sont bien **limitées à l’offre** (éditeur, étape conditionnelle, message **« pour cette offre seulement »**, rejet serveur si l’identifiant ne correspond pas). Rien à signaler sur le principe ; il faudra quand même le prouver avec deux offres, ce que cette revue de code ne remplace pas.
- Couper l’interrupteur des prétentions **après coup** n’efface pas les montants déjà reçus : c’est le comportement actuel du serveur, à confirmer comme règle produit.
- Cette revue n’a pas vérifié en conditions réelles qu’une colonne `ask_salary_expectation` et qu’une table de questions existent déjà en base (aucune migration SQL trouvée dans les ressources). Si le serveur en cours n’a pas encore ces champs, l’UI peut afficher des contrôles que l’API refusera. À vérifier au moment des tests, sans toucher au serveur depuis cette revue.

---

## Méthode et limites

Revue statique des sources sur le PC de EL, le 30 novembre 2026 vers 23:50 (heure de Casablanca). Aucune modification des fichiers de l’application. Aucun mot de passe n’a été recherché ni recopié. Les libellés entre guillemets **« … »** sont repris tels quels depuis le JS/HTML (y compris les défauts d’encodage, décrits quand le fichier contient `U+FFFD` ou un « ? » littéral). Les corrections de la partie C restent des propositions.
