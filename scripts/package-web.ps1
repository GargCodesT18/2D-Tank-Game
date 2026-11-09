param([string]$OutputRoot='target')
$ErrorActionPreference='Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$workspaceBase=(Get-Location).Path
$outputBase=[IO.Path]::GetFullPath((Join-Path $workspaceBase $OutputRoot))
if(-not $outputBase.StartsWith($workspaceBase+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){
    throw 'The release output must stay inside this workspace.'
}
$jarPath=Join-Path $workspaceBase 'target/tank-arena-2.0.0.jar'
if(-not (Test-Path -LiteralPath $jarPath)){throw 'Run mvn -B verify first.'}
$releasePath=Join-Path $outputBase ('tank-arena-web-2.0.0-'+(Get-Date -Format 'yyyyMMdd-HHmmss'))
if(Test-Path -LiteralPath $releasePath){throw 'Release path already exists; choose a new output root or retry later.'}
New-Item -ItemType Directory -Path $releasePath | Out-Null
$sourcePath=Join-Path $releasePath 'source'
New-Item -ItemType Directory -Path $sourcePath | Out-Null
Copy-Item -LiteralPath 'src','.mvn' -Destination $sourcePath -Recurse
$files=@('pom.xml','.gitignore','.gitattributes','.env.example','render.yaml','railway.json','README.md','DESKTOP_V1_3_README.md',
    'DEPLOYMENT.md','ASSETS_AND_LICENSES.md','BROWSER_ARCHITECTURE_AUDIT.md','BROWSER_SECURITY_AUDIT.md',
    'BROWSER_TEST_REPORT.md','BROWSER_RELEASE_CHECKLIST.md','GAMEPLAY_VERIFICATION.md','JAVA_RUNTIME_VERIFICATION.md',
    'RELEASE_SECURITY_CHECKLIST.md','SECURITY_PRIVACY_AUDIT.md','SECURITY_TEST_REPORT.md','SIX_PLAYER_IMPLEMENTATION.md')
foreach($file in $files){Copy-Item -LiteralPath $file -Destination $sourcePath}
$scriptPath=Join-Path $sourcePath 'scripts'
New-Item -ItemType Directory -Path $scriptPath | Out-Null
foreach($file in @('run-web.ps1','package-web.ps1','browser-check.mjs','dependency-audit.mjs','security-scan.ps1','render-build.mjs','render-start.sh')){
    Copy-Item -LiteralPath (Join-Path 'scripts' $file) -Destination $scriptPath
}
Copy-Item -LiteralPath $jarPath -Destination $releasePath
foreach($file in @('README.md','DEPLOYMENT.md','ASSETS_AND_LICENSES.md','BROWSER_TEST_REPORT.md','BROWSER_RELEASE_CHECKLIST.md','BROWSER_SECURITY_AUDIT.md')){
    Copy-Item -LiteralPath $file -Destination $releasePath
}
$digest=(Get-FileHash -LiteralPath $jarPath -Algorithm SHA256).Hash.ToLowerInvariant()
[IO.File]::WriteAllText((Join-Path $releasePath 'SHA256SUMS.txt'),$digest+'  tank-arena-2.0.0.jar'+[Environment]::NewLine)
Compress-Archive -LiteralPath $sourcePath -DestinationPath (Join-Path $releasePath 'tank-arena-2.0.0-source.zip')
Write-Output ('Release prepared: '+$releasePath)
Write-Output 'Source allowlist excludes local dependencies, previous binaries, private archives and browser profiles.'
