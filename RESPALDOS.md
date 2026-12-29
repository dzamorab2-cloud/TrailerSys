# Copias de seguridad de la base de datos

## En la PC (base local `trailersys`)

| Qué | Dónde |
|---|---|
| Copias diarias (7), semanales (4) y mensuales (3) | `C:\TrailerSys-Respaldos\diarios`, `semanales`, `mensuales` |
| Estado de un vistazo | `C:\TrailerSys-Respaldos\ESTADO.txt` |
| Informes (copias y pruebas de restauración) | `C:\TrailerSys-Respaldos\informes` |

La carpeta queda fuera de OneDrive y fuera del proyecto. Así no ocupa espacio en la nube y nunca termina en GitHub.

- `database\respaldo-diario.ps1` hace la copia completa con `pg_dump` (formato custom). Después comprueba que el archivo se puede leer y borra solo las copias que pasan de 7/4/3. Cada copia ocupa unos 125 MB, unos 1,7 GB en total.
- La tarea programada **"TrailerSys - Respaldo diario"** lo ejecuta todos los días a las 13:00 y también al iniciar sesión. Si la PC estaba apagada a esa hora, corre al encenderla. Hace una sola copia por día. Para instalarla, ejecuta una sola vez `database\instalar-respaldo-diario.ps1`.
- Una vez al mes, `database\prueba-restauracion.ps1` restaura la última copia en una base aparte, `trailersys_restauracion_prueba`. Compara cuántas filas tienen usuarios, clientes, vehículos, conductores, cargas, viajes, facturas, pagos y mantenimientos, escribe un informe y borra esa base. La base real solo se lee.
- La contraseña de PostgreSQL sale de `%APPDATA%\postgresql\pgpass.conf`. No está escrita en ningún script.

**Cómo saber si funciona:** abre `C:\TrailerSys-Respaldos\ESTADO.txt`. Debe decir `OK` con la fecha de hoy o de ayer, y mostrar la fecha de la última prueba de restauración. Si dice `FALLO`, el motivo aparece ahí mismo. Si una prueba de restauración falla, aparece además `informes\ultima-prueba-FALLIDA.txt`.

**Copia a mano o prueba a mano:**

```powershell
powershell -ExecutionPolicy Bypass -File database\respaldo-diario.ps1 -Forzar
powershell -ExecutionPolicy Bypass -File database\prueba-restauracion.ps1
```

### Restaurar

1. Primero restaura en una base nueva y revísala. Esto no toca la real:

   ```powershell
   .\database\restore.ps1 -Backup C:\TrailerSys-Respaldos\diarios\trailersys-AAAAMMDD-HHMMSS.dump
   ```

   Crea `trailersys_restore`. Si ya existe, usa `-Database otro_nombre`.
2. Si está bien y de verdad hay que reemplazar la real, apaga el backend y agrega `-Database trailersys -Replace`. El script pide escribir el nombre de la base para confirmar. Antes de borrar, guarda una copia de lo que había en `database\antes-de-restaurar`.

### Riesgo que queda

Las copias están en el mismo disco que la base. Si el disco se daña o se pierde la PC, se pierde todo. Una mejora barata: copiar de vez en cuando la carpeta `C:\TrailerSys-Respaldos\mensuales` a una USB o a un disco externo.

## En producción (Neon)

- Neon Free permite volver la base a cualquier momento de las últimas 6 horas. Se hace en la consola de Neon: Branches → Restore. Ver EMERGENCIA.md, paso 8.
- Para una copia de Neon en la PC, se puede correr `pg_dump` con los datos de conexión de Neon (están en Render, en las variables `DB_*`). Esto todavía no está automatizado.
- Las copias nunca se suben como artefactos de GitHub Actions, porque el repositorio es público.
