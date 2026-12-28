@echo off
setlocal
cd /d "%~dp0.."

if "%~1"=="" (
    set "SERVER_HOST=localhost"
) else (
    set "SERVER_HOST=%~1"
)

if "%~2"=="" (
    set "SERVER_PORT=5000"
) else (
    set "SERVER_PORT=%~2"
)

where mvn >nul 2>nul
if errorlevel 1 (
    echo [ERREUR] Maven est requis et doit etre disponible dans PATH.
    exit /b 1
)

echo Demarrage du client console vers %SERVER_HOST%:%SERVER_PORT%...
mvn -q compile exec:java ^
    -Dexec.mainClass=com.whatsapp.server.Client ^
    -Dwhatsapp.server.host=%SERVER_HOST% ^
    -Dwhatsapp.server.port=%SERVER_PORT%

if errorlevel 1 (
    echo [ERREUR] Le client console n'a pas demarre.
    exit /b 1
)

endlocal
