function Get-TankArenaJavaFxJars {
    [xml]$project=Get-Content (Join-Path (Split-Path -Parent $PSScriptRoot) 'pom.xml')
    $version=$project.project.properties.'javafx.version'
    $fxRoot=Join-Path (Split-Path -Parent $PSScriptRoot) 'dependencies/maven-repository/org/openjfx'
    $jars=@(Get-ChildItem -LiteralPath $fxRoot -Recurse -Filter "javafx-*-$version-win.jar")
    if($jars.Count -ne 3){throw 'Resolve the three configured JavaFX Windows runtime jars with Maven first.'}
    return $jars
}
