# Étude : sources d'offres externes pour HireLink

**Date des vérifications :** 29 novembre 2026 (fuseau Africa/Casablanca).  
**Périmètre :** faisabilité d'ajouter des sites carrière d'employeurs connus, inventaire de sources d'offres gratuites, et recommandation de déduplication.  
**Méthode :** appels HTTP publics (pages carrière, flux JSON/RSS, `robots.txt`, API documentées) et lecture des documentations officielles. Les points non confirmés en direct sont marqués **non vérifié**.  
**Hors périmètre :** aucune modification du code, aucune activation, aucun envoi de demande d'autorisation, aucun service payant. Himalayas, Jawb, Alwadifa et Teletravail.ma restent tels quels. Jooble, Tavily et Serper ne sont pas proposés.

---

## 1. Sites carrière d'entreprises : faisabilité

### Résumé

Oui, une partie seulement est réaliste, et seulement via des connecteurs génériques par logiciel de recrutement, pas en scrapant chaque site.

Les connecteurs existants (Greenhouse, Lever, Ashby, registre d'entreprises en liste blanche, import quotidien, expiration, attribution) suffisent déjà pour les employeurs qui publient un flux JSON public. C'est le cas, vérifié ce jour, pour Airbnb et Stripe (API Greenhouse, 200 et 771 offres), Spotify (API Lever, 98 offres), l'entité technique de Decathlon (70 offres Greenhouse) et Inwi (flux JSON Teamtailor, 97 offres). Renault et OCP passent par Workday : l'endpoint JSON interne du site carrière a répondu (486 et 1 offre), mais ce n'est pas une API officielle destinée aux tiers, et des blocages automatiques ont déjà été signalés ailleurs. À n'envisager qu'avec prudence, à bas débit, et de préférence après accord.

En revanche, Maroc Telecom et Attijariwafa utilisent Cornerstone (CSOD), sans flux public utilisable. Orange Maroc s'appuie sur Phenom. Google, Microsoft, Amazon, CDG et Royal Air Maroc ont des dispositifs maison, des concours ou pas de tableau d'offres unique. Pour ces cas, un collecteur HTML par site serait fragile, souvent contraire aux conditions d'usage, et ne colle pas à l'architecture actuelle.

La bonne approche : un connecteur par ATS, paramétré par le identifiant public de l'entreprise (comme aujourd'hui), limité au titre, employeur, lieu, date et lien d'origine, avec synchronisation quotidienne, déduplication et attribution. Effort estimé : trois à cinq jours pour le premier lot (Greenhouse, Lever, Teamtailor), trois à cinq jours de plus pour un connecteur Workday prudent. Les sites sans API publique restent hors lot, sauf partenariat.

### Approche technique (architecture actuelle)

HireLink dispose déjà de :

- l'interface `ExternalJobConnector` et le socle `AbstractAtsJobConnector` (appel GET JSON, isolation des erreurs par board) ;
- le registre `ExternalBoardRegistry`, chargé depuis une liste blanche JSON (`provider`, `boardKey`, `companyName`, `enabled`) ;
- l'import persistant, la fraîcheur des offres et l'attribution.

Il faut donc **étendre la liste blanche et ajouter un connecteur par ATS**, pas un collecteur par entreprise.

