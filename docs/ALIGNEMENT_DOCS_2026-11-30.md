# Alignement de la documentation HireLink — 30/11/2026

Inventaire réalisé le 30/11/2026 (heure de Casablanca) d'après le code du dépôt `C:\Users\daurinia\Desktop\HireLink`. Aucune valeur de mot de passe n'est recopiée ici. Pas de commit, pas de dépôt distant, pas de modification de `hirelink.demo.enabled`, du mot de passe admin, du paiement technique, de V039 ni des tables `*_backup_v036`. La suite de tests Maven n'a pas été lancée. Le serveur sur le port 8081 n'a pas été relancé pour cette passe (travail d'après le code).

## 1. Ce qui correspond maintenant au code

Vérifié dans les sources, puis reporté dans les guides encore utilisés (README, `DOCUMENTATION_HIRELINK.md`, `docs/GUIDE_INSTALLATION_ET_TEST.md`, `docs/HIRELINK_INSTALL_WINDOWS.md`, `docs/ACTEURS_FONCTIONNALITES_REGLES.md`, `frontend/legal/conditions.html`, `docs/SCORE_COMPATIBILITE.md`, aides déjà à jour comme `frontend/help.html` et `docs/FORMULES_GRATUIT_PRO_2026-11-30.md`) :

- **Formules.** Entreprise : Gratuit (`ESSENTIEL`, 1 siège) et HireLink Pro (`PROFESSIONNEL`, 5 sièges). Candidat : Gratuit et Pro (`PERFORMANCE`). Les anciens codes `ACCES`, `PREMIUM` et `ENTREPRISE` sont lus comme ces formules. Plus de plafond public à 25 sièges. Un espace déjà au-delà de 5 conserve ses membres ; seules les nouvelles invitations sont refusées.
- **Score de compatibilité** : réservé au Pro (candidat et entreprise), d'après `PlanSettings`.
- **Rôles d'organisation.** `OWNER` affiché « Créateur », `RECRUTEUR` affiché « Recruteur », `HIRING_MANAGER` affiché « Accès limité ». Seul le Créateur invite, change un rôle, met en pause ou transfère le rôle de créateur. On n'invite ni un Créateur ni un Accès limité : seule l'invitation d'un Recruteur est proposée. Le rôle Accès limité n'est plus attribué ; les membres qui l'ont déjà le conservent. Un compte n'a qu'un seul espace actif.
- **Départements (présent dans le code au 30/11/2026).** Un recruteur sans département traite toutes les offres. Un recruteur rattaché à un département voit toutes les offres en cases colorées, avec cadenas sur les autres départements, et ne peut traiter que les siennes ; le Créateur traite tout. Un clic sur une case verrouillée ouvre l'offre en consultation ; le serveur refuse le traitement (`canTreatOffer` / `assertCanTreatOffer`). Cette passe n'a pas rejoué le parcours dans le navigateur.
- **Assistant de création d'offre.** En création : Poste, Conditions, Profil recherché, **Pipeline**, Publication. L'interrupteur « Demander ses prétentions au candidat » est à l'étape Conditions. Les questions au candidat (libellé + choix saisis un par un) sont dans Profil recherché, visibles uniquement pour cette offre.
- **Formulaire de candidature (code actuel de `apply-wizard.js`).** Offre (lecture : contrat, ville, mode de travail, rémunération) → CV → Lettre → Votre situation → Questions (si l'offre en a) → Envoi. Pas de choix du type de contrat, pas d'édition des compétences pendant la candidature, pas de mode de travail souhaité ni de case « déménager ». La disponibilité déjà saisie au profil n'est pas redemandée. Le champ des prétentions n'apparaît que si l'interrupteur est activé.
- **Pipeline par défaut.** SUBMITTED Reçues / Candidature reçue ; SCREENING Présélection / En cours d'examen ; SHORTLISTED Shortlist / Présélectionnée ; INTERVIEW Entretien / Entretien. Étapes personnalisées à la création et ensuite depuis le pipeline.
- **Paiement (libellés).** L'écran dit « paiement par carte ». Les guides courants ne présentent plus l'interface comme un « paiement simulé ». Aucun numéro de carte complet ni cryptogramme n'est à conserver. Le mécanisme technique de paiement du dépôt n'a pas été modifié.
- **Mots de passe de démo.** Ils ne sont plus affichés dans l'application. `GET /api/v1/prep/demo-accounts` renvoie une liste vide (d'après le code déjà en place). `docs/COMPTES_DE_TEST.md` conserve la mention « Mot de passe : voir le fichier d'identifiants local (non versionné, non servi par l'application). » `PlanTestAccountsSeeder.java` n'a pas été modifié.

