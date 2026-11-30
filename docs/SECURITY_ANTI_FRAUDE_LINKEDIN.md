# HireLink — Sécurité anti-fraude (modèle LinkedIn hybride)

## Principe
**Inscription libre ≠ Publication libre.**

Comme LinkedIn :
1. Création de compte / page entreprise **immédiate** (raison sociale + ICE + e-mail, **sans** documents).
2. Badge / droits avancés (**publier des offres**) **a posteriori**.

## Niveau 1 — Inscription + e-mail pro
- Champs : raison sociale, ICE, e-mail (+ OTP).
- Domaines gratuits (Gmail, Yahoo, Outlook…) → `verificationStatus = NEED_CORPORATE_EMAIL`, `companyVerified = false`.
- E-mail pro + match registre mock OMPIC → `REGISTRY_MATCH`, `companyVerified = true`.
- E-mail pro sans match → `WAITING_REGISTRY` (toujours non publié).

Code : `CompanyVerificationService`, `AuthService.applyCompanyIfRecruiter`.

## Niveau 1b — Gate publication (middleware métier)
Sur `POST/PUT /api/v1/offers` avec `published=true` :
- si `!companyVerified` → **HTTP 403** + message selon `verificationStatus`.
- Brouillons (`published=false`) autorisés.

Code : `JobOfferService.assertCanPublish`.

## Niveau 2 — Scan fake jobs
`FraudOfferScanService` :
- mots durs (argent à l’avance, WhatsApp obligatoire, formation payante…) → **blocage publication** ;
- mots soft → **quarantaine douce** (forcé en brouillon).

## Niveau 2b — Signalement communautaire (retiré)
Le signalement communautaire par les candidats n’est plus proposé. La table d’archive `offer_reports` est conservée. La suspension d’une offre reste une action administrateur (**Suspendre** / **Rétablir** / **Dépublier**). Pour une alerte, écrire à `support@hirelink.ma` ou utiliser la page Support.

## Admin
`PATCH /api/v1/admin/organizations/{id}` avec `{"verified": true}` → vérifie l’organisation (et ses recruteurs) ; une décision admin remplace la vérification automatique.

## Phrase orale
> « On s’inspire de LinkedIn : inscription libre sans documents ; la publication d’annonces est un droit vérifié a posteriori (e-mail pro, registre, scan contenu, décision administrateur). »
