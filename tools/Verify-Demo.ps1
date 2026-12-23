# Requires PowerShell 7 and JAVA_HOME_21 pointing to JDK 21.
param()

$ErrorActionPreference = 'Stop'
if (-not $env:JAVA_HOME_21) {
    throw 'Set JAVA_HOME_21 to a JDK 21 installation.'
}
$demoJava = Join-Path $env:JAVA_HOME_21 'bin/java.exe'
if (-not (Test-Path -LiteralPath $demoJava -PathType Leaf)) {
    throw 'JAVA_HOME_21 must contain bin/java.exe.'
}

$demoRoot = Split-Path -Parent $PSScriptRoot
$demoVersion = (Select-String '^mod_version=(.+)$' (Join-Path $demoRoot 'gradle.properties')).Matches[0].Groups[1].Value
$evidencePath = Join-Path $demoRoot "release/v$demoVersion/evidence"
$runName = [DateTime]::Now.ToString('yyyyMMdd-HHmmss-fff')
$logPath = Join-Path $evidencePath "verification-$runName.log"
$savedJavaHome = $env:JAVA_HOME
$savedPath = $env:Path

New-Item -Path $evidencePath -ItemType Directory -Force | Out-Null
Push-Location -LiteralPath $demoRoot
try {
    $env:JAVA_HOME = $env:JAVA_HOME_21
    $env:Path = "$(Join-Path $env:JAVA_HOME_21 'bin');$env:Path"
    $javaVersion = & $demoJava -version 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0 -or $javaVersion -notmatch 'version "21(?:\.|")') {
        throw 'The configured Java runtime is not version 21.'
    }
    $javaVersion | Set-Content -LiteralPath $logPath
    'gradlew.bat :spaceindustry-core:test :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:build --rerun-tasks --console=plain' |
        Add-Content -LiteralPath $logPath
    & .\gradlew.bat :spaceindustry-core:test :spaceindustry-neoforge:runGameTestServer :spaceindustry-neoforge:build --rerun-tasks --console=plain 2>&1 |
        Tee-Object -FilePath $logPath -Append
    if ($LASTEXITCODE -ne 0) {
        throw "Demo build or tests failed. See $logPath"
    }

    $jarPath = Join-Path $demoRoot "spaceindustry-neoforge/build/libs/spaceindustry-$demoVersion.jar"
    $archive = [IO.Compression.ZipFile]::OpenRead($jarPath)
    try {
        $entryNames = $archive.Entries.FullName
        $forbidden = $entryNames | Where-Object { $_ -match '(?i)(gametest|empty_.*\.nbt|^com/simibubi/create/|^dev/engine_room/flywheel/)' }
        if ($forbidden) {
            throw "Unexpected release entries: $($forbidden -join ', ')"
        }
        foreach ($required in @(
                'META-INF/neoforge.mods.toml',
                'META-INF/accesstransformer.cfg',
                'spaceindustry.mixins.json',
                'com/spaceindustry/neoforge/demo/FirstFire.class',
                'com/spaceindustry/neoforge/demo/FirstFireLogistics.class',
                'com/spaceindustry/neoforge/event/GreenhouseCropHandler.class',
                'com/spaceindustry/neoforge/compat/create/mixin/BoilerDataMixin.class',
                'com/spaceindustry/neoforge/compat/create/mixin/BasinBlockEntityMixin.class',
                'com/spaceindustry/core/steam/ComponentThermalSteamSolver.class')) {
            if ($null -eq $archive.GetEntry($required)) {
                throw "Missing release entry: $required"
            }
        }
    } finally {
        $archive.Dispose()
    }

    $core = Get-ChildItem 'spaceindustry-core/build/test-results/test' -Filter 'TEST-*.xml' |
        ForEach-Object { ([xml](Get-Content -LiteralPath $_.FullName -Raw)).testsuite }
    $hardFailures = $core | Where-Object { [int]$_.errors -ne 0 -or [int]$_.failures -ne 0 -or [int]$_.skipped -ne 0 }
    $gameResults = Select-String -LiteralPath $logPath -Pattern 'All (\d+) required tests passed'
    if (-not $core -or $hardFailures -or -not $gameResults) {
        throw "Missing or failing verification summaries. See $logPath"
    }
    $coreCount = ($core | ForEach-Object { [int]$_.tests } | Measure-Object -Sum).Sum
    $gameCount = $gameResults[-1].Matches[0].Groups[1].Value
    @(
        "Core: $coreCount passed in $(@($core).Count) suites",
        "GameTest: $gameCount passed",
        "JAR entries: $($entryNames.Count), zero forbidden entries",
        "JAR: $jarPath",
        "SHA256: $((Get-FileHash -LiteralPath $jarPath -Algorithm SHA256).Hash)",
        "Log: $logPath"
    ) | Tee-Object -FilePath $logPath -Append
} finally {
    Pop-Location
    $env:JAVA_HOME = $savedJavaHome
    $env:Path = $savedPath
}
