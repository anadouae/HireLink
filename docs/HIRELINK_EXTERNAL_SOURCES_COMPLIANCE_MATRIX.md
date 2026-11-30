# HireLink — Matrice de conformité des sources d'offres externes


Note : source de démonstration retirée. Les mentions historiques ci-dessous décrivent un état antérieur.
**Date :** 2026-11-14  
**Périmètre :** recherche documentaire + sondes HTTP publiques de recherche (hors écriture `hirelink`)  
**Principe :** une API technique publiquement accessible **n'équivaut pas** à une autorisation juridique de republication multi-employeur.

> **Mise à jour opérationnelle :** l'API Wadifa Info expose `GET /api/v1/concours?lang=fr&limit=…`, une réponse `{attribution, generated, count, items}` et jusqu'à 2 000 concours ouverts. Chaque item fournit `id`, `grade`, `employer`, `published`, `deadline`, `url` et `official_notice`. Au dernier contrôle, `count=100`; la licence CC BY 4.0 exige une attribution cliquable vers `url`, une mise en cache et au plus une requête par minute. La projection HireLink conserve `url` comme origine et `official_notice` comme lien de candidature. Remote OK reste activé avec attribution et lien original; l'éligibilité Maroc inconnue reste explicitement inconnue.

| Source examinée | Interface observée | Modalité sûre retenue |
|---|---|---|
| Jawb | Aucun RSS à `/feed/` (404); `robots.txt` interdit `/api/` aux crawlers, sans licence de republication identifiée | Pas d'import automatisé sans API/flux partenaire et autorisation écrite |
| Alwadifa Maroc | Sitemap public et pages mélangeant concours ouverts, résultats et actualités; aucun RSS/API ni licence de republication identifiés | Pas de crawl de pages ni de reprise de contenu sans flux/accord officiel |
| Dreamjob | RSS WordPress public; catégories et extraits incluent aussi articles, concours et contenus éditoriaux | Le RSS peut servir de piste de détection; pas de republication persistante sans autorisation explicite. Exiger filtrage des offres d'emploi ouvertes, et exclure concours/résultats/articles |
| Teletravail.ma | Flux JSON Feed public `/flux/emplois.json`, pagination via `next_url`, 60 éléments/page; `/api/` est interdit dans `robots.txt` | Utiliser uniquement le flux public documenté, jamais `/api/`; obtenir une autorisation de réutilisation pour l'import persistant |
| Himalayas | API JSON publique avec curseur `nextCursor`; les conditions du site limitent la copie à un usage personnel/non commercial et interdisent l'affichage public et le miroir | Pas de republication HireLink sans licence/accord distinct |
| Greenhouse | Job Board API anonyme; documentation décrit les pages carrières de l'employeur | Pas d'agrégation cross-employeur sans autorisation écrite des ayants droit |
| Lever | API de postes publiés; documentation décrit un job site d'entreprise et précise que les postes publiés sont visibles publiquement | Visibilité publique n'établit pas une licence de republication; pas d'agrégation sans permission |
| Ashby | API de postes publiés, documentée pour alimenter la page carrière de l'organisation | Pas d'agrégation cross-employeur sans autorisation écrite |

Légende statut : **ACTIF sous conditions communiquées** · **À CONFIRMER** · **NON AUTORISÉ** · **INDISPONIBLE**

---

## Synthèse exécutive

| Source | Couverture MA | Clé | Republication agrégateur | Statut |
|---|---|---|---|---|
| Wadifa Info | Concours publics marocains | Non | CC BY 4.0, attribution et lien | **ACTIF sous conditions** |
| Jooble (`ma.jooble.org`) | Prioritaire (domaine MA) | Oui (par pays) | API destinée aux portails ; ToS site limitent copie sans accord écrit | **À CONFIRMER** (clé + ToS API) |
| Greenhouse Job Board API | Faible (boards employeurs mondiaux) | Non (GET) | Docs = site carrière employeur ; agrégation multi-boards | **À CONFIRMER** |
| Lever Postings API | Partielle (ex. Yassir MENA) | Non (GET) | Docs = job site employeur ; usage tiers non clarifié | **À CONFIRMER** |
| Ashby Job Postings API | Faible | Non (GET) | Docs = peupler le site carrière de **l'organisation** | **À CONFIRMER** |
| RemoteOK | Non (remote international) | Non | Attribution et lien d'origine conservés; conditions communiquées par l'utilisateur | **ACTIF sous conditions** |
| MAROC_EMPLOI (classpath) | Démo locale | N/A | **Données d'exemple** — exclus du catalogue public | **NON AUTORISÉ** (pas une vraie source) |
| Rekrute / Emploi.ma / ANAPEC | Oui | Pas d'API officielle HireLink | Scraping / APIs tierces non officielles | **NON AUTORISÉ** (sans partenariat) |
| Writ / JobDataFeeds / scrapers | Variable | Commercial | Tiers, pas partenaires HireLink | **INDISPONIBLE** / hors scope |

**Constat Maroc :** Wadifa Info est activé pour les concours publics sous CC BY 4.0; le premier flux a renvoyé zéro annonce. Les offres privées locales restent limitées tant qu'un partenariat ou une autorisation de republication n'est pas établi. Ne pas inventer d'annonces pour « remplir » le catalogue.

---

