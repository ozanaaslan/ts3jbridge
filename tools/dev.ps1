# Builds the plugin or its modules and copies them into TeamSpeak. CLion's run configurations (.run) use it.
#
#   tools\dev.ps1 modules all          every module (without the example)
#   tools\dev.ps1 modules video,direct only these
#   tools\dev.ps1 scripts              the JavaScript modules of examples\js
#   tools\dev.ps1 plugin               the plugin itself: native part, runtime, API, Qt and documentation
#   tools\dev.ps1 everything           plugin and modules
#   tools\dev.ps1 test                 builds everything and runs all tests, copies nothing
#
# -BuildOnly copies nothing. -Target is another folder than %APPDATA%\TS3Client\plugins.
param(
    [Parameter(Mandatory = $true)][ValidateSet('modules', 'scripts', 'plugin', 'everything', 'test')][string]$What,
    [string]$Names = 'all',
    [switch]$BuildOnly,
    [string]$Target = "$env:APPDATA\TS3Client\plugins"
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$copies = -not $BuildOnly -and $What -ne 'test'

function Stop-With([string]$text) {
    Write-Host ''
    Write-Host $text -ForegroundColor Red
    exit 1
}

function Assert-Closed {
    if ($copies -and (Get-Process 'ts3client*' -ErrorAction SilentlyContinue)) {
        Stop-With 'TeamSpeak is running. Close it completely (also in the tray), then click again. Nothing was copied.'
    }
}

function Find-First([string[]]$patterns) {
    foreach ($p in $patterns) {
        $found = Get-Item $p -ErrorAction SilentlyContinue | Sort-Object { [regex]::Replace($_.FullName, '\d+', { $args[0].Value.PadLeft(6, '0') }) } | Select-Object -Last 1
        if ($found) { return $found.FullName }
    }
}

function Invoke-Tool([string]$exe, [string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) { Stop-With "That did not work, see above. Nothing was copied." }
}

function Set-Java {
    $wanted = @($env:JAVA_HOME, "$env:ProgramFiles\Java\jdk-25*", "$env:ProgramFiles\Eclipse Adoptium\jdk-25*", "$env:USERPROFILE\.jdks\*25*") | Where-Object { $_ }
    foreach ($w in $wanted) {
        $java = Find-First @($w)
        if ($java -and (Test-Path "$java\release") -and (Select-String -Path "$java\release" -Pattern 'JAVA_VERSION="25' -Quiet)) {
            $env:JAVA_HOME = $java
            return
        }
    }
    Stop-With 'No JDK 25 found. Install one, or set JAVA_HOME.'
}

function Invoke-Maven([string[]]$arguments) {
    Set-Java
    $mvn = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
    if (-not $mvn) { $mvn = Find-First @("$env:USERPROFILE\.m2\wrapper\dists\apache-maven-3.9*\*\apache-maven-*\bin\mvn.cmd") }
    if (-not $mvn) { Stop-With 'Maven 3.9 was not found. Install it, or put it into PATH.' }
    Invoke-Tool $mvn (@('-B', '-ntp', '-q', '-T', '1C', '-f', "$root\pom.xml") + $arguments)
}

function Invoke-Native {
    $clion = Find-First @("$env:LOCALAPPDATA\Programs\CLion*\bin", "$env:ProgramFiles\JetBrains\CLion*\bin")
    if ($clion) { $env:PATH += ";$clion\cmake\win\x64\bin;$clion\ninja\win\x64;$clion\mingw\bin" }
    if (-not (Get-Command cmake -ErrorAction SilentlyContinue)) { Stop-With 'CMake was not found. Install it, or put it into PATH.' }
    Write-Host 'Building the native part'
    if (-not (Test-Path "$root\build\CMakeCache.txt")) {
        $how = @('-S', $root, '-B', "$root\build", '-DCMAKE_BUILD_TYPE=Release')
        if (Get-Command ninja -ErrorAction SilentlyContinue) { $how += @('-G', 'Ninja') }
        Invoke-Tool cmake $how
    }
    Invoke-Tool cmake @('--build', "$root\build", '--config', 'Release')
}

function Copy-Checked([string]$from, [string]$folder) {
    New-Item -ItemType Directory -Force $folder | Out-Null
    $to = Join-Path $folder (Split-Path $from -Leaf)
    Copy-Item $from $to -Force
    if ((Get-FileHash $from).Hash -ne (Get-FileHash $to).Hash) { Stop-With "$to could not be copied correctly." }
    Write-Host "  copied $(Split-Path $from -Leaf)"
}

function Copy-Plugin {
    $stage = "$root\tsjava-dist\target\stage\plugins"
    $home_ = "$Target\tsjava"
    New-Item -ItemType Directory -Force $home_ | Out-Null
    # lib belongs to the plugin alone, and an old version of a library must not stay next to a new one.
    robocopy "$stage\tsjava\lib" "$home_\lib" /MIR /NJH /NJS /NDL /NP /NFL | Out-Null
    if ($LASTEXITCODE -ge 8) { Stop-With 'The libraries could not be copied.' }
    foreach ($folder in 'docs', 'licenses') { Copy-Item "$stage\tsjava\$folder" $home_ -Recurse -Force }
    Copy-Item "$stage\tsjava\preview.cmd" $home_ -Force
    # Never touched if they are there: the settings, the modules, jvm.options and the Java runtime (large, rarely changes).
    if (-not (Test-Path "$home_\jvm.options")) { Copy-Item "$stage\tsjava\jvm.options" $home_ }
    if (-not (Test-Path "$home_\jre-win64\bin\java.exe")) { Copy-Item "$stage\tsjava\jre-win64" $home_ -Recurse -Force }
    Write-Host '  copied libraries and documentation'
    Copy-Checked "$stage\tsjava_win64.dll" $Target
}

$modules = Get-ChildItem "$root\tsjava-*\src\main\resources\module.json" -ErrorAction SilentlyContinue |
    ForEach-Object { $_.FullName.Substring($root.Length + 1).Split('\')[0] -replace '^tsjava-', '' } | Sort-Object -Unique
$chosen = if ($Names -eq 'all') { $modules | Where-Object { $_ -ne 'example-module' } } else { $Names.Split(',') | ForEach-Object { $_.Trim() } }
foreach ($m in $chosen) { if ($modules -notcontains $m) { Stop-With "There is no module '$m'. There are: $($modules -join ', ')" } }

$start = Get-Date
Assert-Closed
switch ($What) {
    'scripts' { }
    'modules' {
        if (-not (Test-Path "$root\build\out")) { Invoke-Native } # some modules contain small native programs
        Write-Host "Building $($chosen -join ', ')"
        Invoke-Maven @('package', '-DskipTests', '-pl', (($chosen | ForEach-Object { "tsjava-$_" }) -join ','), '-am')
    }
    'plugin' {
        Invoke-Native
        Write-Host 'Building the plugin'
        Invoke-Maven @('package', '-DskipTests', '-Pdist', '-pl', 'tsjava-dist', '-am')
    }
    'everything' {
        Invoke-Native
        Write-Host 'Building the plugin and all modules'
        Invoke-Maven @('package', '-DskipTests', '-Pdist')
    }
    'test' {
        Invoke-Native
        Write-Host 'Building everything and running all tests, this takes a few minutes'
        Invoke-Maven @('package', '-Pdist')
        Invoke-Tool "$root\build\out\tsjava_harness.exe" @("$root\tsjava-dist\target\stage\plugins\tsjava_win64.dll")
    }
}
if ($copies) {
    Assert-Closed # it may have been started in the meantime
    Write-Host "Copying to $Target"
    if ($What -in 'plugin', 'everything') { Copy-Plugin }
    if ($What -in 'modules', 'everything') { foreach ($m in $chosen) { Copy-Checked "$root\tsjava-$m\target\$m.jar" "$Target\tsjava\modules" } }
    if ($What -eq 'scripts') { foreach ($f in Get-ChildItem "$root\examples\js\*.js") { Copy-Checked $f.FullName "$Target\tsjava\modules" } }
}
Write-Host ''
Write-Host ("Done in {0:n0} s.{1}" -f ((Get-Date) - $start).TotalSeconds, $(if ($copies) { ' You can start TeamSpeak now.' })) -ForegroundColor Green
exit 0
