$root=(Resolve-Path "$PSScriptRoot/../..").Path
$state=Join-Path $root 'work/local'
if(Test-Path "$state/processes.json"){
    foreach($entry in (Get-Content "$state/processes.json" -Raw | ConvertFrom-Json)){
        $p=Get-Process -Id $entry.Id -ErrorAction SilentlyContinue
        if($p -and $p.StartTime.ToUniversalTime() -eq ([datetime]$entry.StartTime).ToUniversalTime()){ $p.Kill() }
    }
}
if(Test-Path "$env:LOCALAPPDATA/PTQD-MVP/local-pg-55432/postmaster.pid"){ & 'C:\Program Files\PostgreSQL\18\bin\pg_ctl.exe' stop -D "$env:LOCALAPPDATA/PTQD-MVP/local-pg-55432" -m fast -w }
