<#
.SYNOPSIS
  Prueba de restauración controlada: restaura el respaldo más reciente (o el indicado) en una
  base DESECHABLE y verifica integridad. Nunca toca la base de desarrollo.
.DESCRIPTION
  La base destino debe existir, ser propiedad del usuario de la aplicación y su nombre debe
  terminar en "_restore_test". Se vacía antes y después de la prueba.
#>
[CmdletBinding()]
param(
    [string]$BackupDir = '',
    [string]$Manifest = '',
    [string]$TargetDb = 'sonrisa_restore_test',
    [switch]$Keep
)
if (-not $BackupDir) { $BackupDir = Join-Path $PSScriptRoot '..\..\backups' }
. (Join-Path $PSScriptRoot 'common.ps1')
Import-SonrisaEnv
$t = Get-DbTarget

if ($TargetDb -notmatch '_restore_test$') { throw "Por seguridad la base destino debe terminar en '_restore_test'." }
if ($TargetDb -eq $t.Db) { throw 'La base destino no puede ser la base de origen.' }

if (-not $Manifest) {
    $latest = Get-ChildItem -LiteralPath $BackupDir -Filter 'manifest_*.json' | Sort-Object Name | Select-Object -Last 1
    if (-not $latest) { throw "No hay manifiestos en $BackupDir. Ejecuta backup.ps1 primero." }
    $Manifest = $latest.FullName
}
$m = Get-Content -LiteralPath $Manifest -Raw -Encoding UTF8 | ConvertFrom-Json
$dump = Join-Path (Split-Path $Manifest -Parent) $m.dump.file
$failures = New-Object System.Collections.Generic.List[string]
function Check([bool]$ok, [string]$msg) { if ($ok) { Write-Host "OK   $msg" } else { Write-Host "FALLO $msg"; $failures.Add($msg) } }

Write-Host "Manifiesto: $(Split-Path $Manifest -Leaf)  |  destino: $TargetDb"
Check ((Get-FileHash $dump -Algorithm SHA256).Hash -eq $m.dump.sha256) 'Huella SHA-256 del volcado coincide con el manifiesto'

# Residuos autorizados: esquemas desechables de pruebas de integracion que versiones anteriores del respaldo arrastraron.
# Solo se eliminan dentro de la base *_restore_test (comprobado arriba) y solo estos nombres exactos.
$AuthorizedResidualSchemas = @('it_3eee1559c25745e7', 'it_dd5f24b3c40d4fd3')
function Reset-Target {
    $drops = ($AuthorizedResidualSchemas | ForEach-Object { "drop schema if exists $_ cascade;" }) -join ' '
    Invoke-Psql $TargetDb ("drop schema if exists public cascade; create schema public; " + $drops) | Out-Null
}
Reset-Target
$env:PGPASSWORD = $env:SONRISA_DB_PASSWORD
& (Get-PgTool 'pg_restore') -h $t.Host -p $t.Port -U $t.User -d $TargetDb --no-owner --no-privileges --exit-on-error $dump
Check ($LASTEXITCODE -eq 0) 'pg_restore terminó sin errores'

if ($LASTEXITCODE -eq 0) {
    $flywaySql = "select coalesce((select version from flyway_schema_history where success order by installed_rank desc limit 1),'(sin migraciones)') where to_regclass('public.flyway_schema_history') is not null union all select '(sin migraciones)' where to_regclass('public.flyway_schema_history') is null"
    $flyway = ((Invoke-Psql $TargetDb $flywaySql) | Select-Object -First 1).ToString().Trim()
    Check ($flyway -eq $m.flywayVersion) "Versión de migraciones restaurada ($flyway) = origen ($($m.flywayVersion))"
    $restored = Get-TableCounts $TargetDb
    $expected = $m.tableCounts
    foreach ($p in $expected.PSObject.Properties) {
        $got = if ($restored.Contains($p.Name)) { $restored[$p.Name] } else { -1 }
        Check ($got -eq [int64]$p.Value) "Tabla $($p.Name): $got filas (origen $($p.Value))"
    }
    Check ($restored.Count -eq @($expected.PSObject.Properties).Count) "Cantidad de tablas: $($restored.Count)"
}

if ($m.storageArchive) {
    $zip = Join-Path (Split-Path $Manifest -Parent) $m.storageArchive.file
    Check ((Get-FileHash $zip -Algorithm SHA256).Hash -eq $m.storageArchive.sha256) 'Huella SHA-256 del archivo de almacenamiento coincide'
    $tmp = Join-Path ([IO.Path]::GetTempPath()) ("sonrisa_restore_" + [guid]::NewGuid().ToString('N'))
    try {
        Expand-Archive -LiteralPath $zip -DestinationPath $tmp
        foreach ($f in $m.storageFiles) {
            $p = Join-Path $tmp ($f.path.Replace('/', '\'))
            Check ((Test-Path $p) -and ((Get-FileHash $p -Algorithm SHA256).Hash -eq $f.sha256)) "Archivo restaurado íntegro: $($f.path)"
        }
    }
    finally { if (Test-Path $tmp) { Remove-Item -LiteralPath $tmp -Recurse -Force } }
}
else { Write-Host 'INFO sin archivos de almacenamiento en este respaldo' }

if (-not $Keep) { Reset-Target }
if ($failures.Count -gt 0) { Write-Host "`nRESTAURACIÓN NO VERIFICADA: $($failures.Count) fallo(s)."; exit 1 }
Write-Host "`nRESTAURACIÓN VERIFICADA."
