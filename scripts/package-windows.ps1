param([string]$Destination='target/dist',[string]$JdkHome)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
if($JdkHome){
    if(-not (Test-Path -LiteralPath (Join-Path $JdkHome 'bin/jpackage.exe'))){throw 'A Java 17 JDK with jpackage is required.'}
    $env:JAVA_HOME=(Resolve-Path -LiteralPath $JdkHome).Path
    $env:PATH=(Join-Path $env:JAVA_HOME 'bin')+';'+$env:PATH
}
$runtimeVersion=(& java --version | Select-Object -First 1)
if($runtimeVersion -notmatch '(?:openjdk|java) 17\.0\.(\d+)' -or [int]$Matches[1] -lt 21){
    throw 'Use a vendor-patched Java 17 runtime (17.0.21 or later), verify its current security advisories, and pass -JdkHome. System Java is not replaced.'
}
mvn -B verify
if ($LASTEXITCODE -ne 0) { throw 'Build or tests failed.' }
. (Join-Path $PSScriptRoot 'javafx-runtime.ps1')
$runtimeJars=Get-TankArenaJavaFxJars
# A fresh allowlisted staging directory prevents old jars and local files entering a release.
$staging=Join-Path 'target' ('package-input-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $staging | Out-Null
foreach($runtimeJar in $runtimeJars){Copy-Item -LiteralPath $runtimeJar.FullName -Destination $staging}
Copy-Item -LiteralPath 'target/tank-arena-1.0-SNAPSHOT.jar' -Destination (Join-Path $staging 'tank-arena.jar')
if (Test-Path (Join-Path $Destination 'TankArena')) { throw 'Destination already contains TankArena. Choose another destination.' }
& jpackage --type app-image --name TankArena --app-version 1.3.0 --vendor 'Tank Arena' --description 'Tactical tank combat with expanded arenas, regeneration and six-player multiplayer' --input $staging --dest $Destination --main-jar tank-arena.jar --main-class com.tankarena.Main --add-modules java.desktop,java.logging,java.xml,jdk.unsupported,java.management,jdk.crypto.ec --jlink-options '--strip-debug --no-man-pages --no-header-files --compress=2' --java-options '-Xmx512m'
if ($LASTEXITCODE -ne 0) { throw 'jpackage failed. Use a Java 17 JDK with jpackage and jlink available.' }
Write-Output "Application image created at $Destination/TankArena. Launch TankArena.exe on the target Windows machine to validate it."
