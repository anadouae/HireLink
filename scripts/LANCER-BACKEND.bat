@echo off
chcp 65001 >nul
setlocal EnableExtensions
title HireLink — Backend

:: Racine du dépôt = parent de scripts\
cd /d "%~dp0.."

:: Fuseau Africa/Casablanca : le Maroc est a UTC+0 permanent depuis le 20/09/2026 (tzdata 2026c).
:: Le JDK 23.0.1 installe embarque tzdata 2024a et compte encore +01:00 (heures saisies decalees d'1 h).
:: Si une JVM a jour est indiquee (HIRELINK_JAVA_HOME) ou presente dans %LOCALAPPDATA%\HireLink\jdk-23-tzdata, on l'utilise.
if "%HIRELINK_JAVA_HOME%"=="" if exist "%LOCALAPPDATA%\HireLink\jdk-23-tzdata\bin\java.exe" set "HIRELINK_JAVA_HOME=%LOCALAPPDATA%\HireLink\jdk-23-tzdata"
if not "%HIRELINK_JAVA_HOME%"=="" set "JAVA_HOME=%HIRELINK_JAVA_HOME%"
if not "%HIRELINK_JAVA_HOME%"=="" set "PATH=%HIRELINK_JAVA_HOME%\bin;%PATH%"

if "%HIRELINK_PORT%"=="" set "HIRELINK_PORT=8081"
if "%HIRELINK_SWAGGER_ENABLED%"=="" set "HIRELINK_SWAGGER_ENABLED=true"
if "%HIRELINK_OTP_LOG_TO_CONSOLE%"=="" set "HIRELINK_OTP_LOG_TO_CONSOLE=true"
if "%HIRELINK_FE_ORIGIN%"=="" set "HIRELINK_FE_ORIGIN=http://localhost:5500"
if "%HIRELINK_REALDB_URL%"=="" set "HIRELINK_REALDB_URL=jdbc:mysql://127.0.0.1:3306/hirelink?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&connectTimeout=8000"

echo ============================================================
echo   HireLink — Backend
echo   Port : %HIRELINK_PORT%
echo   Frontend attendu : %HIRELINK_FE_ORIGIN%
echo   Base officielle : hirelink (ddl-auto=validate)
echo   Java : %JAVA_HOME%
echo ============================================================
echo.

where java >nul 2>nul || (echo ERREUR : Java introuvable. & exit /b 1)
where mvn >nul 2>nul || (echo ERREUR : Maven introuvable. & exit /b 1)

if not "%HIRELINK_REALDB_CONFIRMATION%"=="I_CONFIRM_HIRELINK_REALDB" (
  echo ERREUR : confirmation explicite requise dans HIRELINK_REALDB_CONFIRMATION.
  echo Valeur attendue : I_CONFIRM_HIRELINK_REALDB
  exit /b 3
)

powershell -NoProfile -Command "try { $c=New-Object Net.Sockets.TcpClient; $c.ReceiveTimeout=800; $c.Connect('127.0.0.1',%HIRELINK_PORT%); $c.Close(); exit 0 } catch { exit 1 }"
if not errorlevel 1 (
  echo ERREUR : le port %HIRELINK_PORT% repond deja.
  echo Aucun processus n'a ete arrete.
  exit /b 2
)

if not exist "backend\application-local.properties" (
  if exist "backend\src\main\resources\application-local.properties.example" (
    echo INFO : application-local.properties absent.
    echo        Copiez backend\src\main\resources\application-local.properties.example
    echo        vers backend\application-local.properties et renseignez JDBC.
  )
)

cd backend
echo Demarrage Spring Boot ^(e-mails envoyes via le SMTP de application-local.properties^)...
set "SPRING_PROFILES_ACTIVE=realdb"
call mvn.cmd -B spring-boot:run -Dspring-boot.run.jvmArguments="-Dserver.port=%HIRELINK_PORT% -Dhirelink.cors.allowed-origins=%HIRELINK_FE_ORIGIN%,http://localhost:5500,http://127.0.0.1:5500 -Dhirelink.frontend.base-url=%HIRELINK_FE_ORIGIN% -Dhirelink.swagger.enabled=%HIRELINK_SWAGGER_ENABLED% -Dhirelink.otp.log-to-console=%HIRELINK_OTP_LOG_TO_CONSOLE%"
exit /b %ERRORLEVEL%
