param(
  [string]$Mysql = "C:\xampp\mysql\bin\mysql.exe",
  [switch]$Fresh
)

# Applique toutes les migrations au schéma de démonstration `hirelink_demo`.
# Garde-fou volontaire : aucune autre base n'est acceptée (ni `hirelink`, ni `hirelink_test`).
# -Fresh : recrée uniquement `hirelink_demo` (base jetable de démonstration).

$ErrorActionPreference = "Stop"
$Database = "hirelink_demo"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$root = Join-Path $scriptDir "migrations"
if (-not (Test-Path (Join-Path $root "V000__schema_baseline_mariadb.sql"))) { $root = $scriptDir }
if (-not (Test-Path $Mysql)) { throw "mysql introuvable: $Mysql" }

Write-Host "Migrations dir: $root"

function Apply-SqlFile([string]$path, [string]$db) {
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

if ($Fresh) {
  Write-Host "Fresh: DROP + recreate $Database"
  & $Mysql -uroot -e "DROP DATABASE IF EXISTS ``$Database``; CREATE DATABASE ``$Database`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
} else {
  & $Mysql -uroot -e "CREATE DATABASE IF NOT EXISTS ``$Database`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
}
if ($LASTEXITCODE -ne 0) { throw "Impossible de creer la base $Database" }

Write-Host "=== HireLink migrations -> $Database ==="
Apply-SqlFile (Join-Path $root "V000__schema_baseline_mariadb.sql") $Database

$incremental = Get-ChildItem $root -Filter "V*.sql" |
  Where-Object { $_.Name -ne "V000__schema_baseline_mariadb.sql" } |
  Sort-Object Name

foreach ($file in $incremental) {
  Write-Host "Apply $($file.Name)"
  Apply-SqlFile $file.FullName $Database
}

Write-Host "OK. Tables:"
& $Mysql -uroot -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$Database' AND table_type='BASE TABLE';"
if ($LASTEXITCODE -ne 0) { throw "Verification tables echouee" }

& $Mysql -uroot -N -e @"
SELECT CONCAT('is_demo_col=', COUNT(*)) FROM information_schema.columns
 WHERE table_schema='$Database' AND table_name='users' AND column_name='is_demo'
UNION ALL SELECT CONCAT('prep_packs_rows=', COUNT(*)) FROM ``$Database``.prep_packs
UNION ALL SELECT CONCAT('users_rows=', COUNT(*)) FROM ``$Database``.users;
"@

Write-Host "Migrations appliquees sur $Database. Demarrage : --spring.profiles.active=demo"
exit 0