## 2. Inventaire des fichiers

Légende : **mis à jour** = contenu aligné ou mots de passe d'exemple retirés ; **instantané daté** = rapport conservé, éventuellement précédé d'une ligne « État au 30/11/2026, certaines parties peuvent être dépassées » ; **non réécrit comme spécification courante**.

### Guides encore utilisés (mis à jour)

| Fichier | Ce qui était obsolète | Action |
|---|---|---|
| `README.md` | Colonne de mots de passe en clair ; « Owner » / « Hiring Manager » ; « cinq formules » ; prestataire « simulé » ; absence du compte admin de démo | Mis à jour : formules Gratuit / Pro, sièges 1 et 5, rôles, parcours, paiement par carte, comptes sans valeurs de mot de passe, admin de démo lorsque le seed s'exécute |
| `DOCUMENTATION_HIRELINK.md` | Encodage Windows-1252 ; parcours candidature trop court ; « paiement simulé » ; formules non à jour | Mis à jour et enregistré en UTF-8. *Incertitude :* une écriture interrompue a vidé le fichier ; il a été restauré depuis le dernier commit git du dépôt local, puis les corrections ont été réappliquées. D'éventuelles modifications locales non commitées antérieures à cette passe sur ce seul fichier peuvent avoir été perdues. |
| `docs/GUIDE_INSTALLATION_ET_TEST.md` | Mots de passe en clair (table et scénarios) ; Owner / Hiring Manager présentés comme le parcours courant ; exemple SMTP en clair ; invitation ou attribution d'un responsable du poste | Mis à jour : mention d'identifiants, rôles actuels, section 10 repositionnée comme rôle historique, plus proposé. Les étapes de connexion gardent la mention à la place de la valeur. |
| `docs/HIRELINK_INSTALL_WINDOWS.md` | Mots de passe en clair ; « Owner » ; exemple `set HIRELINK_REALDB_PASSWORD=` avec une valeur | Mis à jour : Créateur, comptes sans valeurs, variables `HIRELINK_REALDB_USERNAME` / `HIRELINK_REALDB_PASSWORD` (vide + renvoi vers le fichier d'identifiants local) |
| `docs/ACTEURS_FONCTIONNALITES_REGLES.md` | Complément cahier v4 : sièges 5/25 Accès/Premium, ancien formulaire, hiring manager / scorecard comme cible ATS | Mis à jour d'après le code du 30/11/2026. La section « pipeline exhaustif ATS » est clairement marquée comme référence historique non implémentée telle quelle. |
| `docs/COMPTES_DE_TEST.md` | Déjà conforme (mention, sans valeurs) | Laissé, mention conservée |
| `docs/FORMULES_GRATUIT_PRO_2026-11-30.md` | Déjà aligné sur `PlanSettings` | Laissé (source des formules) |
| `docs/GUIDE_TEST_FORMULES_ET_EXPERTS.md` | Déjà récent | Laissé |
| `docs/ACCES_BDD.md` | Mots de passe en clair dans la table des comptes | Valeurs retirées (mention). Rôles techniques de la table non tous relus à cette passe. |
| `docs/ADMIN_MFA_DEMO.md` | Mot de passe seed en clair | Valeurs retirées (mention) |
| `docs/TESTS_PRESENTATION.md` | Mots de passe en clair ; libellé « Responsable du poste » | Valeurs retirées ; libellé « Accès limité » dans la table. Le fichier disait déjà que le changement de rôle vers ce rôle et la scorecard ne sont plus proposés. Les scénarios détaillés de l'ancien parcours restent comme script historique. |
| `docs/HIRELINK_PROFESSOR_TEST_PLAN.md` | Mots de passe en clair ; « paiement simulé » ; Owner | Valeurs retirées ; « paiement par carte (aucun débit bancaire) » ; Créateur |
| `docs/SECURITE.md` | Exemples de secrets ; libellés à rafraîchir | Plus aucune valeur de mot de passe de démo. Des noms de classes / en-têtes cassés par un retrait trop large ont été rétablis d'après le dernier commit. |
| `docs/SCORE_COMPATIBILITE.md` | Ne disait pas que le score est réservé au Pro | Intro ajoutée |
| `docs/DEMARRER.md` | Phrase cassée autour de SMTP_OFF | Phrase rétablie |
| `docs/API.md` | Exemples de secrets / types d'entretien | Mentions d'identifiants et `interview : type` rétablis ou conservés |
| `frontend/legal/conditions.html` | « Performance » ; Essentiel / Professionnel / Entreprise (25 sièges) | Gratuit / Pro côté candidat ; Gratuit (1 siège) / HireLink Pro (5 sièges) côté entreprise |
| `frontend/help.html` | Déjà à jour (5 sièges, Créateur, formules) | Contrôlé, inchangé sur le fond (réparation d'un remplacement accidentel puis retour à l'état sain) |
| `postman/README.md` | Mots de passe d'exemple en dur | Les variables d'environnement pointent vers la mention / ne portent plus de valeur en clair |

### Générateurs et collections (mots de passe d'exemple retirés, contenu métier souvent ancien)

Ces fichiers ne sont pas devenus la spécification courante. Les valeurs de mot de passe ont été remplacées par `{{hl_password}}` ou par la mention d'identifiants, sans inventer un nouveau fichier d'identifiants.

- `docs/postman/gen_postman_v5.py` (vers les anciennes lignes 25, 28, 31, 34) et collections générées `docs/postman/HireLink_v5_api.postman_collection.json`, `HireLink_v5_lecture_seule.postman_collection.json`, `HireLink_CRUD_Seance4.postman_collection.json`
- `docs/livraison-seance3-4/_gen_pack_s3s4.py` (vers l'ancienne ligne 372 et les tableaux voisins), `00_LIRE_EN_PREMIER.txt`, `04_FICHE_ORALE_ANTI_SURPRISE.txt`
- `docs/cahier-des-charges/generate_cdc_v5_docx.py` et autres générateurs du dossier (valeurs retirées seulement)
- `docs/rapport/generate_rapport_v5_docx.py`, `docs/_gen_livrables_seance2.py`
- `postman/HireLink.postman_collection.json`, `postman/environments/HireLink.iso.environment.example.json`

Un `docs/cahier-des-charges/README.md` a été ajouté : les PDF v3, v4, v5, v6.3 et le PDF à la racine du dépôt sont des **versions historiques**. Le cahier PDF complet n'a pas été régénéré (il le sera une fois les parcours récents testés de bout en bout).

### Instantanés datés (conservés, non réécrits comme spécification)

Une ligne d'état au 30/11/2026 a été ajoutée en tête de :

- `docs/AUDIT_ADMIN_SECURITE_2026-11-30.md`
- `docs/AUDIT_BASE_OBSOLETE_2026-11-30.md`
- `docs/RAPPORT_COHERENCE_HIRELINK_2026-11-30.md`
- `docs/HIRELINK_PRODUCT_REALITY_AUDIT.md` (annonçait encore des sièges 5/25 comme « verified »)
- `docs/HIRELINK_GLOBAL_UX_FUNCTIONAL_AUDIT.md`
- `docs/checkout-wizard-3etapes/RAPPORT.md`
- `docs/PRICING_PAY_PER_VALUE.md` (proposition ancienne, plus la grille courante)

Les autres rapports `docs/HIRELINK_*_REPORT.md`, livraisons de séances, `e2e/live-results/*`, `load-kit` reports, matrices d'audit UI, résultats Newman, restent des instantanés. Leurs valeurs de mot de passe d'exemple ont été retirées là où le script les a trouvées. Ils n'ont pas été réécrits pour raconter le produit actuel.

Aucun fichier n'a été **supprimé** (pas de brouillon évidemment abandonné à retirer). Rien n'a été touché hors du dépôt HireLink.

### Fichiers volontairement non modifiés

- Sources Java et `application*.properties` (y compris `PlanTestAccountsSeeder.java` et le flag `hirelink.demo.enabled`)
- Tables `*_backup_v036`, dumps `backup-db`
- `frontend/js` (hors périmètre ; le code a seulement été lu)
- Proposition d'admin à 15 sections / 6 rôles, V039, test de charge : non lancés, non documentés comme en place

## 3. Remplacements d'exemples de mots de passe (chemins, jamais les valeurs)

Dans les guides courants, la valeur a été remplacée par la mention « voir le fichier d'identifiants local (non versionné, non servi par l'application) ». Dans les collections Postman, par `{{hl_password}}`.

Emplacements demandés, après correction (les numéros de ligne ont pu bouger) :

- `docs/GUIDE_INSTALLATION_ET_TEST.md` : exemple SMTP (`spring.mail.password=`) et exemple d'appel `POST /api/v1/auth/login` (l'ancien voisinage des lignes 98 et 723) ; table du §7 sans colonne de mot de passe
- `docs/postman/gen_postman_v5.py` : anciens identifiants vers les lignes 25, 28, 31, 34
- `docs/livraison-seance3-4/_gen_pack_s3s4.py` : ancien voisinage de la ligne 372
- Autres tables ou récits : `README.md`, `docs/HIRELINK_INSTALL_WINDOWS.md`, `docs/ACCES_BDD.md`, `docs/ADMIN_MFA_DEMO.md`, `docs/TESTS_PRESENTATION.md`, `docs/HIRELINK_PROFESSOR_TEST_PLAN.md`, `docs/RAPPORT_SEANCE3_SEANCE4.md`, `docs/REPONSE_ORALE_SEANCE3_SEANCE4.md`, et collections / rapports listés plus haut

