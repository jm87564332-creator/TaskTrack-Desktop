param([string]$JavaHome = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$jar = Join-Path $projectRoot 'dist/TaskTrack.jar'
if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) { throw 'Build the application first with scripts/build.ps1' }
$javaw = if ($JavaHome) { Join-Path $JavaHome 'bin/javaw.exe' } else { (Get-Command javaw.exe -ErrorAction Stop).Source }
if (-not ('TaskTrackWindowProbe' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class TaskTrackWindowProbe {
    [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr window);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern IntPtr SendMessageTimeout(IntPtr window, uint message, UIntPtr wParam,
        IntPtr lParam, uint flags, uint timeout, out UIntPtr result);
    public static bool Responds(IntPtr window) {
        UIntPtr result;
        return IsWindowVisible(window) && SendMessageTimeout(window, 0, UIntPtr.Zero, IntPtr.Zero, 2, 100, out result) != IntPtr.Zero;
    }
}
'@
}

# Give every process the same version-1 file in a dedicated test home.
$sampleHome = Join-Path ([IO.Path]::GetTempPath()) ('tasktrack-startup-' + [Guid]::NewGuid().ToString('N'))
$sampleDirectory = Join-Path $sampleHome 'TaskTrack'
$data = Join-Path $sampleDirectory 'assignments.properties'
[IO.Directory]::CreateDirectory($sampleDirectory) | Out-Null
try {
    $lines = @('version=1', 'count=200') + @(for ($i = 0; $i -lt 200; $i++) {
        $key = 'task.' + $i + '.'
        $key + 'id=' + [Guid]::NewGuid().ToString()
        $key + 'course=Course ' + ($i % 3)
        $key + 'title=Startup sample ' + $i
        $key + 'due=2026-11-30T10:00:00Z'
        $key + 'priority=MEDIUM'
        $key + 'completed=' + (($i % 4) -eq 0).ToString().ToLowerInvariant()
        $key + 'order=' + $i
    })
    [IO.File]::WriteAllLines($data, [string[]]$lines, [Text.UTF8Encoding]::new($false))
    $originalHash = (Get-FileHash -LiteralPath $data).Hash
    $elapsed = foreach ($trial in 1..3) {
        $start = [Diagnostics.ProcessStartInfo]::new()
        $start.FileName = $javaw
        $start.Arguments = '"-Duser.home=' + $sampleHome + '" -jar "' + $jar + '"'
        $start.UseShellExecute = $false
        $clock = [Diagnostics.Stopwatch]::StartNew()
        $child = [Diagnostics.Process]::Start($start)
        try {
            do {
                $child.Refresh()
                if ($child.HasExited) { throw "Trial $trial exited before showing the main window" }
                $window = $child.MainWindowHandle
                if ($window -ne [IntPtr]::Zero -and $child.MainWindowTitle.StartsWith('TaskTrack ' + [char]0x00b7 + ' ') -and
                        [TaskTrackWindowProbe]::Responds($window)) { break }
                if ($clock.ElapsedMilliseconds -ge 15000) { throw "Trial $trial timed out waiting for the main window" }
                Start-Sleep -Milliseconds 20
            } while ($true)
            $clock.Stop()
            $ms = [math]::Round($clock.Elapsed.TotalMilliseconds, 2)
            Write-Host "MEASURE new_jvm_to_responsive_window_$trial $ms ms (target 3000 ms, 200 records)"
            if (-not $child.CloseMainWindow() -or -not $child.WaitForExit(6000) -or $child.ExitCode -ne 0) {
                throw "Trial $trial did not close normally"
            }
            $ms
        } finally {
            if (-not $child.HasExited) { $child.Kill(); $child.WaitForExit() }
            $child.Dispose()
        }
    }
    if ((Get-FileHash -LiteralPath $data).Hash -ne $originalHash) { throw 'Opening the saved file changed its contents' }
    if (@($elapsed | Where-Object { $_ -ge 3000 }).Count -gt 0) { throw 'At least one startup reached or exceeded three seconds' }
    Write-Output 'PASS three fresh JVM launches, normal window close and unchanged saved sample.'
} finally {
    foreach ($sampleFile in @($data, ($data + '.lock'))) {
        if ([IO.File]::Exists($sampleFile)) { [IO.File]::Delete($sampleFile) }
    }
    if ([IO.Directory]::Exists($sampleDirectory)) { [IO.Directory]::Delete($sampleDirectory) }
    if ([IO.Directory]::Exists($sampleHome)) { [IO.Directory]::Delete($sampleHome) }
}
