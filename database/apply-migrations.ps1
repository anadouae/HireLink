param(
  [Parameter(Mandatory = $true)][string]$Database,
  [string]$Mysql = "C:\xampp\mysql\bin\mysql.exe",
  [switch]$Baseline,
  [switch]$Fresh
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
# Scripts live in database/migrations/ ; this runner may sit in database/
$root = Join-Path $scriptDir "migrations"
if (-not (Test-Path (Join-Path $root "V000__schema_baseline_mariadb.sql"))) { $root = $scriptDir }
if (-not (Test-Path $Mysql)) { throw "mysql introuvable: $Mysql" }

$temporaryDatabasePattern = '^hirelink_ci_tmp_[a-f0-9]{12}_[a-z0-9_]+$'
if ($Database -notmatch $temporaryDatabasePattern) {
  throw "Refus : migrations permises uniquement sur un schema temporaire hirelink_ci_tmp_<12 hex>_<suffix>. hirelink et hirelink_test sont interdits."
}

Write-Host "Migrations dir: $root"
Write-Host "=== HireLink migrations -> $Database ==="

function Apply-SqlFile([string]$path, [string]$db) {
  # Strip UTF-8 BOM if present (mysqldump / editors) ? BOM breaks MariaDB client on some installs.
  $bytes = [IO.File]::ReadAllBytes($path)
  if ($bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF) {
    $bytes = $bytes[3..($bytes.Length - 1)]
  }
  $tmp = [IO.Path]::GetTempFileName()
  try {
    [IO.File]::WriteAllBytes($tmp, $bytes)
    & $Mysql -uroot --default-character-set=utf8mb4 $db -e "source $tmp"
    if ($LASTEXITCODE -ne 0) { throw "Echec SQL: $path" }
  } finally {
    Remove-Item $tmp -Force -ErrorAction SilentlyContinue
  }
}

& $Mysql -uroot -e "CREATE DATABASE IF NOT EXISTS ``$Database`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
if ($LASTEXITCODE -ne 0) { throw "Impossible de creer/verifier la base $Database" }

if ($Fresh) {
  Write-Host "Fresh: DROP + recreate"
  & $Mysql -uroot -e "DROP DATABASE IF EXISTS ``$Database``; CREATE DATABASE ``$Database`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
  if ($LASTEXITCODE -ne 0) { throw "Echec Fresh DROP/CREATE" }
  $baselinePath = Join-Path $root "V000__schema_baseline_mariadb.sql"
  if (-not (Test-Path $baselinePath)) { throw "Baseline manquante: $baselinePath" }
  Write-Host "Apply V000 baseline"
  Apply-SqlFile $baselinePath $Database
} elseif ($Baseline) {
  $baselinePath = Join-Path $root "V000__schema_baseline_mariadb.sql"
  if (-not (Test-Path $baselinePath)) { throw "Baseline manquante: $baselinePath" }
  $protected = @(
    "ai_usage_logs", "application_status_history", "applications", "audit_logs", "billing_invoices",
    "commercial_plans", "company_follows", "email_otps", "job_offer_tags", "job_offers",
    "legal_acceptances", "memberships", "notifications", "offer_reports", "organization_events",
    "organization_invitations", "organization_notes", "organizations", "password_reset_tokens",
    "payment_transactions", "refusal_reason_catalog", "scorecard_criteria", "scorecard_entries",
    "sent_emails", "tags", "user_avatars", "user_sessions", "users", "webauthn_credentials"
  )
  $names = ($protected | ForEach-Object { "'" + $_ + "'" }) -join ","
  $existing = & $Mysql -uroot -N -e "SELECT table_name FROM information_schema.tables WHERE table_schema='$Database' AND table_name IN ($names);"
  if ($LASTEXITCODE -ne 0) { throw "Impossible de verifier les tables avant V000." }
  if ($existing) {
    throw "V000 refuse : le schema temporaire contient deja des tables que le baseline supprimerait. Utilisez -Fresh uniquement si ce schema temporaire est jetable."
  }
  Write-Host "Apply V000 baseline sans DROP de tables existantes (schema temporaire uniquement)"
  Apply-SqlFile $baselinePath $Database
}

$incremental = @(
  "V001__legal_acceptances.sql",
  "V002__external_offers.sql",
  "V003__billing_invoice_org_nullable.sql",
  "V004__external_offer_url_quality.sql",
  "V005__external_job_boards_ats.sql",
  "V006__catalog_listings.sql",
  "V008__catalog_salary_experience_sector.sql",
  "V009__support_requests.sql",
  "V010__user_avatar_mediumblob.sql",
  "V011__organization_access.sql",
  "V012__cv_import_drafts.sql",
  "V013__billing_promotions.sql",
  "V014__align_profile_schema.sql"
)

foreach ($name in $incremental) {
  $path = Join-Path $root $name
  if (-not (Test-Path $path)) { throw "Migration manquante: $path" }
  Write-Host "Apply $name"
  Apply-SqlFile $path $Database
}

$testMigrations = @(
  "V015__catalog_term_moderation.sql",
  "V016__external_offer_storage_and_alerts.sql",
  "V017__catalog_source_job_id.sql",
  "V024__candidate_cvs.sql",
  "V025__pipeline_stages_and_departments.sql",
  "V026__prep_packs_and_trainers.sql",
  "V027__pipeline_stages_on_delete_cascade.sql",
  "V028__external_offer_classification_and_deadlines.sql"
)

foreach ($name in $testMigrations) {
  $path = Join-Path $root $name
  if (-not (Test-Path $path)) { throw "Migration manquante: $path" }
  Write-Host "Apply $name ($Database)"
  Apply-SqlFile $path $Database
}

Write-Host "OK. Tables:"
& $Mysql -uroot -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$Database' AND table_type='BASE TABLE';"
if ($LASTEXITCODE -ne 0) { throw "Verification tables echouee" }

# Preuves minimales Phase 3
& $Mysql -uroot -N -e @"
SELECT CONCAT('catalog_listings=', COUNT(*)) FROM information_schema.tables WHERE table_schema='$Database' AND table_name='catalog_listings'
UNION ALL SELECT CONCAT('external_job_boards=', COUNT(*)) FROM information_schema.tables WHERE table_schema='$Database' AND table_name='external_job_boards'
UNION ALL SELECT CONCAT('url_quality_col=', COUNT(*)) FROM information_schema.columns WHERE table_schema='$Database' AND table_name='external_job_offers' AND column_name='url_quality';
"@

Write-Host "Migrations V001-V028 appliquees avec succes sur $Database"
exit 0
