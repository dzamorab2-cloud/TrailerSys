# =====================================================================
# TrailerSys - copia de seguridad diaria de la base "trailersys" (local)
#
#   powershell -ExecutionPolicy Bypass -File database\respaldo-diario.ps1
#
# La ejecuta la tarea programada "TrailerSys - Respaldo diario" (ver
# RESPALDOS.md). Se puede correr a mano cuando se quiera.
#
#   - Copia completa con pg_dump (formato custom) en C:\TrailerSys-Respaldos,
#     fuera de OneDrive y fuera del proyecto.
#   - Comprueba que el archivo se puede leer (pg_restore --list).
#   - Guarda 7 diarias, 4 semanales y 3 mensuales; borra solas las viejas
#     (solo archivos trailersys-*.dump de esas carpetas).
#   - Si ya hay una copia de hoy, no hace otra (la tarea corre al iniciar
#     sesion y a una hora fija; la que llegue primero hace la copia).
#   - Una vez al mes prueba restaurar la copia (prueba-restauracion.ps1).
#   - Deja el resultado en C:\TrailerSys-Respaldos\ESTADO.txt.
#
# Contrasena: la toma de %APPDATA%\postgresql\pgpass.conf (no se escribe
# aqui ni en ningun otro archivo del proyecto).
# =====================================================================
param(
  [string]$Destino = "C:\TrailerSys-Respaldos",
  [string]$Base = "trailersys",
  [string]$PgBin = "C:\Program Files\PostgreSQL\18\bin",
  [int]$Diarias = 7, [int]$Semanales = 4, [int]$Mensuales = 3,
  [int]$DiasEntrePruebas = 30,
  [switch]$Forzar
)
$ErrorActionPreference = "Stop"
# Sin avisos NOTICE de PostgreSQL: Windows PowerShell los trataria como errores.
$env:PGOPTIONS = "-c client_min_messages=warning"
$hoy = Get-Date
$dirs = @{ diarios = Join-Path $Destino "diarios"; semanales = Join-Path $Destino "semanales"; mensuales = Join-Path $Destino "mensuales"; informes = Join-Path $Destino "informes" }
$dirs.Values | ForEach-Object { New-Item -ItemType Directory -Force $_ | Out-Null }
$log = Join-Path $dirs.informes ("respaldo-{0:yyyy-MM}.log" -f $hoy)
function Log($t) { $linea = "{0:yyyy-MM-dd HH:mm:ss}  {1}" -f (Get-Date), $t; Add-Content -Path $log -Value $linea -Encoding utf8; Write-Host $linea }
function Estado($ok, $texto) {
  $marca = if ($ok) { "OK" } else { "FALLO" }
  @(
    "TrailerSys - estado de las copias de seguridad",
    "",
    ("Ultimo intento : {0:dd/MM/yyyy HH:mm}  ->  {1}" -f (Get-Date), $marca),
    $texto,
    "",
    "Copias guardadas:",
    "  diarias   : $((Get-ChildItem $dirs.diarios -Filter 'trailersys-*.dump').Count)",
    "  semanales : $((Get-ChildItem $dirs.semanales -Filter 'trailersys-*.dump').Count)",
    "  mensuales : $((Get-ChildItem $dirs.mensuales -Filter 'trailersys-*.dump').Count)",
    ("Espacio usado  : {0:N2} GB" -f ((Get-ChildItem $Destino -Recurse -Filter "*.dump" | Measure-Object Length -Sum).Sum / 1GB)),
    "",
    "Ultima prueba de restauracion: $(if (Test-Path (Join-Path $dirs.informes 'ultima-prueba.txt')) { Get-Content (Join-Path $dirs.informes 'ultima-prueba.txt') -Raw } else { 'todavia ninguna' })",
    "Detalle: $log"
  ) | Set-Content -Path (Join-Path $Destino "ESTADO.txt") -Encoding utf8
}
function Contar($baseDatos) {
  $sql = "SELECT 'usuarios', count(*) FROM usuarios UNION ALL SELECT 'clientes', count(*) FROM clientes UNION ALL " +
         "SELECT 'vehiculos', count(*) FROM vehiculos UNION ALL SELECT 'conductores', count(*) FROM conductores UNION ALL " +
         "SELECT 'cargas', count(*) FROM cargas UNION ALL SELECT 'viajes', count(*) FROM viajes UNION ALL " +
         "SELECT 'facturas', count(*) FROM facturas UNION ALL SELECT 'pagos', count(*) FROM pagos UNION ALL " +
         "SELECT 'mantenimientos', count(*) FROM mantenimientos"
  $filas = & (Join-Path $PgBin "psql.exe") -w -h localhost -U postgres -d $baseDatos -tA -F "=" -c $sql
  if ($LASTEXITCODE -ne 0) { throw "No se pudo contar las filas de $baseDatos" }
  $mapa = [ordered]@{}
  foreach ($f in $filas) { $k, $v = $f -split "=", 2; $mapa[$k] = [long]$v }
  return $mapa
}

