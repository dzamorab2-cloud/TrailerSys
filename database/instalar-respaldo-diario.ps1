# Registra (o actualiza) la tarea programada de Windows que hace la copia
# diaria de la base "trailersys". Se corre una sola vez, sin ser
# administrador, desde la carpeta del proyecto:
#
#   powershell -ExecutionPolicy Bypass -File database\instalar-respaldo-diario.ps1
#
# La tarea corre con tu usuario: todos los dias a las 13:00 y tambien al
# iniciar sesion. Si la PC estaba apagada a esa hora, corre apenas se
# pueda. respaldo-diario.ps1 hace una sola copia por dia aunque la tarea
# se dispare dos veces.
# Para quitarla: Unregister-ScheduledTask -TaskName "TrailerSys - Respaldo diario"
param([string]$Hora = "13:00")
$ErrorActionPreference = "Stop"
$script = Join-Path $PSScriptRoot "respaldo-diario.ps1"
$accion = New-ScheduledTaskAction -Execute "powershell.exe" `
  -Argument "-NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$script`""
$disparadores = @(
  (New-ScheduledTaskTrigger -Daily -At $Hora),
  (New-ScheduledTaskTrigger -AtLogOn -User "$env:USERDOMAIN\$env:USERNAME")
)
$disparadores[1].Delay = "PT5M"   # 5 minutos despues de iniciar sesion, para que PostgreSQL ya este arriba
$ajustes = New-ScheduledTaskSettingsSet -StartWhenAvailable -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries `
  -ExecutionTimeLimit (New-TimeSpan -Hours 2) -MultipleInstances IgnoreNew
Register-ScheduledTask -TaskName "TrailerSys - Respaldo diario" -Action $accion -Trigger $disparadores -Settings $ajustes `
  -Description "Copia diaria de la base trailersys en C:\TrailerSys-Respaldos (ver RESPALDOS.md)" -Force | Out-Null
Write-Host "Tarea 'TrailerSys - Respaldo diario' lista: todos los dias a las $Hora y al iniciar sesion."