| ATS | Flux public | Adaptation HireLink |
| --- | --- | --- |
| Greenhouse | Oui, API officielle sans clé : `https://boards-api.greenhouse.io/v1/boards/{jeton}/jobs` | Déjà en place : activer les jetons dans la liste blanche |
| Lever | Oui, API publique : `https://api.lever.co/v0/postings/{slug}?mode=json` | Déjà en place : ajouter le slug |
| Ashby | Oui (connecteur existant, non exercé sur cet échantillon) | Déjà en place |
| Teamtailor | Oui, flux JSON Feed sur le site carrière : `https://{hote}/jobs.json` (constaté chez Inwi). L'API officielle Teamtailor, elle, exige une clé employeur | Nouveau connecteur générique, même modèle que Greenhouse |
| SmartRecruiters | API officielle documentée, sans authentification pour les offres publiques : `https://api.smartrecruiters.com/v1/companies/{id}/postings` | Nouveau connecteur possible, mais les identifiants testés (Orange, loreal) ont renvoyé 0 offre : il faut le bon identifiant employeur |
| Workday | Endpoint JSON non documenté pour les tiers : `POST /wday/cxs/{tenant}/{site}/jobs`. A répondu aujourd'hui pour OCP et Renault | Connecteur spécifique (POST, pagination par 20, pas le socle GET actuel). Statut juridique fragile |
| Cornerstone, Phenom, Oracle HCM, sites maison | Pas de flux public vérifié | Ne pas scraper |

Champs à importer, comme pour les flux listing-only déjà prévus : titre, employeur, localisation, date, lien original. Synchronisation quotidienne, déduplication, masquage des offres disparues, attribution visible.

### Contraintes d'accès et juridiques

- **API officielles (Greenhouse, Lever, SmartRecruiters)** : conçues pour afficher les offres publiques. Respecter un débit raisonnable. L'API Greenhouse est documentée comme publique pour les lectures. `robots.txt` de `boards-api.greenhouse.io` n'interdit que `/embed/`. Celui de `jobs.lever.co` autorise `User-agent: *` / `Allow: /`. Celui de `api.smartrecruiters.com` interdit `/` à tous les agents sauf `LinkedInBot` : l'API reste documentée, mais ce signal incite à un usage prudent et non agressif.
- **Teamtailor `/jobs.json`** : flux public constaté sur le site Inwi, pas une API multi-entreprises. À n'utiliser qu'en listing + attribution, après lecture des conditions Teamtailor (non relues en intégralité ici).
- **Workday** : ce n'est pas une API publiée pour les agrégateurs. Le JSON a fonctionné aujourd'hui sans défi Cloudflare pour OCP et Renault, mais des blocages (code 429, contrôle automatique) ont été rapportés récemment sur d'autres tenants. Les conditions Workday et celles de l'employeur peuvent interdire l'accès automatisé non autorisé. Recommandation : ne pas activer sans accord, ou à tout le moins à très bas débit et en listing seulement.
- **Cornerstone, Phenom, pages maison** : pages parfois protégées (Cloudflare sur `careers.ocpgroup.ma` et le site institutionnel Attijariwafa). Pas de flux réutilisable vérifié. Le scrapage HTML n'est pas recommandé.
- **Données personnelles** : les flux d'offres publiques ne portent en principe pas de données de candidats. Ne stocker que les champs d'annonce.

### Recommandation et effort

**Premier lot (faisable, 3 à 5 jours) :** Airbnb, Stripe, Decathlon Technology (Greenhouse), Spotify (Lever), Inwi (Teamtailor). Réutilise presque tout le code existant.

**Deuxième lot (possible sous réserve, 3 à 5 jours) :** connecteur Workday générique pour Renault et OCP, seulement après arbitrage juridique, avec limite d'appels et champ listing-only.

**Hors lot, sauf accord écrit :** Maroc Telecom, Attijariwafa, Orange Maroc, CDG, Royal Air Maroc, Bank of Africa, Capgemini, CGI, Dell, Google, Microsoft, Amazon, L'Oréal, site carrière général Decathlon. Pas de collecteur HTML dédié.

**Risques :** changement ou fermeture d'un endpoint ; blocage Workday ; conditions d'un employeur plus strictes que l'API de l'ATS ; doublons avec Himalayas ou d'autres flux (voir section 3).

### Tableau des entreprises échantillonnées

Vérifications du 29 novembre 2026. « API publique » = flux JSON ou API de board réellement obtenu (ou échec explicite) lors de cette étude.

