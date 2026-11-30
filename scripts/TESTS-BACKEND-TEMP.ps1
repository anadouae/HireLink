param(
    [string]$TestSelector,
    [switch]$NoFork
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$mysqlClient = if ($env:HIRELINK_MYSQL_CLIENT) { $env:HIRELINK_MYSQL_CLIENT } else { "C:\xampp\mysql\bin\mysql.exe" }
$dbHost = if ($env:HIRELINK_TEST_DB_HOST) { $env:HIRELINK_TEST_DB_HOST } else { "127.0.0.1" }
$dbPort = if ($env:HIRELINK_TEST_DB_PORT) { $env:HIRELINK_TEST_DB_PORT } else { "3306" }
$dbUser = if ($env:HIRELINK_TEST_DB_USER) { $env:HIRELINK_TEST_DB_USER } else { "root" }
$dbPassword = if ($env:HIRELINK_TEST_DB_PASSWORD) { $env:HIRELINK_TEST_DB_PASSWORD } else { "" }

if (-not (Test-Path -LiteralPath $mysqlClient -PathType Leaf)) {
    throw "Client MySQL introuvable : $mysqlClient"
}
if (-not (Get-Command mvn.cmd -ErrorAction SilentlyContinue)) {
    throw "Maven est introuvable dans PATH."
}

$suffix = [Guid]::NewGuid().ToString("N").Substring(0, 12)
$tags = @(
    "MAIN",
    "FORYOU_NOHIDE",
    "FORYOU_PARITY",
    "HLONLY",
    "EXT_PERF",
    "EXT_PHASE03",
    "SMART_SEARCH",
    "WEB_OFFERS",
    "B0_BACKEND",
    "PHASE02",
    "JOOBLE_WEB"
)
$databases = @{}
$created = New-Object System.Collections.Generic.List[string]
$oldEnvironment = @{}
$exitCode = 1
$cleanupFailed = $false

foreach ($tag in $tags) {
    $databases[$tag] = "hirelink_ci_tmp_${suffix}_$($tag.ToLowerInvariant())"
}

$variables = @{
    HIRELINK_TEST_DB_HOST = $dbHost
    HIRELINK_TEST_DB_PORT = $dbPort
    HIRELINK_TEST_DB_USER = $dbUser
    HIRELINK_TEST_DB_PASSWORD = $dbPassword
}
foreach ($tag in $tags) {
    $variables["HIRELINK_TEST_DB_$tag"] = $databases[$tag]
}
foreach ($name in $variables.Keys) {
    $oldEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, "Process")
}
$oldMysqlPassword = [Environment]::GetEnvironmentVariable("MYSQL_PWD", "Process")

try {
    if ($dbPassword) {
        $env:MYSQL_PWD = $dbPassword
    }

    foreach ($tag in $tags) {
        $database = $databases[$tag]
        if ($database -eq "hirelink" -or $database -notmatch "^hirelink_ci_tmp_[a-f0-9]{12}_[a-z0-9_]+$") {
            throw "Nom de base temporaire inattendu : $database"
        }
        $sql = "CREATE DATABASE ``$database`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"
        $mysqlArgs = @("--host=$dbHost", "--port=$dbPort", "--user=$dbUser", "--batch", "--skip-column-names", "--execute", $sql)
        & $mysqlClient @mysqlArgs
        if ($LASTEXITCODE -ne 0) {
            throw "Impossible de créer le schéma temporaire $database."
        }
        $created.Add($database)
        [Environment]::SetEnvironmentVariable("HIRELINK_TEST_DB_$tag", $database, "Process")
    }

    [Environment]::SetEnvironmentVariable("HIRELINK_TEST_DB_HOST", $dbHost, "Process")
    [Environment]::SetEnvironmentVariable("HIRELINK_TEST_DB_PORT", $dbPort, "Process")
    [Environment]::SetEnvironmentVariable("HIRELINK_TEST_DB_USER", $dbUser, "Process")
    [Environment]::SetEnvironmentVariable("HIRELINK_TEST_DB_PASSWORD", $dbPassword, "Process")

    Write-Output ("Schémas temporaires créés : " + ($created -join ", "))
    Write-Output "La base officielle hirelink n'est pas utilisée par cette campagne."

    Push-Location (Join-Path $repoRoot "backend")
    try {
        $mavenArgs = @("-B", "test")
        if ($NoFork) {
            $mavenArgs = @("-B", "-DforkCount=0", "test")
        }
        if ($TestSelector) {
            $mavenArgs += "-Dtest=$TestSelector"
        }
        & mvn.cmd @mavenArgs
        $exitCode = $LASTEXITCODE
    }
    finally {
        Pop-Location
    }
}
catch {
    Write-Error $_
    $exitCode = 1
}
finally {
    foreach ($database in $created) {
        if ($database -eq "hirelink" -or $database -notmatch "^hirelink_ci_tmp_[a-f0-9]{12}_[a-z0-9_]+$") {
            Write-Output "ERREUR : refus de supprimer un schéma hors périmètre : $database"
            $cleanupFailed = $true
            continue
        }
        $sql = "DROP DATABASE ``$database``"
        $mysqlArgs = @("--host=$dbHost", "--port=$dbPort", "--user=$dbUser", "--batch", "--skip-column-names", "--execute", $sql)
        & $mysqlClient @mysqlArgs
        if ($LASTEXITCODE -ne 0) {
            Write-Output "ERREUR : échec de suppression du schéma temporaire $database."
            $cleanupFailed = $true
        }
        else {
            Write-Output "Schéma temporaire supprimé : $database"
        }
    }
    foreach ($name in $oldEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $oldEnvironment[$name], "Process")
    }
    [Environment]::SetEnvironmentVariable("MYSQL_PWD", $oldMysqlPassword, "Process")
}

if ($cleanupFailed -and $exitCode -eq 0) {
    $exitCode = 1
}
exit $exitCode
