param([switch]$Packaged,[string]$ImageRoot='target/v1.3-release-final/TankArena',[int]$SoakSeconds=0)
$ErrorActionPreference='Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
. (Join-Path $PSScriptRoot 'javafx-runtime.ps1')
$modules=(Get-TankArenaJavaFxJars | ForEach-Object {$_.DirectoryName}) -join ';'
$javaCommand='dependencies/security-tools/jdk/jdk-17.0.21+9/bin/java.exe'
$classPath='target/classes;target/test-classes'
if($Packaged){$javaCommand=Join-Path $ImageRoot 'runtime/bin/java.exe';$modules=Join-Path $ImageRoot 'app';$classPath=(Join-Path $ImageRoot 'app/tank-arena.jar')+';target/test-classes'}
$main='com.tankarena.V13DesktopVerification'
if($SoakSeconds -gt 0){$main='com.tankarena.V13SoakVerification'}
$checkStarted=[DateTime]::UtcNow
Write-Output 'Launching v1.3 JavaFX verifier.'
& $javaCommand -Xmx512m '-Dglass.win.uiScale=1' ('-Dtankarena.verification.soak.seconds='+$SoakSeconds) --module-path $modules --add-modules javafx.controls '-Dtankarena.settings.file=verification/v1.3/results/settings.properties' -cp $classPath $main
if($LASTEXITCODE -ne 0){throw 'v1.3 desktop verification failed.'}
$resultFile='verification/v1.3/results/pass.txt'
if($SoakSeconds -gt 0){$resultFile='verification/v1.3/soak.txt'}
if(-not(Test-Path -LiteralPath $resultFile) -or (Get-Item -LiteralPath $resultFile).LastWriteTimeUtc -lt $checkStarted){throw 'Verifier exited without fresh completion evidence.'}