| Entreprise | ATS / plateforme | API ou flux public | Verdict robots / conditions | URLs sources |
| --- | --- | --- | --- | --- |
| OCP | Workday (vérifié : `ocpgroup.wd103.myworkdayjobs.com`) | Oui, endpoint cxs, 1 offre listée. Le site `careers.ocpgroup.ma` a renvoyé 403 Cloudflare | Endpoint non officiel pour les tiers. Page vitrine bloquée aux robots automatiques ce jour | https://ocpgroup.wd103.myworkdayjobs.com/en-US/ocpcareers — https://careers.ocpgroup.ma/en |
| Maroc Telecom (IAM) | Cornerstone OnDemand (vérifié : `iam.csod.com`) | Non (aucune liste JSON publique constatée) | Pas de flux réutilisable vérifié. Ne pas scraper | https://iam.csod.com/ux/ats/careersite/4/home/?c=iam — https://www.iam.ma/groupe-maroc-telecom/carrières |
| Attijariwafa bank | Cornerstone OnDemand (vérifié : `recrutement.attijariwafa.com` redirige vers `attijariwafabank.csod.com`) | Non | Idem CSOD. `robots.txt` du domaine de redirection : **non vérifié** (HTTP 521) | https://recrutement.attijariwafa.com — https://attijariwafabank.csod.com/ux/ats/careersite/4/home?c=attijariwafabank |
| Bank of Africa | Jobzyn évoqué par des sources secondaires ; page entreprise Jobzyn testée en 404. Site corporate `bankofafrica.ma` sans ATS détecté | Non vérifié | Pas de flux public confirmé. À recontacter / à inspecter manuellement | https://www.bankofafrica.ma — https://www.jobzyn.com/fr/companies/bank-of-africa (404 ce jour) |
| Royal Air Maroc | Pas de site carrière ATS unique. Concours souvent publiés sur emploi-public.ma ; filiales Atlas Multiservices / Atlas On Line | Non | Recrutement institutionnel / concours, pas un board JSON | https://www.emploi-public.ma/ — https://corpo.royalairmaroc.com/ams |
| Renault (Maroc inclus) | Workday (vérifié : `alliancewd.wd3.myworkdayjobs.com/renault-group-careers`) | Oui, cxs, 486 offres | Même réserve juridique Workday que pour OCP | https://alliancewd.wd3.myworkdayjobs.com/renault-group-careers — https://www.renaultgroup.com/carrieres-renault/ |
| Stellantis (Kénitra) | Site `careers.stellantis.com` (200). Un hôte Workday existe, mais le slug testé a renvoyé 404 | Non vérifié (slug Workday non confirmé) | Ne pas activer tant que le flux n'est pas identifié | https://careers.stellantis.com/ |
| CDG | Site institutionnel `cdg.ma`, pas d'ATS détecté | Non | Page informative ; candidature souvent par voie interne / courriel (sources secondaires) | https://www.cdg.ma/fr/pourquoi-choisir-le-groupe-cdg |
| Inwi | Teamtailor (vérifié : `jobs.inwi.ma`) | Oui, `https://jobs.inwi.ma/jobs.json`, 97 offres, une seule page | Flux public du site carrière. Relire les CGU Teamtailor avant activation | https://jobs.inwi.ma/ — https://jobs.inwi.ma/jobs.json |
| Orange Maroc | Phenom (vérifié sur `orange.jobs`) | Non (identifiant SmartRecruiters `Orange` : 0 offre) | Portail Phenom, pas d'API tierce documentée. Ne pas scraper | https://orange.jobs/fr/fr/afrique-moyen-orient/maroc |
| Capgemini Maroc | Page carrière groupe (200). ATS précis **non vérifié** (souvent Phenom ou SuccessFactors, non confirmé ici) | Non | Pas de flux identifié | https://www.capgemini.com/careers/ — recherche d'emplois : https://www.capgemini.com/careers/join-capgemini/job-search/ |
| CGI Maroc | Page carrière groupe (200). URL Maroc testée en 404. ATS **non vérifié** | Non | Pas de flux identifié | https://www.cgi.com/en/careers |
| Dell | Oracle HCM / Candidate Experience (vérifié : redirection de `jobs.dell.com`) | Non vérifié (REST public non testé avec succès) | Portail Oracle, pas d'API boards du type Greenhouse | https://jobs.dell.com/ — https://enterpriseplatform.dell.com/hcmUI/CandidateExperience/en/sites/careers |
| Google | Site maison (`careers.google.com` → `google.com/about/careers/applications/`) | Non | Pas d'API de board tierce constatée | https://careers.google.com/ |
| Microsoft | Portail maison ; signatures Eightfold (et mentions SuccessFactors) dans la page | Non | Pas de flux boards public constaté | https://jobs.careers.microsoft.com/ — https://apply.careers.microsoft.com/careers |
| Amazon | Site maison `amazon.jobs` | Non | Pas de flux boards public constaté | https://www.amazon.jobs/ |
| Airbnb | Greenhouse (API vérifiée, liens `gh_jid`) | Oui, 200 offres | API officielle Greenhouse, lecture publique | https://careers.airbnb.com/ — https://boards-api.greenhouse.io/v1/boards/airbnb/jobs |
| Stripe | Greenhouse (API vérifiée) | Oui, 771 offres | Idem Greenhouse | https://stripe.com/jobs — https://boards-api.greenhouse.io/v1/boards/stripe/jobs |
| Spotify | Lever (vérifié : `jobs.lever.co/spotify` et API) | Oui, 98 offres | API publique Lever | https://jobs.lever.co/spotify — https://api.lever.co/v0/postings/spotify?mode=json — https://www.lifeatspotify.com/ |
| Decathlon (pôle technologique) | Greenhouse, jeton `decathlontechnology` | Oui, 70 offres | API officielle Greenhouse. Le site général `jobs.decathlon.com` n'a pas pu être lu (erreur SSL) : **non vérifié** pour le board grand public | https://boards-api.greenhouse.io/v1/boards/decathlontechnology/jobs — https://job-boards.eu.greenhouse.io/decathlontechnology/ |
| L'Oréal | `careers.loreal.com` (200). SmartRecruiters `loreal` : 0 offre. Avature évoqué par des sources secondaires, **non vérifié** en direct | Non | `robots.txt` interdit `/search-jobs` et variantes. Ne pas moissonner la recherche | https://careers.loreal.com/ — https://careers.loreal.com/robots.txt |

