# Stratégie migrations HireLink

## Constat
`spring.jpa.hibernate.ddl-auto=update` (démo locale) crée automatiquement les tables manquantes. C’est pratique en développement, mais **non auditable** et risqué en production.

`application-prod.properties` fixe déjà `ddl-auto=validate`.

## Cible
1. **Install propre** : `database/apply-migrations.ps1 -Database <nom> -Fresh` (V000 puis V001…**V014**) puis démarrer avec `validate`.
2. **Mise à jour** : même script **sans** `-Fresh` — réapplique V001…V014 de façon idempotente.
3. **Démo actuelle** : conserver `update` jusqu’à bascule explicite.

## Fichiers
`database/migrations/V000` … `V028` (pas de V007) + runner `database/apply-migrations.ps1`; le runner refuse `hirelink` et les anciens schémas permanents. Les tests utilisent des schémas temporaires.

| Version | Contenu |
|---|---|
| V000 | Baseline (uniquement avec `-Fresh`) |
| V001 | Consentements légaux |
| V002 | Offres externes |
| V003 | Factures candidat (`organization_id` nullable) |
| V004 | Qualité URL / quarantaine |
| V005 | Boards ATS |
| V006 | `catalog_listings` + Pour toi |
| V008 | Filtres salaire / expérience / secteur du catalogue |
| V009 | Messages de la page Support |
| V010 | Photos de profil en `MEDIUMBLOB` |
| V011 | Accès des entreprises (désactivation, retrait) |
| V012 | Brouillons d’import CV et versions de profil restaurables |
| V015 | Propositions de valeurs du catalogue, publiées dans les suggestions seulement après validation |

Client SQL : paramètre `-Mysql` (défaut XAMPP). Le runner retire un éventuel BOM UTF-8.

## Exemples
```powershell
.\database\apply-migrations.ps1 -Database hirelink_lab -Fresh
.\database\apply-migrations.ps1 -Database hirelink_lab
```

## Environnement officiel
`hirelink` démarre uniquement avec le profil `realdb`, `ddl-auto=validate`, le seed et les migrations de démarrage désactivés. V028 a été appliquée de façon additive après sauvegarde complète.

## Tests
`scripts\TESTS-BACKEND-TEMP.ps1` crée des schémas `hirelink_ci_tmp_*`, exécute les tests, puis les supprime. Ne pas lancer les tests avec `create-drop`, `update` ou une migration sur `hirelink`.