try {
  $deHoy = Get-ChildItem $dirs.diarios -Filter ("trailersys-{0:yyyyMMdd}-*.dump" -f $hoy)
  if ($deHoy -and -not $Forzar) { Log "Ya hay copia de hoy ($($deHoy[0].Name)); no hago otra."; Estado $true "Copia de hoy: $($deHoy[0].Name)"; exit 0 }

  # 1) Copia completa. Los conteos de antes y despues sirven para la prueba
  #    de restauracion (la copia debe quedar entre los dos).
  $antes = Contar $Base
  $archivo = Join-Path $dirs.diarios ("trailersys-{0:yyyyMMdd-HHmmss}.dump" -f $hoy)
  Log "Copiando $Base -> $archivo"
  & (Join-Path $PgBin "pg_dump.exe") -w -h localhost -U postgres --format=custom --file=$archivo $Base
  if ($LASTEXITCODE -ne 0) { throw "pg_dump termino con codigo $LASTEXITCODE" }
  $despues = Contar $Base
  [ordered]@{ antes = $antes; despues = $despues } | ConvertTo-Json | Set-Content ($archivo -replace '\.dump$', '.conteos.json') -Encoding utf8

  # 2) Que se pueda leer
  $lista = & (Join-Path $PgBin "pg_restore.exe") --list $archivo
  if ($LASTEXITCODE -ne 0 -or -not ($lista -match "TABLE DATA public viajes")) { throw "La copia no se puede leer o le faltan datos de viajes" }
  $mb = (Get-Item $archivo).Length / 1MB
  Log ("Copia lista: {0:N1} MB, {1} viajes" -f $mb, $despues.viajes)

  # 3) Semanal y mensual: copia de la diaria si todavia no hay una de esta
  #    semana / este mes (asi funciona aunque la PC este apagada el domingo o el dia 1).
  if (-not (Get-ChildItem $dirs.semanales -Filter 'trailersys-*.dump' | Where-Object { $_.LastWriteTime -ge $hoy.Date.AddDays(-6) })) {
    Copy-Item $archivo, ($archivo -replace '\.dump$', '.conteos.json') $dirs.semanales
    Log "Guardada como semanal"
  }
  if (-not (Get-ChildItem $dirs.mensuales -Filter ("trailersys-{0:yyyyMM}*.dump" -f $hoy))) {
    Copy-Item $archivo, ($archivo -replace '\.dump$', '.conteos.json') $dirs.mensuales
    Log ("Guardada como mensual ({0:MM/yyyy})" -f $hoy)
  }

  # 4) Borrar las viejas (solo trailersys-*.dump y su .conteos.json)
  foreach ($par in @(@($dirs.diarios, $Diarias), @($dirs.semanales, $Semanales), @($dirs.mensuales, $Mensuales))) {
    Get-ChildItem $par[0] -Filter 'trailersys-*.dump' | Sort-Object Name -Descending | Select-Object -Skip $par[1] | ForEach-Object {
      Remove-Item $_.FullName, ($_.FullName -replace '\.dump$', '.conteos.json') -ErrorAction SilentlyContinue
      Log "Borrada copia vieja: $($_.Name)"
    }
  }

  # 5) Prueba de restauracion mensual
  $marcaPrueba = Join-Path $dirs.informes 'ultima-prueba.txt'
  if (-not (Test-Path $marcaPrueba) -or (Get-Item $marcaPrueba).LastWriteTime -lt $hoy.AddDays(-$DiasEntrePruebas)) {
    Log "Toca la prueba de restauracion mensual"
    & (Join-Path $PSScriptRoot "prueba-restauracion.ps1") -Respaldo $archivo -Destino $Destino -PgBin $PgBin
    if ($LASTEXITCODE -ne 0) { throw "La prueba de restauracion fallo (ver informes)" }
  }
  Estado $true ("Copia de hoy: {0} ({1:N1} MB)" -f (Split-Path $archivo -Leaf), $mb)
  exit 0
} catch {
  Log "ERROR: $($_.Exception.Message)"
  Estado $false ("ERROR: " + $_.Exception.Message)
  exit 1
}
