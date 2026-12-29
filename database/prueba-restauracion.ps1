# =====================================================================
# TrailerSys - prueba de que una copia de seguridad SI se puede restaurar
#
#   powershell -ExecutionPolicy Bypass -File database\prueba-restauracion.ps1 -Respaldo <archivo.dump>
#   (sin -Respaldo usa la copia diaria mas reciente)
#
# Restaura la copia en una base APARTE, "trailersys_restauracion_prueba",
# compara cuantas filas tienen las tablas principales con las que tenia
# "trailersys" al momento de la copia, escribe un informe y borra esa base
# de prueba. La base real "trailersys" solo se lee.
# =====================================================================
param(
  [string]$Respaldo,
  [string]$Destino = "C:\TrailerSys-Respaldos",
  [string]$PgBin = "C:\Program Files\PostgreSQL\18\bin"
)
$ErrorActionPreference = "Stop"
# Sin avisos NOTICE de PostgreSQL: Windows PowerShell los trataria como errores.
$env:PGOPTIONS = "-c client_min_messages=warning"
$BasePrueba = "trailersys_restauracion_prueba"   # nombre fijo: es la unica base que este script crea y borra
$psql = Join-Path $PgBin "psql.exe"
$informes = Join-Path $Destino "informes"
New-Item -ItemType Directory -Force $informes | Out-Null
if (-not $Respaldo) {
  $Respaldo = (Get-ChildItem (Join-Path $Destino "diarios") -Filter 'trailersys-*.dump' | Sort-Object Name -Descending | Select-Object -First 1).FullName
  if (-not $Respaldo) { throw "No hay copias en $Destino\diarios" }
}
$informe = Join-Path $informes ("prueba-restauracion-{0:yyyyMMdd-HHmmss}.txt" -f (Get-Date))
function Inf($t) { Add-Content -Path $informe -Value $t -Encoding utf8; Write-Host $t }
function Borrar-BasePrueba {
  & $psql -w -h localhost -U postgres -d postgres -q -c "DROP DATABASE IF EXISTS `"$BasePrueba`" WITH (FORCE)" | Out-Null
}

$inicio = Get-Date
$ok = $false
try {
  Inf "Prueba de restauracion - $(Get-Date -Format 'dd/MM/yyyy HH:mm')"
  Inf "Copia     : $Respaldo ($([math]::Round((Get-Item $Respaldo).Length / 1MB, 1)) MB)"
  Inf "Base aparte: $BasePrueba (se borra al terminar)"
  Inf ""

  Borrar-BasePrueba
  & $psql -w -h localhost -U postgres -d postgres -q -c "CREATE DATABASE `"$BasePrueba`""
  if ($LASTEXITCODE -ne 0) { throw "No se pudo crear $BasePrueba" }
  & (Join-Path $PgBin "pg_restore.exe") -w -h localhost -U postgres --dbname=$BasePrueba --no-owner --no-privileges --exit-on-error $Respaldo
  if ($LASTEXITCODE -ne 0) { throw "pg_restore termino con codigo $LASTEXITCODE" }
  Inf ("Restaurada en {0:N0} segundos" -f ((Get-Date) - $inicio).TotalSeconds)

  # Conteos guardados al hacer la copia (antes y despues de pg_dump)
  $archivoConteos = $Respaldo -replace '\.dump$', '.conteos.json'
  $conteos = if (Test-Path $archivoConteos) { Get-Content $archivoConteos -Raw | ConvertFrom-Json } else { $null }
  $tablas = "usuarios", "clientes", "vehiculos", "conductores", "cargas", "viajes", "facturas", "pagos", "mantenimientos"
  $fallos = 0
  Inf ""
  Inf ("{0,-15} {1,12} {2,12}  {3}" -f "Tabla", "Restaurada", "Original", "Resultado")
  foreach ($t in $tablas) {
    $n = [long](& $psql -w -h localhost -U postgres -d $BasePrueba -tAc "SELECT count(*) FROM $t")
    if ($LASTEXITCODE -ne 0) { throw "No se pudo contar $t en la base restaurada" }
    if ($conteos) {
      $a = [long]$conteos.antes.$t; $d = [long]$conteos.despues.$t
      $min = [math]::Min($a, $d); $max = [math]::Max($a, $d)
      $bien = $n -ge $min -and $n -le $max
      $orig = if ($min -eq $max) { "$min" } else { "$min-$max" }
    } else {
      $bien = $true; $orig = "(sin datos)"
    }
    if (-not $bien) { $fallos++ }
    Inf ("{0,-15} {1,12:N0} {2,12}  {3}" -f $t, $n, $orig, $(if ($bien) { "OK" } else { "NO COINCIDE" }))
  }
  $ok = $fallos -eq 0
  Inf ""
  Inf $(if ($ok) { "RESULTADO: OK - la copia se puede restaurar y tiene los mismos datos." } else { "RESULTADO: FALLO - $fallos tabla(s) no coinciden." })
} catch {
  Inf "RESULTADO: FALLO - $($_.Exception.Message)"
} finally {
  Borrar-BasePrueba
  Inf "Base $BasePrueba borrada. Duracion total: $([math]::Round(((Get-Date) - $inicio).TotalMinutes, 1)) min"
}
$resumen = "{0:dd/MM/yyyy HH:mm} -> {1} ({2})" -f (Get-Date), $(if ($ok) { "OK" } else { "FALLO" }), (Split-Path $informe -Leaf)
if ($ok) { Set-Content -Path (Join-Path $informes 'ultima-prueba.txt') -Value $resumen -Encoding utf8 }
else { Set-Content -Path (Join-Path $informes 'ultima-prueba-FALLIDA.txt') -Value $resumen -Encoding utf8 }
if ($ok) { exit 0 } else { exit 1 }
