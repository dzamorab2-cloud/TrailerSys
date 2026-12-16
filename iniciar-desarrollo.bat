@echo off
REM Levanta TrailerSys en modo desarrollo:
REM   - Backend Spring Boot en http://localhost:8080 (ventana "TrailerSys Backend")
REM   - Frontend en http://localhost:5173 (ventana "TrailerSys Frontend")
REM Usa la variable DB_PASSWORD que ya tienes definida en Windows.
REM Para apagar todo, cierra las dos ventanas.
cd /d "%~dp0"
set "JAVA_HOME=%USERPROFILE%\.jdks\temurin-21.0.11"
set "PATH=%JAVA_HOME%\bin;%PATH%"

REM La version de Docker usa el mismo puerto 8080: se detiene si esta corriendo.
docker compose stop app >nul 2>&1

start "TrailerSys Backend" cmd /k "cd /d "%~dp0backend" && mvnw.cmd spring-boot:run"
start "TrailerSys Frontend" cmd /k "cd /d "%~dp0" && node dev\server.js . 5173"

echo Arrancando backend (puede tardar 1 o 2 minutos)...
powershell -NoProfile -Command "for($i=0;$i -lt 120;$i++){try{$r=Invoke-WebRequest -UseBasicParsing http://localhost:8080/api/auth/config -TimeoutSec 3;if($r.StatusCode -eq 200){exit 0}}catch{};Start-Sleep 2};exit 1"
if errorlevel 1 (
  echo El backend no respondio. Revisa la ventana "TrailerSys Backend".
) else (
  echo Listo: abre http://localhost:5173
)
timeout /t 8 >nul
