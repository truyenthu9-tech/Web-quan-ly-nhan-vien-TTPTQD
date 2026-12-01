[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot/../..").Path
$javaCommand=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin\java.exe'}else{(Get-Command java -ErrorAction Stop).Source}
if (!(Test-Path $javaCommand)){throw "Java runtime not found: $javaCommand"}
$javaVersionOutput=& $env:ComSpec /d /c "`"$javaCommand`" -version 2>&1" | Out-String
if ($LASTEXITCODE -ne 0 -or $javaVersionOutput -notmatch 'version "25(?:\.|")'){throw 'Java 25 is required. Set JAVA_HOME or PATH to JDK 25.'}
& "$PSScriptRoot/Initialize.ps1"
$json=Get-Content "$root/work/local/settings.json" -Raw | ConvertFrom-Json
$s=@{}
foreach ($property in $json.PSObject.Properties) {$s[$property.Name]=$property.Value}
foreach ($k in $s.Keys) {if($k -notlike 'PG_*'){[Environment]::SetEnvironmentVariable($k,$s[$k],'Process')}}
Set-Location $root
$launched=@()
try {
    foreach ($component in 'services/auth-service','services/project-service','services/document-report-service','gateway') {
        $jar=Get-ChildItem "$component/target/*.jar" | Select-Object -First 1
        if (!$jar){throw "Build required for $component"}
        $name=Split-Path $component -Leaf
        $port=@{'auth-service'=8081;'project-service'=8082;'document-report-service'=8083;'gateway'=8080}[$name]
        if(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue){throw "Port $port already in use"}
        $relativeJar = "$component/target/$($jar.Name)"
        $p=Start-Process $javaCommand -ArgumentList @('-Xmx256m','-jar',$relativeJar) -WindowStyle Hidden -PassThru -RedirectStandardOutput "work/local/$name.log" -RedirectStandardError "work/local/$name.err"
        $launched+=$p
    }
    $web=Start-Process node -ArgumentList @('node_modules/vite/bin/vite.js') -WorkingDirectory "$root/web" -WindowStyle Hidden -PassThru -RedirectStandardOutput "$root/work/local/web.log" -RedirectStandardError "$root/work/local/web.err"
    $launched+=$web
    $launched | Select-Object Id,StartTime | ConvertTo-Json | Set-Content work/local/processes.json
    foreach ($port in 8081,8082,8083,8080,5173) {
        $url = if ($port -eq 5173) { "http://127.0.0.1:$port/" } else { "http://127.0.0.1:$port/actuator/health" }
        $deadline = [datetime]::UtcNow.AddSeconds(30)
        do {
            if ($launched.Where({$_.HasExited})) { throw 'A process exited during startup. Inspect work/local logs.' }
            try { $ready = (Invoke-WebRequest $url -TimeoutSec 2).StatusCode -eq 200 } catch { $ready = $false }
            if (!$ready) { Start-Sleep -Milliseconds 350 }
        } until ($ready -or [datetime]::UtcNow -gt $deadline)
        if (!$ready) { throw "Service health check timed out: $url" }
    }
} catch {foreach ($p in $launched){if (!$p.HasExited){$p.Kill()}};throw}