Les fichiers `application*.properties` n'ont pas été modifiés. Lorsqu'un guide copiait un mot de passe MySQL local, la copie a été remplacée par le nom de variable (`HIRELINK_REALDB_PASSWORD`) ou par la mention.

## 4. Ce qui n'a pas été écrit comme « en place et testé »

Présent dans le code au 30/11/2026, décrit dans les guides courants comme logique du source, **mais pas rejoué de bout en bout dans cette passe** (à documenter plus finement dès qu'un test navigateur l'aura confirmé) :

- Recruteurs par département, cases colorées et cadenas, « voir tout / ne traiter que le sien » — à retester sur Atlas Digital une fois les trois profils créés
- Questions personnalisées visibles uniquement pour l'offre concernée (le code le dit ; la preuve à deux offres reste à faire)
- Interrupteur « Demander ses prétentions au candidat » (affichage + refus côté serveur d'un montant envoyé alors que l'interrupteur est coupé)
- Formulaire candidat nettoyé (le `apply-wizard.js` actuel correspond déjà à la description ci-dessus)
- Étape Pipeline pendant la création d'offre (présente dans `offer-wizard.js`, `STEPS_CREATE`)

**Espace expert complet** : non documenté comme terminé. Des éléments déjà vrais restent dans `docs/FORMULES_GRATUIT_PRO_2026-11-30.md` et `docs/GUIDE_TEST_FORMULES_ET_EXPERTS.md`. Un guide unique de l'espace expert est **à documenter dès que c'est en place et testé**.

