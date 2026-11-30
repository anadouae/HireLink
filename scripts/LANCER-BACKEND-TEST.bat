@echo off
chcp 65001 >nul
setlocal EnableExtensions
title HireLink — tests sur schémas temporaires

echo Le backend de test permanent a été retiré.
echo Cette commande lance les tests sur des schémas temporaires supprimés ensuite.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0TESTS-BACKEND-TEMP.ps1" -NoFork %*
exit /b %errorlevel%
