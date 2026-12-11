# Funciones comunes de respaldo/restauración de Sonrisa. Se usa con dot-sourcing.
# Nunca imprime contraseñas ni el contenido de .env.local.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$script:RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path

function Import-SonrisaEnv {
    # Variables ya definidas en el entorno tienen prioridad; .env.local solo completa las que faltan.
    $file = Join-Path $script:RepoRoot 'backend\.env.local'
    if (Test-Path $file) {
        foreach ($line in Get-Content -LiteralPath $file -Encoding UTF8) {
            if ($line -match '^\s*([A-Z0-9_]+)\s*=\s*(.*)\s*$' -and -not (Test-Path "Env:$($Matches[1])")) {
                Set-Item -Path "Env:$($Matches[1])" -Value $Matches[2]
            }
        }
    }
    foreach ($name in 'SONRISA_DB_URL', 'SONRISA_DB_USER', 'SONRISA_DB_PASSWORD') {
        if (-not (Test-Path "Env:$name") -or [string]::IsNullOrEmpty((Get-Item "Env:$name").Value)) {
            throw "Falta la variable $name (defínela en backend\.env.local o en el entorno)."
        }
    }
}

function Get-DbTarget {
    if ($env:SONRISA_DB_URL -notmatch '^jdbc:postgresql://([^:/]+)(?::(\d+))?/([^?]+)') {
        throw 'SONRISA_DB_URL no tiene el formato jdbc:postgresql://host[:puerto]/base'
    }
    [pscustomobject]@{
        Host = $Matches[1]
        Port = $(if ($Matches[2]) { $Matches[2] } else { '5432' })
        Db   = $Matches[3]
        User = $env:SONRISA_DB_USER
    }
}

function Get-PgTool([string]$Name) {
    $candidates = @()
    if ($env:SONRISA_PG_BIN) { $candidates += (Join-Path $env:SONRISA_PG_BIN "$Name.exe") }
    $cmd = Get-Command $Name -ErrorAction SilentlyContinue
    if ($cmd) { $candidates += $cmd.Source }
    $candidates += "C:\Program Files\PostgreSQL\17\bin\$Name.exe"
    foreach ($c in $candidates) { if (Test-Path $c) { return $c } }
    throw "No se encontró $Name. Define SONRISA_PG_BIN con la carpeta bin de PostgreSQL."
}

function Invoke-Psql([string]$Db, [string]$Sql) {
    $t = Get-DbTarget
    $env:PGPASSWORD = $env:SONRISA_DB_PASSWORD
    $out = & (Get-PgTool 'psql') -h $t.Host -p $t.Port -U $t.User -d $Db -X -A -t -v ON_ERROR_STOP=1 -c $Sql
    if ($LASTEXITCODE -ne 0) { throw "psql falló sobre la base $Db" }
    return $out
}

function Get-TableCounts([string]$Db) {
    $tables = Invoke-Psql $Db "select table_name from information_schema.tables where table_schema='public' and table_type='BASE TABLE' order by 1"
    $result = [ordered]@{}
    foreach ($tn in $tables) {
        if ($tn) { $result[$tn] = [int64](Invoke-Psql $Db "select count(*) from public.""$tn""") }
    }
    return $result
}
