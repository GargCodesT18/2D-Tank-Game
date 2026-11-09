param([int]$Port=8080,[string]$JdkHome='',[switch]$Build)
$ErrorActionPreference='Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
if($JdkHome){$env:JAVA_HOME=(Resolve-Path -LiteralPath $JdkHome).Path}
if($Build -or -not (Test-Path -LiteralPath 'target/tank-arena-2.0.0.jar')){
    & mvn -B verify
    if($LASTEXITCODE -ne 0){throw 'Build or tests failed.'}
}
$env:PORT=[string]$Port
$env:TANKARENA_MODE='development'
Remove-Item Env:TANKARENA_PUBLIC_URL -ErrorAction SilentlyContinue
Remove-Item Env:TANKARENA_WEB_BIND -ErrorAction SilentlyContinue
$webJava=if($env:JAVA_HOME){Join-Path $env:JAVA_HOME 'bin/java.exe'}else{'java'}
& $webJava '-Djava.awt.headless=true' -jar target/tank-arena-2.0.0.jar
exit $LASTEXITCODE
