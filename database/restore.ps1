# Restaura un respaldo (.dump de pg_dump) en una base de datos.
#
# Uso normal (seguro): restaura en una base NUEVA para revisarla.
#   .\restore.ps1 -Backup C:\TrailerSys-Respaldos\diarios\trailersys-20261229.dump
#   (crea "trailersys_restore"; si ya existe, falla y no toca nada)
#
# -Replace borra la base destino antes de restaurar. Candados:
#   - Si la base destino es "trailersys" (la real) o no termina en
#     _restore, _prueba o _e2e, pide escribir su nombre para confirmar y
#     antes hace una copia de lo que hay ahora (en .\antes-de-restaurar).
#   - Contra un servidor que no es esta PC (Neon, Render...) se niega,
#     salvo que se agregue -PermitirServidorRemoto (y igual pide confirmar).
param([Parameter(Mandatory=$true)][string]$Backup,[string]$Database='trailersys_restore',
      [string]$Server='localhost',[int]$Port=5432,[string]$Username='postgres',[switch]$Replace,
      [switch]$PermitirServidorRemoto)
$ErrorActionPreference = 'Stop'
$resolvedBackup = (Resolve-Path -LiteralPath $Backup).Path
$esLocal = $Server -in @('localhost', '127.0.0.1', '::1')
$esBaseDePrueba = $Database -match '_(restore|restauracion_prueba|prueba|e2e)$'

if (-not $esLocal -and -not $PermitirServidorRemoto) {
    throw "El servidor '$Server' no es esta PC. Si de verdad quieres restaurar en produccion, lee EMERGENCIA.md (paso 8) y agrega -PermitirServidorRemoto."
}

if ($Replace) {
    if (-not $esBaseDePrueba -or -not $esLocal) {
        Write-Warning "Vas a BORRAR la base '$Database' en '$Server' y reemplazarla por el respaldo:"
        Write-Warning "  $resolvedBackup"
        Write-Warning "Todo lo que se guardo despues de ese respaldo se pierde."
        $escrito = Read-Host "Escribe el nombre de la base ($Database) para continuar, o Enter para cancelar"
        if ($escrito -cne $Database) { Write-Host "Cancelado. No se toco nada."; exit 1 }

        # Copia de lo que hay ahora, por si el respaldo elegido no era el correcto.
        $existe = & psql --host=$Server --port=$Port --username=$Username -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname = '$Database'"
        if ($existe -eq '1') {
            $carpeta = Join-Path $PSScriptRoot 'antes-de-restaurar'
            New-Item -ItemType Directory -Force $carpeta | Out-Null
            $copia = Join-Path $carpeta ("{0}-{1:yyyyMMdd-HHmmss}.dump" -f $Database, (Get-Date))
            Write-Host "Copiando la base actual en $copia ..."
            & pg_dump --host=$Server --port=$Port --username=$Username --format=custom --file=$copia $Database
            if ($LASTEXITCODE -ne 0) { throw "No se pudo copiar la base actual (pg_dump codigo $LASTEXITCODE). No se borro nada." }
        }
    }
    & dropdb --host=$Server --port=$Port --username=$Username --if-exists $Database
    if ($LASTEXITCODE -ne 0) { throw "dropdb termino con codigo $LASTEXITCODE" }
}
& createdb --host=$Server --port=$Port --username=$Username $Database
if ($LASTEXITCODE -ne 0) { throw "createdb termino con codigo $LASTEXITCODE (si la base ya existe, usa otro -Database)" }
& pg_restore --host=$Server --port=$Port --username=$Username --dbname=$Database --clean --if-exists --no-owner --exit-on-error --verbose $resolvedBackup
if ($LASTEXITCODE -ne 0) { throw "pg_restore termino con codigo $LASTEXITCODE" }
Write-Host "Restauracion completada en: $Database"
