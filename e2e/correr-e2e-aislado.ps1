# =====================================================================
# Corre la suite E2E contra una base de PRUEBAS aparte (trailersys_e2e),
# nunca contra la base real "trailersys".
#
#   powershell -ExecutionPolicy Bypass -File e2e\correr-e2e-aislado.ps1
#
# Que hace:
#   1. Crea la base trailersys_e2e si no existe (la base real no se toca).
#   2. Compila el backend y lo arranca en el puerto 8081 apuntando a esa
#      base (modo desarrollo: crea las tablas y las cuentas demo).
#      Luego carga datos-e2e.sql (auditoria y un viaje para facturar).
#   3. Arranca un frontend en el puerto 5174 que habla con ese backend.
#   4. Corre Playwright y al final detiene SOLO lo que arranco.
# El backend (:8080) y el frontend (:5173) de desarrollo siguen igual.
#
# Contrasena de PostgreSQL: la toma de %APPDATA%\postgresql\pgpass.conf o
# de la variable DB_PASSWORD; este script no la escribe en ningun lado.
# Opciones: -Recrear borra y vuelve a crear trailersys_e2e (solo esa).
# =====================================================================
param(
  [switch]$Recrear,
  [string]$PgBin = "C:\Program Files\PostgreSQL\18\bin"
)
$ErrorActionPreference = "Stop"
$BaseE2E = "trailersys_e2e"
$PuertoApi = 8081
$PuertoFront = 5174
$raiz = Split-Path $PSScriptRoot -Parent

# Candado: este script solo trabaja con bases que terminan en _e2e.
if ($BaseE2E -notmatch "_e2e$" -or $BaseE2E -eq "trailersys") {
  throw "Base no permitida para E2E: $BaseE2E"
}
foreach ($p in $PuertoApi, $PuertoFront) {
  if (Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue) {
    throw "El puerto $p ya esta en uso. Cierra lo que lo usa y vuelve a intentar."
  }
}
if ($env:DB_PASSWORD -and -not $env:PGPASSWORD) { $env:PGPASSWORD = $env:DB_PASSWORD }
$psql = Join-Path $PgBin "psql.exe"

# 1) Base de pruebas
$existe = & $psql -w -h localhost -U postgres -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname = '$BaseE2E'"
if ($LASTEXITCODE -ne 0) { throw "No pude conectar a PostgreSQL (revisa pgpass.conf o DB_PASSWORD)." }
if ($Recrear -and $existe -eq "1") {
  Write-Host "Borrando la base de PRUEBAS $BaseE2E (la base real no se toca)..."
  & $psql -w -h localhost -U postgres -d postgres -c "DROP DATABASE `"$BaseE2E`" WITH (FORCE)" | Out-Null
  $existe = ""
}
if ($existe -ne "1") {
  Write-Host "Creando la base de pruebas $BaseE2E..."
  & $psql -w -h localhost -U postgres -d postgres -c "CREATE DATABASE `"$BaseE2E`"" | Out-Null
}

# 2) Backend de pruebas
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\temurin-21.0.11"
Remove-Item Env:NoDefaultCurrentDirectoryInExePath -ErrorAction SilentlyContinue
Push-Location (Join-Path $raiz "backend")
cmd /c "mvnw.cmd -B -q -DskipTests package"
$jar = Get-ChildItem target\*.jar | Where-Object { $_.Name -notlike "*.original" } | Select-Object -First 1
Pop-Location
if (-not $jar) { throw "No se pudo compilar el backend." }

$logs = Join-Path $PSScriptRoot "test-results"
New-Item -ItemType Directory -Force $logs | Out-Null
$argsJava = @("-jar", "`"$($jar.FullName)`"",
  "--server.port=$PuertoApi",
  "--spring.datasource.url=jdbc:postgresql://localhost:5432/$BaseE2E",
  "--trailersys.respaldos.directorio=$($logs -replace '\\','/')/respaldos-e2e",
  "--trailersys.respaldos.db-nombre=$BaseE2E",
  "--trailersys.simulacion.habilitada=false")
$backend = Start-Process -FilePath "$env:JAVA_HOME\bin\java.exe" -ArgumentList $argsJava `
  -RedirectStandardOutput "$logs\backend-e2e.log" -RedirectStandardError "$logs\backend-e2e.err" -PassThru -WindowStyle Hidden
$codigo = 1
try {
  $listo = $false
  for ($i = 0; $i -lt 60; $i++) {
    try { if ((Invoke-WebRequest -UseBasicParsing "http://localhost:$PuertoApi/api/auth/config" -TimeoutSec 5).StatusCode -eq 200) { $listo = $true; break } } catch {}
    if ($backend.HasExited) { break }
    Start-Sleep -Seconds 3
  }
  if (-not $listo) { throw "El backend de pruebas no arranco; mira $logs\backend-e2e.log" }
  Write-Host "Backend de pruebas listo en :$PuertoApi (base $BaseE2E)"

  # Auditoria y un viaje finalizado para facturar (solo en la base _e2e)
  $env:PGOPTIONS = "-c client_min_messages=warning"
  & $psql -w -h localhost -U postgres -d $BaseE2E -q -f (Join-Path $PSScriptRoot "datos-e2e.sql")
  Remove-Item Env:PGOPTIONS
  if ($LASTEXITCODE -ne 0) { throw "No se pudieron cargar los datos de prueba (datos-e2e.sql)" }

  # 3) y 4) Frontend de pruebas (lo arranca Playwright) y suite
  $env:TRAILERSYS_API_BASE_URL = "http://localhost:$PuertoApi/api"
  $env:E2E_API_BASE = "http://localhost:$PuertoApi/api"
  $env:E2E_PUERTO_FRONT = "$PuertoFront"
  Push-Location $PSScriptRoot
  cmd /c "npx playwright test --trace off --reporter=line $args"
  $codigo = $LASTEXITCODE
  Pop-Location
} finally {
  if (-not $backend.HasExited) { & taskkill /PID $backend.Id /T /F | Out-Null }
  Write-Host "Backend de pruebas detenido."
}
exit $codigo
