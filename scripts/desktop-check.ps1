param([switch]$Packaged,[switch]$LauncherOnly,[string]$ImageRoot='target/dist/TankArena')
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
. (Join-Path $PSScriptRoot 'javafx-runtime.ps1')
$javaFxJars = Get-TankArenaJavaFxJars
$modulePath = ($javaFxJars | ForEach-Object { Split-Path -Parent $_.FullName }) -join ';'
$javaCommand='java'
$classPath='target/classes;target/test-classes'
if($Packaged){
    $javaCommand=Join-Path $ImageRoot 'runtime/bin/java.exe'
    $modulePath=Join-Path $ImageRoot 'app'
    $classPath=(Join-Path $ImageRoot 'app/tank-arena.jar')+';target/test-classes'
}
if(-not $LauncherOnly){
    & $javaCommand '-Dglass.win.uiScale=1' --module-path $modulePath --add-modules javafx.controls '-Dprism.verbose=true' '-Dtankarena.settings.file=verification/settings.properties' -cp $classPath com.tankarena.RenderVerification
    if ($LASTEXITCODE -ne 0) { throw 'Desktop verification failed.' }
}
if($Packaged){
    Add-Type -TypeDefinition @'
using System;
using System.Text;
using System.Runtime.InteropServices;
public static class TankArenaWindowCheck {
    private delegate bool EnumCallback(IntPtr window,IntPtr parameter);
    [DllImport("user32.dll")] private static extern bool EnumWindows(EnumCallback callback,IntPtr parameter);
    [DllImport("user32.dll")] private static extern uint GetWindowThreadProcessId(IntPtr window,out uint process);
    [DllImport("user32.dll",CharSet=CharSet.Unicode)] private static extern int GetWindowText(IntPtr window,StringBuilder text,int count);
    [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr window,uint message,IntPtr wParam,IntPtr lParam);
    public static string Title(IntPtr window){StringBuilder text=new StringBuilder(512);GetWindowText(window,text,512);return text.ToString();}
    public static IntPtr Find(int processId){
        IntPtr result=IntPtr.Zero;
        EnumWindows((window,parameter)=>{uint owner;GetWindowThreadProcessId(window,out owner);if(owner==processId && Title(window).Contains("Tank Arena")){result=window;return false;}return true;},IntPtr.Zero);
        return result;
    }
    public static string Describe(int processId){
        StringBuilder text=new StringBuilder();
        EnumWindows((window,parameter)=>{uint owner;GetWindowThreadProcessId(window,out owner);if(owner==processId)text.AppendLine(window.ToString()+": "+Title(window));return true;},IntPtr.Zero);
        return text.ToString();
    }
}
'@
    $app=Start-Process -FilePath (Join-Path $ImageRoot 'TankArena.exe') -PassThru -WindowStyle Hidden
    try{
        $watch=[System.Diagnostics.Stopwatch]::StartNew()
        $nativeWindow=[IntPtr]::Zero
        while($watch.ElapsedMilliseconds -lt 10000){
            $app.Refresh()
            if($app.HasExited){throw 'Packaged application exited before opening its window.'}
            $nativeWindow=[TankArenaWindowCheck]::Find($app.Id)
            if($nativeWindow -eq [IntPtr]::Zero){
                # The Windows jpackage launcher delegates the JVM to a child process.
                $children=Get-CimInstance Win32_Process -Filter "ParentProcessId=$($app.Id)"
                foreach($child in $children){
                    $nativeWindow=[TankArenaWindowCheck]::Find([int]$child.ProcessId)
                    if($nativeWindow -ne [IntPtr]::Zero){break}
                }
            }
            if($nativeWindow -ne [IntPtr]::Zero){break}
            Start-Sleep -Milliseconds 100
        }
        if($nativeWindow -eq [IntPtr]::Zero){
            "Launcher PID $($app.Id). Native windows: $([TankArenaWindowCheck]::Describe($app.Id))" | Write-Output
            Get-CimInstance Win32_Process -Filter "ParentProcessId=$($app.Id)" | Select-Object ProcessId,ParentProcessId | Format-List
            throw 'Packaged application window was not detected.'
        }
        "Packaged executable created its native window: $([TankArenaWindowCheck]::Title($nativeWindow))" | Tee-Object -FilePath verification/packaged-smoke.txt
        if(-not [TankArenaWindowCheck]::PostMessage($nativeWindow,0x0010,[IntPtr]::Zero,[IntPtr]::Zero)){throw 'Unable to request a graceful packaged application shutdown.'}
        if(-not $app.WaitForExit(10000)){throw 'Packaged application did not shut down gracefully.'}
        if($app.ExitCode -ne 0){throw "Packaged application exit code $($app.ExitCode)"}
        'Packaged executable shut down with exit code 0.' | Tee-Object -FilePath verification/packaged-smoke.txt -Append
    }finally{
        if(-not $app.HasExited){
            Get-CimInstance Win32_Process -Filter "ParentProcessId=$($app.Id)" | ForEach-Object {Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue}
            if(-not $app.HasExited){Stop-Process -Id $app.Id -Force}
        }
    }
}