Documentation ATS utile :

- Greenhouse Job Board API : https://developers.greenhouse.io/job-board.html (également référencée via https://docs.greenhouse.io/job-board.html)
- SmartRecruiters Posting API : https://developers.smartrecruiters.com/docs/posting-api — https://developers.smartrecruiters.com/reference/v1listpostings

---

## 2. Sources d'offres gratuites (hors sources déjà retenues)

Himalayas, Jawb, Alwadifa et Teletravail.ma ne sont pas rediscutées ici. Jooble, Tavily et Serper ne sont pas proposés.

### Liste courte, à lire à voix haute

Les meilleures pistes gratuites et structurées sont surtout internationales, pas les grands portails marocains.

1. **Jobicy** — API JSON gratuite, sans clé, qui autorise explicitement la réutilisation dans un produit à condition de créditer Jobicy et de renvoyer vers l'URL d'origine. Offres à distance, couverture internationale. Premier lot lu : 100 offres, d'autres pages existent.
2. **Remote OK** — API JSON gratuite (`https://remoteok.com/api`), sans clé. L'usage est accepté si chaque offre cite Remote OK et renvoie vers son URL, avec un lien suivi (pas de `nofollow`). Logo interdit sans accord écrit.
3. **We Work Remotely** — flux RSS officiel vérifié, offres à distance. Conditions précises de réutilisation commerciale **non relues en intégralité** : à confirmer avant activation.
4. **USAJobs** — API officielle du gouvernement américain, gratuite après inscription (appel sans clé : 401). Utile en complément international, peu centrée sur le Maroc.
5. **Emploi-public.ma** — portail officiel des concours et emplois publics au Maroc, page d'accueil vérifiée. Aucun flux JSON/RSS public n'a été trouvé. Forte valeur locale : préparer une demande de référencement limité (titre, employeur, lieu, date, lien), sans collecter la page.
6. **ReliefWeb (emplois humanitaires)** — documentation d'une API officielle (désormais en v2, avec `appname` préapprouvé). L'ancienne v1 a renvoyé 410, la v2 un 403 sans identifiant approuvé. Pertinent pour l'Afrique, mais accès à demander, et les conditions générales du site restent restrictives sur la réutilisation commerciale.

