$ErrorActionPreference = 'Stop'

mvn test-compile
if ($LASTEXITCODE -ne 0) { throw 'Maven test compilation failed.' }

. (Join-Path $PSScriptRoot 'javafx-runtime.ps1')
$javaFxJars = Get-TankArenaJavaFxJars | ForEach-Object { $_.FullName }

$classPath = 'target/test-classes;target/classes;' + ($javaFxJars -join ';')
& java -cp $classPath com.tankarena.MultiplayerSmokeCheck
if ($LASTEXITCODE -ne 0) { throw 'Phase 7 room, lobby and multiplayer smoke check failed.' }

