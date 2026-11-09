param([switch]$Packaged,[string]$ImageRoot='target/polished-release/TankArena',[switch]$Profile,[string]$OutputDirectory='verification/gameplay',[switch]$Regeneration)
$ErrorActionPreference='Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
. (Join-Path $PSScriptRoot 'javafx-runtime.ps1')
$fx=Get-TankArenaJavaFxJars
$modules=($fx | ForEach-Object {$_.DirectoryName}) -join ';'
$javaCommand='java'
$classPath='target/classes;target/test-classes'
if($Packaged){
    $javaCommand=Join-Path $ImageRoot 'runtime/bin/java.exe'
    $modules=Join-Path $ImageRoot 'app'
    $classPath=(Join-Path $ImageRoot 'app/tank-arena.jar')+';target/test-classes'
}else{
    $localJdk=Get-ChildItem 'dependencies/security-tools/jdk' -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
    if($localJdk){$javaCommand=Join-Path $localJdk.FullName 'bin/java.exe'}
}
$profileOptions=@()
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
if($Profile){$profileOptions=@(('-XX:StartFlightRecording=filename='+$OutputDirectory+'/render-profile.jfr,settings=profile,dumponexit=true'),'-Dtankarena.verification.profile=true')}
if($Regeneration){$profileOptions+='-Dtankarena.verification.regeneration=true'}
& $javaCommand -Xmx512m '-Dglass.win.uiScale=1' @profileOptions --module-path $modules --add-modules javafx.controls ('-Dtankarena.verification.output='+$OutputDirectory) ('-Dtankarena.settings.file='+$OutputDirectory+'/settings.properties') -cp $classPath com.tankarena.PolishDesktopVerification
if($LASTEXITCODE -ne 0){throw 'Polished game desktop verification failed.'}
