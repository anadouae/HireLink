@echo off
chcp 65001 >nul
setlocal EnableExtensions
title HireLink — Vérification base officielle

:: Paramètres configurables (aucun chemin personnel obligatoire)
if "%HIRELINK_DB_HOST%"=="" set "HIRELINK_DB_HOST=127.0.0.1"
if "%HIRELINK_DB_PORT%"=="" set "HIRELINK_DB_PORT=3306"
if "%HIRELINK_DB_NAME%"=="" set "HIRELINK_DB_NAME=hirelink"
if "%HIRELINK_DB_USER%"=="" set "HIRELINK_DB_USER=root"
if "%HIRELINK_DB_PASSWORD%"=="" set "HIRELINK_DB_PASSWORD="

echo ============================================================
echo   HireLink — Verification de la base officielle
echo   Hote : %HIRELINK_DB_HOST%:%HIRELINK_DB_PORT%
echo   Base : %HIRELINK_DB_NAME%
echo   Utilisateur : %HIRELINK_DB_USER%
echo ============================================================
echo.
echo Cette commande est en lecture seule et ne cree aucune base.
echo.

if /i not "%HIRELINK_DB_NAME%"=="hirelink" (
  echo REFUS : seule la base officielle hirelink est autorisee.
  exit /b 3
)

set "MYSQL_BIN="
where mysql >nul 2>nul && set "MYSQL_BIN=mysql"
if "%MYSQL_BIN%"=="" if exist "%ProgramFiles%\MySQL\MySQL Server 8.0\bin\mysql.exe" set "MYSQL_BIN=%ProgramFiles%\MySQL\MySQL Server 8.0\bin\mysql.exe"
if "%MYSQL_BIN%"=="" if exist "%ProgramFiles%\MySQL\MySQL Server 9.2\bin\mysql.exe" set "MYSQL_BIN=%ProgramFiles%\MySQL\MySQL Server 9.2\bin\mysql.exe"
if "%MYSQL_BIN%"=="" if exist "C:\xampp\mysql\bin\mysql.exe" set "MYSQL_BIN=C:\xampp\mysql\bin\mysql.exe"
:: Prefer XAMPP/MariaDB si present (souvent le serveur reel sur :3306 sous Windows)
if exist "C:\xampp\mysql\bin\mysql.exe" set "MYSQL_BIN=C:\xampp\mysql\bin\mysql.exe"
if "%MYSQL_BIN%"=="" (
  echo ERREUR : mysql.exe introuvable. Ajoutez le client MySQL au PATH
  echo         ou definissez MYSQL_BIN vers mysql.exe.
  exit /b 1
)
echo Client : %MYSQL_BIN%


set "MYSQL_PWD=%HIRELINK_DB_PASSWORD%"
"%MYSQL_BIN%" -h %HIRELINK_DB_HOST% -P %HIRELINK_DB_PORT% -u %HIRELINK_DB_USER% -N -e "SELECT SCHEMA_NAME FROM INFORMATION_SCHEMA.SCHEMATA WHERE SCHEMA_NAME='%HIRELINK_DB_NAME%';" > "%TEMP%\hl_db_check.txt" 2>nul
set "MYSQL_PWD="

findstr /i /x "%HIRELINK_DB_NAME%" "%TEMP%\hl_db_check.txt" >nul 2>nul
if errorlevel 1 (
  echo ERREUR : la base officielle hirelink est absente ou inaccessible.
  echo Aucune base ne sera creee. Verifiez MySQL et la sauvegarde officielle.
  del "%TEMP%\hl_db_check.txt" >nul 2>nul
  exit /b 3
)

del "%TEMP%\hl_db_check.txt" >nul 2>nul

echo OK : base officielle "%HIRELINK_DB_NAME%" presente. Aucune modification effectuee.
exit /b 0
