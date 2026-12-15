@echo off
chcp 65001 >nul
setlocal EnableExtensions
title HireLink — Backend (démo, base pré-remplie)

cd /d "%~dp0.."

if "%HIRELINK_JAVA_HOME%"=="" if exist "%LOCALAPPDATA%\HireLink\jdk-23-tzdata\bin\java.exe" set "HIRELINK_JAVA_HOME=%LOCALAPPDATA%\HireLink\jdk-23-tzdata"
if not "%HIRELINK_JAVA_HOME%"=="" set "JAVA_HOME=%HIRELINK_JAVA_HOME%"
if not "%HIRELINK_JAVA_HOME%"=="" set "PATH=%HIRELINK_JAVA_HOME%\bin;%PATH%"

if "%HIRELINK_PORT%"=="" set "HIRELINK_PORT=8081"
if "%HIRELINK_SWAGGER_ENABLED%"=="" set "HIRELINK_SWAGGER_ENABLED=true"
if "%HIRELINK_FE_ORIGIN%"=="" set "HIRELINK_FE_ORIGIN=http://localhost:5500"
if "%HIRELINK_DEMO_DB_URL%"=="" set "HIRELINK_DEMO_DB_URL=jdbc:mysql://127.0.0.1:3306/hirelink_demo?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8"
if "%HIRELINK_DEMO_DB_USER%"=="" set "HIRELINK_DEMO_DB_USER=root"
if "%HIRELINK_DEMO_DB_PASSWORD%"=="" set "HIRELINK_DEMO_DB_PASSWORD="

echo ============================================================
echo   HireLink — Backend DEMO (base pre-remplie hirelink_demo)
echo   Port            : %HIRELINK_PORT%
echo   Frontend attendu: %HIRELINK_FE_ORIGIN%
echo   Base            : hirelink_demo (ddl-auto=validate)
echo   Java            : %JAVA_HOME%
echo ============================================================
echo.

where java >nul 2>nul || (echo ERREUR : Java introuvable ^(JDK 21+ requis^). & pause & exit /b 1)
where mvn >nul 2>nul || (echo ERREUR : Maven introuvable ^(mvn.cmd doit etre dans le PATH^). & pause & exit /b 1)

powershell -NoProfile -Command "try { $c=New-Object Net.Sockets.TcpClient; $c.ReceiveTimeout=800; $c.Connect('127.0.0.1',%HIRELINK_PORT%); $c.Close(); exit 0 } catch { exit 1 }"
if not errorlevel 1 (
  echo ERREUR : le port %HIRELINK_PORT% repond deja.
  echo Aucun processus n'a ete arrete. Lancez scripts\ARRETER-HIRELINK.bat ou changez HIRELINK_PORT.
  pause
  exit /b 2
)

echo Verification de la base hirelink_demo...
powershell -NoProfile -Command "try { $c=New-Object Net.Sockets.TcpClient; $c.ReceiveTimeout=1500; $c.Connect('127.0.0.1',3306); $c.Close(); exit 0 } catch { exit 1 }"
if errorlevel 1 (
  echo ERREUR : MySQL ne repond pas sur 127.0.0.1:3306. Demarrez MySQL dans XAMPP.
  pause
  exit /b 3
)
echo Si la base hirelink_demo n'existe pas encore, elle sera creee et remplie
echo automatiquement au demarrage (quelques secondes).

cd backend
set "SPRING_PROFILES_ACTIVE=demo"
echo Demarrage Spring Boot profil demo ^(environ 1 minute^)...
call mvn.cmd -B spring-boot:run -Dspring-boot.run.jvmArguments="-Dserver.port=%HIRELINK_PORT% -Dhirelink.cors.allowed-origins=%HIRELINK_FE_ORIGIN%,http://localhost:5500,http://127.0.0.1:5500 -Dhirelink.frontend.base-url=%HIRELINK_FE_ORIGIN% -Dhirelink.swagger.enabled=%HIRELINK_SWAGGER_ENABLED%"
exit /b %ERRORLEVEL%