## 1. Jooble (priorité Maroc)

| Critère | Détail |
|---|---|
| Site / docs | https://ma.jooble.org/api/about · https://help.jooble.org (REST API) |
| Pays | Clé **par domaine régional** ; MA = `ma.jooble.org` |
| Auth | Clé API dans l'URL `POST /api/{key}` |
| Quotas | Plan gratuit documenté : **100 req/jour/clé** (reset UTC) ; HTTP 429 |
| Republication | Page API : destinée aux webmasters/portails pour republier réponses. ToS FR : contenu non copiable sans **autorisation écrite** ; interdiction robots/scraping site |
| Attribution | Liens Jooble (`link`) + mention source recommandée |
| Dates | Champ `updated` (ISO) — ne pas inventer si absent |
| Sync | Possible (pages, keywords, location) |
| Coût | Gratuit limité ; custom limit sur demande |
| Connecteur HireLink | `JoobleJobConnector` — **enabled=false**, clé vide, SSRF allowlist |
| Sonde 2026-11-14 | `GET ma.jooble.org/api/about` → **HTTP 403** depuis cet environnement (WAF) |
| **Statut** | **À CONFIRMER** — activer seulement après clé officielle MA + relecture ToS API / accord |

---

## 2. Greenhouse Job Board API

| Critère | Détail |
|---|---|
| Docs | https://docs.greenhouse.io/job-board |
| Auth GET | Aucune |
| Quotas | Pas de limite dure documentée ; cache fort ; prudence rate |
| Objet juridique | Construire le **site carrière de l'employeur** |
| Agrégation | Non explicitement autorisée pour un agrégateur tiers |
| Liens | `absolute_url` vers l'annonce |
| Dates | Pas toujours de « first published » fiable |
| Connecteur | `GreenhouseJobConnector` + allowlist boards (tous `enabled=false`) |
| Sonde | `GET boards-api.greenhouse.io/v1/boards/stripe/jobs` → **200**, **786** jobs |
| **Statut** | **À CONFIRMER** — canary technique possible ; go juridique requis |

---

## 3. Lever Postings API

| Critère | Détail |
|---|---|
| Docs | https://github.com/lever/postings-api |
| Auth GET | Aucune |
| Hosts | `api.lever.co` / `api.eu.lever.co` |
| Objet | Job site public de l'employeur |
| Maroc / MENA | Board ex. `yassir` (allowlist, OFF) |
| Sonde | `GET api.lever.co/v0/postings/leverdemo?mode=json` → **200**, **10** jobs |
| **Statut** | **À CONFIRMER** |

---

## 4. Ashby Job Postings API

| Critère | Détail |
|---|---|
| Docs | https://developers.ashbyhq.com/docs/public-job-posting-api |
| Auth GET | Aucune (par `JOB_BOARD_NAME`) |
| Objet | Peupler le site carrière **de l'organisation** |
| Agrégation cross-org | Pas de discovery API ; feed partenaire dédié = autre contrat |
| Sonde | `GET api.ashbyhq.com/posting-api/job-board/Ashby` → **200**, **76** jobs |
| **Statut** | **À CONFIRMER** |

---

## 5. RemoteOK

| Critère | Détail |
|---|---|
| URL | `https://remoteok.com/api` (config HireLink) |
| Configuration officielle | Activée en synchronisation planifiée toutes les 12 h; attribution « Source : Remote OK » et URL d'origine conservées |
| Catalogue | 128 offres actuellement listables après le premier cycle officiel; 98 offres historiques non disponibles restent stockées |
| Éligibilité Maroc | Les 100 offres identifiées remote sont `UNKNOWN`; aucune n'est annoncée comme confirmée accessible depuis le Maroc |
| **Statut** | **ACTIF sous conditions communiquées**; surveiller les conditions du fournisseur et conserver attribution/lien |

---

## 6. MAROC_EMPLOI (fixture classpath)

| Critère | Détail |
|---|---|
| Fichier | `feeds/maroc-emploi-partenaires.v1.json` |
| Nature | Exemples locaux ; URLs souvent génériques (ex. page d'accueil Rekrute) |
| Catalogue public | Exclu via `hirelink.catalog.exclude-sources=MAROC_EMPLOI` |
| **Statut** | **NON AUTORISÉ** comme « vraie » source marché |

---

## 7. Portails marocains (Rekrute, Emploi.ma, ANAPEC)

| Critère | Détail |
|---|---|
| API officielle HireLink | **Non documentée** pour republication |
| Alternatives observées | Scrapers GitHub/Apify, API Wrappers commerciaux |
| Position HireLink | **Pas de scraping** ; partenariat écrit requis |
| **Statut** | **NON AUTORISÉ** sans accord |

---

## Décision opérationnelle

1. **Actif** : Wadifa Info (attribution CC BY 4.0, limite d'une requête/minute) et Remote OK (attribution + lien d'origine), sans présenter les remote inconnues comme accessibles du Maroc.
2. **À confirmer** : Greenhouse/Lever/Ashby restent OFF tant que l'autorisation d'agrégation cross-employeur n'est pas établie; Jooble reste OFF sans clé officielle et validation de ses ToS.
3. **Interdit** : scraper Rekrute/Emploi.ma/ANAPEC ; inventer des offres ; présenter MAROC_EMPLOI comme réel.