**France Travail (API Offres d'emploi v2)** serait en principe gratuite après inscription, mais une fiche data.gouv.fr indique que l'API n'est plus exposée publiquement le temps d'une revue des usages. De plus, la licence voir le fichier d'identifiants local (non versionné, non servi par l'application) notamment d'afficher tout le contenu fourni, de citer la source et d'interroger l'API au moins toutes les 24 heures. À ne pas activer tant que l'accès n'est pas rouvert et que la licence n'est pas relue en entier.

### Non recommandé

- **Remotive** : l'API publique a bien répondu, mais l'avis juridique du flux interdit de soumettre ses offres à des sites tiers (y compris Google Jobs et LinkedIn) et renvoie vers une API privée payante pour un usage étendu. Peu compatible avec un tableau d'offres HireLink.
- **Arbeitnow** : flux JSON gratuit constaté, mais usage commercial non clairement autorisé (contact et éventuel tarif demandés ; conditions générales restrictives). Couverture surtout européenne.
- **Rekrute, Emploi.ma, Marocannonces, Optioncarrière, Africawork, Novojob, Educarriere, Emploi.sn, Jobartis, Anapec** : aucun flux public gratuit vérifié. Plusieurs pages sont protégées ou inaccessibles automatiquement. Ce sont des portails commerciaux ou institutionnels : le moissonnage HTML n'est pas une voie saine.
- **Adzuna** : documentation développeur en ligne, mais accès par clé, quotas et conditions commerciales. Ce n'est pas un flux ouvert illimité.
- **The Muse** : l'ancien point d'API publique testé a renvoyé 404.
- **Carrières ONU, Banque mondiale, BAD** : pas d'API boards simple. La Banque mondiale est sur Cornerstone, comme Maroc Telecom. Pages parfois bloquées.
- **EURES** : URL d'API testée introuvable (404). Accès institutionnel à instruire à part, non prêt.
- Moissonnage des sites carrière sans flux (CSOD, Phenom, pages maison).

### Détail vérifié des sources examinées

