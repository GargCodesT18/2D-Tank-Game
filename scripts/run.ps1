param([string]$ServerHostName,[int]$ServerPort,[ValidateSet('development','production')][string]$Mode,[string]$BindAddress,[switch]$Server)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
if (-not (Test-Path 'target/classes/com/tankarena/Main.class')) { throw 'Run mvn clean verify first.' }
. (Join-Path $PSScriptRoot 'javafx-runtime.ps1')
$javaFxJars=Get-TankArenaJavaFxJars
$networkOptions=@()
if($PSBoundParameters.ContainsKey('ServerHostName')){$networkOptions+="-Dtankarena.server.host=$ServerHostName"}
if($PSBoundParameters.ContainsKey('ServerPort')){$networkOptions+="-Dtankarena.server.port=$ServerPort"}
if($PSBoundParameters.ContainsKey('Mode')){$networkOptions+="-Dtankarena.mode=$Mode"}
if($PSBoundParameters.ContainsKey('BindAddress')){$networkOptions+="-Dtankarena.server.bind=$BindAddress"}
if ($Server) {
    $classPath='target/classes;'+(($javaFxJars | ForEach-Object {$_.FullName}) -join ';')
    & java @networkOptions -cp $classPath com.tankarena.ServerMain
} else {
    $modulePath=($javaFxJars | ForEach-Object {Split-Path -Parent $_.FullName}) -join ';'
    & java @networkOptions --module-path $modulePath --add-modules javafx.controls -cp target/classes com.tankarena.Main
}
if($LASTEXITCODE -ne 0){throw 'Tank Arena exited with an error.'}
