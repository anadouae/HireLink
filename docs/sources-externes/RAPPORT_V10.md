# HireLink — Rapport v10 : sources d'offres externes, fraîcheur, connexion, tests

Date : 29 novembre 2026. Branche `main` (5dbba35), environnement unique : frontend 5500, backend 8081,
base MySQL `hirelink`, phpMyAdmin 8090. Aucun commit, aucun push. Les modifications non commitées
déjà présentes dans le dépôt ont été conservées telles quelles.

## 1. Sauvegardes

- Base : `Desktop\HireLink-maj\v10\hirelink-avant-v10.sql` (mysqldump complet, 8,7 Mo), réalisé avant tout changement.
  Aucun changement de schéma (le profil `realdb` est en `ddl-auto=validate`), aucune suppression de données.
- Fichiers modifiés (état d'origine) : `Desktop\HireLink-maj\v10\sauvegarde-avant-v10\` (+ `_fichiers-nouveaux-v10.txt`).
- Deuxième passe (reprise de pagination Himalayas) : `Desktop\HireLink-maj\v10\sauvegarde-avant-v10b\`.

## 2. Modifications fichier par fichier

### Fichiers modifiés (11)

| Fichier | Changement |
|---|---|
| `backend/src/main/java/ma/ensat/hirelink/service/ExternalJobImportService.java` | Délai d'absence avant masquage propre à Himalayas (`himalayas.absence-hours`, 48 h ; 7 jours pour les autres sources). Dédoublonnage inter-sources pour HIMALAYAS / JAWB / ALWADIFA / TELETRAVAIL_MA (titre + entreprise normalisés, comparés aux offres déjà disponibles) : l'offre en double est ignorée et comptée en « doublons ». Mentions « Source : Himalayas », « Source : Jawb.ma », « Source : Alwadifa Maroc », « Source : Teletravail.ma ». L'éligibilité télétravail CONFIRMED / RESTRICTED / UNKNOWN fournie par le connecteur est respectée (Remote OK inchangé). |
| `backend/src/main/java/ma/ensat/hirelink/service/ExternalSourceCatalog.java` | Constantes JAWB, ALWADIFA, TELETRAVAIL_MA, DREAMJOB. Himalayas pilotée par `himalayas.enabled`. Sources en attente affichées « pending-authorization » ; Dreamjob toujours désactivée. Ancien constructeur conservé pour les tests. |
| `backend/src/main/resources/application.properties` | Bloc Himalayas (activé, API search + browse, pays MA, 120 pages max, 5 pages du flux général, 1,5 s entre requêtes, clé gratuite facultative `HIRELINK_HIMALAYAS_API_KEY`, contrôle horaire, 23 h minimum entre deux synchronisations, masquage après 48 h d'absence). Blocs Jawb / Alwadifa / Teletravail.ma désactivés. Fraîcheur : activée, 14 jours sans reconfirmation, contrôle toutes les 6 h. |
| `backend/src/main/resources/application-realdb.properties` | Himalayas activé ; Jawb, Alwadifa, Teletravail.ma désactivés. |
| `backend/src/test/resources/application.properties` | Himalayas, Jawb, Alwadifa, Teletravail.ma et fraîcheur désactivés pendant les tests. |
| `frontend/js/offer-card.js` | Lien de crédit vers la page Himalayas de l'offre ; puce « Non ouvert au Maroc » et ligne « Non ouverte (pays réservés par l'employeur) » pour les offres à restriction géographique. |
| `frontend/js/admin.js` | Libellés des rôles de source « public-competition » et « pending-authorization » (« En attente d'accord écrit de l'éditeur — aucune offre importée »). |
| `frontend/js/auth.js` | Si Google est configuré et que la page est ouverte sur `127.0.0.1`, redirection vers la même adresse en `localhost` (origine acceptée par Google). |
| `scripts/LANCER-BACKEND.bat` | Origine frontend par défaut `http://localhost:5500`. |
| `scripts/LANCER-FRONTEND.bat` | Affiche et propose `http://localhost:5500`. |
| `.gitignore` | Ajout : `*.err`, `_endpoint_probe*.json`, `e2e/*-run.txt`, `logs/`, `**/logs/`, `**/uploads/`, `**/cv-uploads/`, `*.bak`, `*.dump`, `*.sql.gz`, `*.sql.zip`, `sauvegarde-*/`, `HireLink-maj/`. |

### Nouveaux fichiers (13)

| Fichier | Rôle |
|---|---|
| `service/external/HimalayasJobConnector.java` | Import Himalayas : recherche par pays (`/jobs/api/search?country=MA`, pagination `page=N`) puis pages récentes du flux général (`/jobs/api`, pagination par jeton de page suivante). Arrêt propre sur 429 ou erreur ; reprise à la page interrompue au cycle suivant. Seuls les liens `https://himalayas.app/` sont acceptés ; `applicationLink` est conservé sans modification pour « Postuler ». Géographie : liste vide = monde entier (Maroc inclus, CONFIRMED) ; liste contenant le Maroc = CONFIRMED ; sinon RESTRICTED, jamais présentée comme ouverte au Maroc. Salaire en texte avec « par an / par mois / par semaine / par jour / par heure / période non précisée ». Date d'expiration Himalayas = date limite de candidature. |
| `service/HimalayasSyncJob.java` | Contrôle toutes les heures (premier contrôle 90 s après le démarrage) ; synchronise si la dernière synchronisation réussie date de plus de 23 h (rattrapage après redémarrage) ou si une lecture interrompue doit reprendre. |
| `service/ExternalOfferFreshnessJob.java` | Toutes les 6 h (150 s après le démarrage) : masque (jamais ne supprime) les offres externes dont la date limite est passée, non reconfirmées depuis 14 jours, ou publiées il y a plus de 180 jours ; réindexe le catalogue. |
| `service/external/ListingOnlyFeedConnector.java`, `RssFeeds.java` | Base des connecteurs « référencement minimal » (intitulé, employeur, lieu, date, lien) ; lecture XML sécurisée (DOCTYPE refusé) ; une requête au plus toutes les 10 min. |
| `service/external/JawbFeedConnector.java`, `AlwadifaFeedConnector.java`, `TeletravailMaFeedConnector.java` | Connecteurs prêts, désactivés tant qu'aucun accord écrit n'est reçu. Alwadifa reconnaît les concours (مباراة / مباريات). |
| `service/ListingFeedsSyncJob.java` | Synchronisation quotidienne avec rattrapage, uniquement pour les sources activées. |
| Tests : `HimalayasJobConnectorTest` (6), `HimalayasResumeTest` (1), `ListingOnlyFeedConnectorTest` (4), `ExternalOfferFreshnessJobTest` (1) | Géographie, liens, désactivation, reprise après 429, sécurité XML, masquage sans suppression. |

## 3. Himalayas — résultat

- Conditions de l'API (https://himalayas.app/terms, « Terms and Conditions for API Users ») :
  « You may use the API in personal and commercial integrations… You do not need to ask us first »,
  sous conditions : bouton Postuler avec `applicationLink` inchangé, crédit Himalayas visible avec lien,
  aucune redistribution (pas de flux, pas de données structurées JobPosting), cache et respect des limites,
  retrait des offres expirées. Toutes respectées.
- Première synchronisation (29/11/2026, 02:36–02:37, heure du Maroc) : 498 offres lues, **496 créées**, 2 doublons ignorés.
  La limite publique de requêtes (429) a été atteinte après 25 pages : la lecture s'est arrêtée proprement.
  Les pages suivantes sont reprises aux contrôles horaires suivants (Himalayas annonce 2 071 offres ouvertes au Maroc).
  Une clé API gratuite (60 requêtes/min) peut être ajoutée par la variable d'environnement `HIRELINK_HIMALAYAS_API_KEY`.
- Répartition : 399 offres ouvertes au Maroc (télétravail monde entier ou Maroc inclus), 97 réservées à d'autres pays
  (US 19, GR 10, BR 4, BE 4… et 28 multi-pays sans le Maroc).

## 4. Sources marocaines — conclusions juridiques

| Source | Clause citée | URL | Conclusion |
|---|---|---|---|
| Jawb.ma | « Toute reproduction, distribution ou utilisation sans autorisation est interdite. » (CGU §6). La page API propose un flux par entreprise pour sa propre page carrières ; « Le flux RSS général (/rss.xml…) propose les 50 annonces les plus récentes ». `robots.txt` interdit `/api/`. | https://jawb.ma/cgu, https://jawb.ma/api-recrutement | Non clairement autorisé : connecteur prêt et désactivé, demande d'autorisation rédigée. |
| Alwadifa Maroc | Pied de page « جميع الحقوق محفوظة » ; la page 673 (2012) propose seulement aux sites tiers un bandeau de titres : « لأصحاب المواقع و المنتديات … شريط أخبار … يمكن وضع هذا الكود ». | https://alwadifa-maroc.com/offre/show/id/673 | Non clairement autorisé pour un import : désactivé, demande rédigée. |
| Teletravail.ma | Le site se présente lui-même comme référenceur : « référence des offres d'emploi à distance publiées sur des sites tiers » ; rien n'autorise un tiers à réutiliser son flux. `robots.txt` interdit `/api/`. | https://teletravail.ma/conditions | Non clairement autorisé : désactivé, demande rédigée. |
| Dreamjob.ma | « La reproduction, intégrale ou partielle, des pages du site est autorisée uniquement pour un usage strictement personnel, privé et non commercial… Toute autre reproduction, vente, diffusion, adaptation ou publication… est interdite sans autorisation écrite préalable de Dreamjob.ma. » (§8) | https://www.dreamjob.ma/privacy-policy/ | Interdit sans accord écrit : aucun connecteur, demande rédigée. |

Les textes des demandes sont dans `docs/sources-externes/DEMANDES_AUTORISATION.md` (rien n'a été envoyé).

## 5. Offres visibles dans la recherche candidat (API 8081, `/api/v1/catalog/offers`)

Mesuré le 29/11/2026 après synchronisation.

| Source | Tous pays | MA | US | GB | FR | DE | CA |
|---|---|---|---|---|---|---|---|
| **Himalayas (nouvelles)** | **496** | **399** | 19 | 2 | 1 | 2 | 2 |
| Greenhouse | 250 | 0 | 0 | 0 | 0 | 0 | 0 |
| Lever | 84 | 0 | 0 | 0 | 0 | 0 | 0 |
| Ashby | 53 | 0 | 30 | 5 | 1 | 2 | 2 |
| Remote OK | 237 | 0 | 0 | 0 | 0 | 0 | 1 |
| Wadifa Info (concours) | 100 | 100 | 0 | 0 | 0 | 0 | 0 |
| HireLink (internes) | 109 | 109 | 0 | 0 | 0 | 0 | 0 |
| **Total** | **1 329** | **608** | 49 | 7 | 2 | 4 | 5 |

Offres supplémentaires réellement visibles : **+496** au total, dont **+399 pour un candidat au Maroc** (filtre MA par défaut).
Remote OK : +9 nouvelles offres à la synchronisation du jour. Ashby : 1 ancienne offre masquée par le contrôle de fraîcheur
(publiée il y a plus de 180 jours). Beaucoup d'offres Greenhouse / Lever n'ont pas de pays renseigné : elles apparaissent
en « tous pays » mais pas sous un filtre pays.

## 6. Les 7 corrections

| # | Sujet | État |
|---|---|---|
| 1 | Google OAuth 403 | Cause : l'origine de la page (souvent `http://127.0.0.1:5500`) n'est pas dans les « Origines JavaScript autorisées » du client OAuth. Le lanceur utilise désormais `http://localhost:5500` et `auth.js` redirige `127.0.0.1` vers `localhost`. **Réglage Google Cloud à faire par Douae** (voir § 7). |
| 2 | Connexion e-mail + mot de passe | Vérifiée : voir le fichier d'identifiants local (non versionné, non servi par l'application) avec le compte de démonstration `candidat@hirelink.ma` → 200, jeton délivré, rôle candidat. Aucun mot de passe modifié. |
| 3 | Concours Wadifa | Visibles et filtrables : `opportunityType=PUBLIC_COMPETITION&country=MA` → 100 ; `source=WADIFA_INFO` → 100 ; filtre « Concours publics » présent dans `app/candidate.html`. |
| 4 | Reprise des synchronisations après redémarrage | Remote OK et Wadifa : 60 s après le démarrage puis toutes les 12 h. Himalayas : contrôle horaire avec rattrapage si la dernière synchronisation date de plus de 23 h. Constaté au redémarrage : Remote OK (+9, 91 mises à jour), Wadifa (100 mises à jour), Himalayas (496). |
| 5 | Fraîcheur Greenhouse / Lever / Ashby | `ExternalOfferFreshnessJob` masque sans supprimer (date limite passée, 14 jours sans reconfirmation, plus de 180 jours). Premier passage : 1 offre masquée. |
| 6 | Tests sur base temporaire isolée | `scripts/TESTS-BACKEND-TEMP.ps1` crée des bases `hirelink_ci_tmp_*` jetables puis les supprime ; `hirelink` et `hirelink_test` ne sont jamais utilisées. |
| 7 | Préparation GitHub | `.gitignore` complété ; commandes ci-dessous (non exécutées). |

## 7. À faire par Douae — Google Cloud Console

1. https://console.cloud.google.com/ → « API et services » → « Identifiants » → client OAuth « Application Web »
   `429951680837-5mt85o8am7b095fq6f3b2do26bpp36ff.apps.googleusercontent.com`.
2. « Origines JavaScript autorisées » : ajouter `http://localhost` et `http://localhost:5500`
   (facultatif : `http://127.0.0.1:5500`). Aucune URI de redirection n'est nécessaire (connexion par fenêtre Google).
3. Enregistrer, attendre 5 minutes à quelques heures.
4. Si le message est « Erreur 403 : access_denied » : « Écran de consentement OAuth » → ajouter son adresse Gmail
   dans « Utilisateurs test », ou publier l'application en production (les champs de base ne demandent pas de validation).
5. Toujours ouvrir l'application par `http://localhost:5500` et faire Ctrl+F5.

## 8. Tests

- Suite complète via `scripts/TESTS-BACKEND-TEMP.ps1` (bases temporaires supprimées à la fin) :
  **405 tests, 0 échec, 0 erreur, 1 ignoré — BUILD SUCCESS** (environ 16 min).
- Ajout ensuite de `HimalayasResumeTest` ; tests ciblés relancés : 12 tests, 0 échec
  (HimalayasJobConnectorTest 6, HimalayasResumeTest 1, ListingOnlyFeedConnectorTest 4, ExternalOfferFreshnessJobTest 1).

## 9. Git (commandes à lancer soi-même, rien n'a été exécuté)

État : 268 changements (170 modifiés, 6 supprimés, 92 nouveaux), dont les travaux déjà présents avant cette version.
Fichiers supprimés à confirmer avant de committer : `Caahier des charges_Projet_Plateforme_de_gestion_du_recrutement_HireLink.pdf`,
`OcrController.java`, `OcrService.java`, `OcrServiceFileTest.java`, `scripts/smoke-b0-fat-jar.ps1`, `scripts/smoke-web-intl-fat-jar.ps1`.
Vérifier aussi que `README.md` et `docs/livraison-seance3-4/02_GUIDE_UTILISATION_ET_COMPTES_HireLink.docx` ne contiennent
que des comptes de démonstration.

```powershell
cd C:\Users\daurinia\Desktop\HireLink
git status
git diff --stat
# Pour garder le cahier des charges supprimé par erreur :
# git restore "Caahier des charges_Projet_Plateforme_de_gestion_du_recrutement_HireLink.pdf"
git add -A
git status
git commit -m "Sources externes : Himalayas, fraîcheur des offres, tests sur base temporaire"
git push origin main
```

voir le fichier d'identifiants local (non versionné, non servi par l'application) (secrets) reste ignoré par Git.

## 10. Ce qui tourne

| Service | Adresse | Processus |
|---|---|---|
| Frontend | http://localhost:5500 (espace candidat : http://localhost:5500/app/candidate.html) | `py -m http.server 5500` |
| Backend | http://localhost:8081/api/v1/health → 200 | Spring Boot (`LANCER-BACKEND.bat`, profil realdb, SMTP désactivé) |
| MySQL | localhost:3306, base `hirelink` | XAMPP |
| phpMyAdmin | http://localhost:8090/phpmyadmin/ | Apache XAMPP |

Pour arrêter un serveur, identifier le PID avec `netstat -ano | findstr :8081` (ou `:5500`) puis `taskkill /PID <pid> /F`.
