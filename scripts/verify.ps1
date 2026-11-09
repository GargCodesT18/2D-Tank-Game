param([switch]$Desktop, [switch]$Benchmark)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
mvn -B verify
if ($LASTEXITCODE -ne 0) { throw 'Maven regression tests failed.' }
. (Join-Path $PSScriptRoot 'javafx-runtime.ps1')
$javaFxJars = Get-TankArenaJavaFxJars | ForEach-Object { $_.FullName }
if (-not $javaFxJars) { throw 'JavaFX runtime jars were not resolved.' }
$classPath = 'target/test-classes;target/classes;' + ($javaFxJars -join ';')
& java -cp $classPath com.tankarena.MultiplayerSmokeCheck
if ($LASTEXITCODE -ne 0) { throw 'Legacy multiplayer/single-player regression failed.' }
if ($Benchmark) {
    & java -cp $classPath com.tankarena.SimulationBenchmark
    if ($LASTEXITCODE -ne 0) { throw 'Simulation benchmark failed.' }
}
if ($Desktop) {
    $modules = ($javaFxJars | ForEach-Object { Split-Path -Parent $_ }) -join ';'
    & java --module-path $modules --add-modules javafx.controls -cp 'target/classes;target/test-classes' com.tankarena.RenderVerification
    if ($LASTEXITCODE -ne 0) { throw 'Desktop verification failed.' }
}
