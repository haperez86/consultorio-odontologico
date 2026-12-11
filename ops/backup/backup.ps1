<#
.SYNOPSIS
  Respaldo de PostgreSQL y del almacenamiento privado de Sonrisa.
.DESCRIPTION
  Genera en la carpeta de salida (por defecto <repo>\backups, ignorada por Git):
    sonrisa_<fecha>.dump      volcado de PostgreSQL (formato custom)
    storage_<fecha>.zip       copia del almacenamiento privado (si existe y no está vacío)
    manifest_<fecha>.json     huellas SHA-256, versión de migraciones y recuentos por tabla
  Los respaldos contienen datos sensibles: no los subas a Git ni los compartas sin cifrar.
#>
[CmdletBinding()]
param(
    [string]$OutDir = '',
    [string]$StorageRoot = ''
)
if (-not $OutDir) { $OutDir = Join-Path $PSScriptRoot '..\..\backups' }
. (Join-Path $PSScriptRoot 'common.ps1')
Import-SonrisaEnv

if (-not $StorageRoot) {
    $StorageRoot = $(if ($env:SONRISA_STORAGE_ROOT) { $env:SONRISA_STORAGE_ROOT } else { Join-Path $script:RepoRoot 'backend\var\storage' })
}
$t = Get-DbTarget
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$OutDir = (Resolve-Path $OutDir).Path
$stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$dump = Join-Path $OutDir "sonrisa_$stamp.dump"

Write-Host "Respaldando base '$($t.Db)' en $($t.Host):$($t.Port)..."
$env:PGPASSWORD = $env:SONRISA_DB_PASSWORD
& (Get-PgTool 'pg_dump') -h $t.Host -p $t.Port -U $t.User -d $t.Db -Fc --no-owner --no-privileges --exclude-schema=it_* -f $dump
if ($LASTEXITCODE -ne 0) { throw 'pg_dump falló' }

$storageZip = $null
if ((Test-Path $StorageRoot) -and (Get-ChildItem -LiteralPath $StorageRoot -Recurse -File -ErrorAction SilentlyContinue | Select-Object -First 1)) {
    $storageZip = Join-Path $OutDir "storage_$stamp.zip"
    Compress-Archive -Path (Join-Path $StorageRoot '*') -DestinationPath $storageZip -CompressionLevel Optimal
}

$storageFiles = @()
if (Test-Path $StorageRoot) {
    $rootFull = (Resolve-Path $StorageRoot).Path.TrimEnd('\')
    $storageFiles = @(Get-ChildItem -LiteralPath $StorageRoot -Recurse -File | ForEach-Object {
            [ordered]@{ path = $_.FullName.Substring($rootFull.Length + 1).Replace('\', '/'); bytes = $_.Length; sha256 = (Get-FileHash $_.FullName -Algorithm SHA256).Hash }
        })
}

$flywaySql = "select coalesce((select version from flyway_schema_history where success order by installed_rank desc limit 1),'(sin migraciones)') where to_regclass('public.flyway_schema_history') is not null union all select '(sin migraciones)' where to_regclass('public.flyway_schema_history') is null"
$flyway = (Invoke-Psql $t.Db $flywaySql) | Select-Object -First 1
$manifest = [ordered]@{
    createdUtc     = (Get-Date).ToUniversalTime().ToString('o')
    database       = $t.Db
    flywayVersion  = "$flyway".Trim()
    dump           = [ordered]@{ file = (Split-Path $dump -Leaf); bytes = (Get-Item $dump).Length; sha256 = (Get-FileHash $dump -Algorithm SHA256).Hash }
    storageArchive = $(if ($storageZip) { [ordered]@{ file = (Split-Path $storageZip -Leaf); bytes = (Get-Item $storageZip).Length; sha256 = (Get-FileHash $storageZip -Algorithm SHA256).Hash } } else { $null })
    storageFiles   = $storageFiles
    tableCounts    = Get-TableCounts $t.Db
}
$manifestPath = Join-Path $OutDir "manifest_$stamp.json"
$manifest | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $manifestPath -Encoding UTF8

Write-Host "OK  volcado   : $dump"
if ($storageZip) { Write-Host "OK  storage   : $storageZip" } else { Write-Host 'OK  storage   : vacío o inexistente (omitido)' }
Write-Host "OK  manifiesto: $manifestPath"
