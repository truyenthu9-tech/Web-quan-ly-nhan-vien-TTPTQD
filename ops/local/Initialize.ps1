[CmdletBinding()]
param([string]$PgBin = 'C:\Program Files\PostgreSQL\18\bin', [int]$Port = 55432)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../..").Path
Set-Location $root
$state = 'work/local'
$pgdata = Join-Path $env:LOCALAPPDATA 'PTQD-MVP/local-pg-55432'
$cfg = Join-Path $state 'settings.json'
New-Item -Type Directory -Force -Path $state | Out-Null
function New-Key {
    $bytes = New-Object byte[] 36
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $rng.GetBytes($bytes)
        [Convert]::ToBase64String($bytes)
    } finally {
        $rng.Dispose()
    }
}
if (!(Test-Path $cfg)) {
    $settings = @{ JWT_SECRET = (New-Key); BOOTSTRAP_DIRECTOR_USERNAME='giamdoc'; BOOTSTRAP_DIRECTOR_PASSWORD=(New-Key); BOOTSTRAP_ADMIN_USERNAME='quantri'; BOOTSTRAP_ADMIN_PASSWORD=(New-Key); PG_SUPER_PASSWORD=(New-Key); PG_PORT=$Port }
    foreach ($svc in 'auth','project','drs','gateway') {
        $settings["$($svc.ToUpper())_SERVICE_KEY"] = New-Key
        if ($svc -ne 'gateway') {
            $settings["$($svc.ToUpper())_DB_URL"]="jdbc:postgresql://127.0.0.1:$Port/ptqd_$svc"
            $settings["$($svc.ToUpper())_DB_USER"]="ptqd_$svc"
            $settings["$($svc.ToUpper())_DB_PASSWORD"]=New-Key
        }
    }
    $settings | ConvertTo-Json | Set-Content $cfg -Encoding utf8
}
$json = Get-Content $cfg -Raw | ConvertFrom-Json
$s = @{}
foreach ($property in $json.PSObject.Properties) {
    $s[$property.Name] = $property.Value
}
$Port = $s.PG_PORT
if (!(Test-Path "$pgdata/PG_VERSION")) {
    $pw = Join-Path $state 'init.pw'
    try {
        [IO.File]::WriteAllText($pw,$s.PG_SUPER_PASSWORD)
        & "$PgBin/initdb.exe" -D $pgdata -U ptqd_local --pwfile=$pw -A scram-sha-256 -E UTF8 --locale=C
        if ($LASTEXITCODE) {throw 'initdb failed'}
    } finally { if (Test-Path $pw) {Remove-Item -LiteralPath $pw} }
}
& "$PgBin/pg_ctl.exe" status -D $pgdata | Out-Null
if ($LASTEXITCODE) {
    & "$PgBin/pg_ctl.exe" start -D $pgdata -w -l "$state/postgres.log" -o "-p $Port -h 127.0.0.1"
    if ($LASTEXITCODE) {throw 'PostgreSQL startup failed'}
}
$previous = $env:PGPASSWORD
try {
    $env:PGPASSWORD=$s.PG_SUPER_PASSWORD
    foreach ($svc in 'auth','project','drs') {
        $role="ptqd_$svc"
        $pass=$s["$($svc.ToUpper())_DB_PASSWORD"]
        $sql=@"
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L','$role','$pass') WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='$role') \gexec
SELECT format('CREATE DATABASE %I OWNER %I','$role','$role') WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname='$role') \gexec
REVOKE ALL ON DATABASE $role FROM PUBLIC;
"@
        $sql | & "$PgBin/psql.exe" -X -v ON_ERROR_STOP=1 -h 127.0.0.1 -p $Port -U ptqd_local -d postgres
        if ($LASTEXITCODE) {throw "Database provisioning failed ($svc)"}
    }
} finally { $env:PGPASSWORD=$previous }