**Cahier des charges PDF à jour** : à produire après ces tests, pas dans cette passe.

## 5. Incidents et points d'incertitude

1. Un premier script de retrait des mots de passe a aussi remplacé des mots courants trop courts (`post`, `type`, `token`, `root`, `POST`, `VARCHAR`, etc.), ce qui a abîmé temporairement des guides et des rapports. Les guides courants ont été réparés (contrôlés : plus de `type="` cassé dans `help.html` / `conditions.html`, plus de « 25 sièges », plus de « paiement simulé » dans le README et la documentation vivante). **Certains instantanés datés** (gros JSON Newman, résultats Postman de séance, quelques rapports d'audit ou d'agrégation) peuvent encore porter des traces de ce remplacement. Ils restent des clichés ; en cas de doute, s'appuyer sur le dernier commit git du dépôt local pour ces seuls fichiers de rapport.
2. `DOCUMENTATION_HIRELINK.md` a été restauré depuis git puis mis à jour (voir tableau).
3. Le comportement « en exécution » (port 8081, formulaire réel, cases département) n'a pas été revérifié dans le navigateur pendant cette passe.
4. `docs/modele-economique-hirelink.md` n'avait plus les anciens noms de formules de façon évidente ; il n'a pas reçu de bannière automatique.
5. Les fichiers déjà en cours d'édition par d'autres travaux sur ce PC (backend Java, pages `frontend/app`, éventuellement `docs/REVUE_FORMULAIRES_POSTULATION_2026-11-30.md`) n'ont pas été pris comme spécification, et le Java / JS applicatif n'a pas été modifié.

## 6. Lecture recommandée à partir d'ici

1. `docs/FORMULES_GRATUIT_PRO_2026-11-30.md`
2. `docs/ACTEURS_FONCTIONNALITES_REGLES.md`
3. `README.md`
4. `docs/GUIDE_INSTALLATION_ET_TEST.md` et `docs/HIRELINK_INSTALL_WINDOWS.md`
5. Ce fichier, pour le détail de l'inventaire