| Source | Gratuit ? | Flux / API | Couverture | Restrictions constatées | URL |
| --- | --- | --- | --- | --- | --- |
| Jobicy | Oui, sans clé | JSON, `jobCount=100` + pages suivantes. Nouveau point unifié annoncé : `https://jobicy.com/api/jobs` | Remote, international | Crédit Jobicy + bouton / lien vers l'URL d'origine | https://jobicy.com/api/v2/remote-jobs — https://jobi.cy/apidocs |
| Remote OK | Oui, sans clé | JSON `https://remoteok.com/api` (+ RSS annoncé) | Remote, international | Lien suivi vers l'offre Remote OK + mention de la source. Pas le logo sans accord | https://remoteok.com/api — https://remoteok.com/faq — https://remoteok.com/legal |
| We Work Remotely | Oui (RSS) | RSS vérifié (200) | Remote, international | CGU de réutilisation **non vérifiées en détail** | https://weworkremotely.com/remote-jobs.rss |
| Remotive | API publique gratuite, très limitée ici (16 offres lues) | `https://remotive.com/api/remote-jobs` | Remote | Interdit de pousser les offres vers des sites tiers ; attribution obligatoire ; max. environ 4 appels/jour ; offre privée payante | https://remotive.com/api/remote-jobs — https://remotive.com/api-documentation |
| Arbeitnow | API affichée comme gratuite, sans clé | `https://www.arbeitnow.com/api/job-board-api` | Surtout Europe (et un pendant Royaume-Uni) | Lien retour exigé ; révocation possible ; usage commercial à clarifier par écrit | https://www.arbeitnow.com/api/job-board-api — https://www.arbeitnow.com/blog/job-board-api — https://www.arbeitnow.com/terms |
| USAJobs | Oui après création de clé | API officielle ; 401 sans clé (vérifié) | Emplois fédéraux américains | Inscription et conditions officielles à respecter | https://developer.usajobs.gov/ — https://data.usajobs.gov/api/search |
| France Travail | Gratuit en principe, accès actuellement incertain | API Offres d'emploi v2, OAuth, inscription sur francetravail.io | France | API signalée comme n'étant plus exposée publiquement (data.gouv.fr). Licence exigeante (contenu intégral, citation, synchro 24 h, pas de revente d'offres) | https://francetravail.io/data/api/offres-emploi — https://www.data.gouv.fr/dataservices/api-offres-demploi |
| ReliefWeb | API documentée comme gratuite, accès sur demande | v2 : `https://api.reliefweb.int/v2/jobs` (403 sans `appname` approuvé ; v1 : 410) | Emplois humanitaires, y compris Afrique | `appname` à faire approuver ; respect des droits de la source d'origine ; CGU du site plutôt non commerciales | https://apidoc.reliefweb.int/ — https://reliefweb.int/help/api — https://reliefweb.int/terms-conditions |
| Emploi-public.ma | Consultation publique | Pas de flux structuré trouvé | Concours et emplois publics au Maroc | Demander un référencement autorisé, listing seulement | https://www.emploi-public.ma/ |
| Adzuna | Documentation en ligne ; pas un flux ouvert sans compte | Portail développeur (200) | Agrégateur international | Clé, quotas et contrat typiques d'un API partenaire | https://developer.adzuna.com/ |
| The Muse | Ancienne API publique introuvable ce jour | 404 sur `https://www.themuse.com/api/public/jobs?page=0` | — | Non utilisable en l'état | — |
| Rekrute / Emploi.ma / Optioncarrière / Africawork / Novojob / Educarriere / Jobartis / Emploi.sn / Anapec | Pas d'API gratuite vérifiée | Pages HTML, parfois 403, 404, ou erreur SSL | Maroc / Afrique | Moissonnage non recommandé | Voir les domaines officiels de chaque portail |
| ONU / Banque mondiale / BAD | Pas d'API boards simple | Banque mondiale : Cornerstone (vérifié). BAD : 403 Cloudflare. ONU : page HTML | Institutions, y compris Afrique | Pas d'activation immédiate | https://careers.un.org/ — https://worldbankgroup.csod.com/ — https://www.afdb.org/en/about-us/careers |
| EURES | Non prêt | URL d'API testée : 404 | Union européenne | À instruire via le canal officiel, pas maintenant | — |

---

## 3. Déduplication des offres

### Ce que fait déjà HireLink

Dans `ExternalJobImportService` :

1. **Clé exacte par source** : contrainte unique MariaDB `(source, external_id)`. Une même offre synchronisée à nouveau met à jour la ligne, elle n'est pas recréée.
2. **Doublon dans le même lot** : même `externalId` ignoré.
3. **Doublon entre sources**, uniquement pour Himalayas, Jawb, Alwadifa et Teletravail.ma : empreinte exacte « intitulé + employeur » après normalisation (`TextMatcher.fold`, ponctuation retirée). Si une autre source a déjà la même empreinte, l'offre est comptée en doublon et n'est pas importée.
4. Pas de nettoyage d'URL, pas de lieu dans l'empreinte, pas de comparaison floue.

C'est solide pour une source ATS unique. Cela devient insuffisant dès que la même offre arrive à la fois d'un board Greenhouse, d'Himalayas et d'un flux remote, avec un titre ou un nom d'entreprise légèrement différents.

### Approches connues

- **Identifiant de source + URL canonique** (retrait des paramètres de suivi, unification http/https, hôte en minuscules) : capte les copies évidentes.
- **Empreinte normalisée titre + entreprise + lieu** : capte la même offre publiée sur plusieurs sites.
- **Comparaison floue** (Jaro-Winkler, trigrammes) **après filtrage** par entreprise et fenêtre de dates : capte les variantes de titre, à condition de ne pas comparer tout à tout.
- **MinHash / SimHash** sur le texte de l'annonce : utile à plus grand volume ; plus lourd à caler.
- **Similarité par embeddings** : puissant mais coûteux, et trop pour le volume actuel. À écarter pour l'instant.

### Outils

- **Apache Commons Text** (`JaroWinklerSimilarity`, etc.) : bibliothèque Java, sans service payant, adaptée à Spring Boot / Java 21.
- **java-string-similarity** : alternative Java légère.
- **Index unique et colonnes normalisées dans MariaDB** : déjà le bon socle ; un index sur l'empreinte suffit. Le plein-texte MariaDB n'est pas nécessaire pour ce dédoublonnage.
- **dedupe** (bibliothèque Python open source) et l'offre commerciale associée : pertinents en Python, pas natifs dans HireLink, et un service payant n'est pas souhaité.
- **Python Record Linkage Toolkit** et **Splink** (couplage probabiliste, souvent DuckDB ou Spark) : excellents pour de gros référentiels, disproportionnés ici, et hors stack Java.
- **Zingg** : résolution d'entités plutôt orientée Spark, trop lourd.

### Ce que publient les grands agrégateurs

Les algorithmes internes d'Indeed et de LinkedIn **ne sont pas publics**. On ne peut pas affirmer leur recette exacte.

En revanche, Google documente, pour Google for Jobs, l'usage du schéma `JobPosting` : une **URL canonique** unique par offre, et un **`identifier` stable** (identifiant employeur / requisition) qui ne doit pas être réutilisé pour un poste différent, y compris un autre lieu. Source : documentation officielle Google Search Central, « Job posting structured data » (https://developers.google.com/search/docs/appearance/structured-data/job-posting).

### Recommandation pour HireLink

Pas besoin d'outil externe ni de service payant. Il faut renforcer, en Java, ce qui existe déjà, en trois couches.

D'abord, conserver la clé `(source, external_id)` et y ajouter une URL d'origine normalisée, pour intercepter les copies exactes. Ensuite, généraliser l'empreinte déjà en place — intitulé et employeur normalisés — en y ajoutant le lieu, et l'appliquer à toutes les sources, pas seulement aux quatre flux récents. Enfin, pour les cas restants, comparer les titres de façon approximative (Jaro-Winkler via Apache Commons Text), mais seulement à l'intérieur de la même entreprise et d'une courte fenêtre de dates, afin d'éviter les faux jumeaux. On affiche de préférence le lien de candidature officiel de l'employeur. Les méthodes par embeddings, Splink ou dedupe pourront attendre un volume bien plus élevé.

Effort indicatif : deux à quatre jours pour étendre l'existant, avec des tests sur des paires connues (par exemple une offre Stripe vue à la fois via Greenhouse et via un flux remote).

---

## Décisions ouvertes (rien n'a été activé)

- Activer le premier lot de sites carrière (Airbnb, Stripe, Spotify, Decathlon Technology, Inwi) ?
- Demander un avis ou un accord avant tout connecteur Workday (Renault, OCP) ?
- Préparer une demande de référencement auprès d'emploi-public.ma ?
- Activer Jobicy et Remote OK, avec attribution et lien d'origine conformes à leurs conditions ?
- Étendre dès maintenant la déduplication inter-sources à toutes les origines, y compris le lieu et une comparaison floue bornée ?

Aucune de ces actions n'a été lancée. Ce fichier est uniquement un rapport d'étude.
