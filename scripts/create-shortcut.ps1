param([string]$JavaHome = $env:JAVA_HOME, [string]$Destination)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$jarPath = Join-Path $projectRoot 'dist/TaskTrack.jar'
if (-not (Test-Path -LiteralPath $jarPath)) { throw 'Build the application first: scripts/build.ps1' }
$javacCommand = if ($JavaHome) { Join-Path $JavaHome 'bin/javac.exe' } else { (Get-Command javac -ErrorAction Stop).Source }
$javawCommand = Join-Path (Split-Path -Parent $javacCommand) 'javaw.exe'
if (-not (Test-Path -LiteralPath $javawCommand)) { throw 'javaw.exe was not found in the JDK bin folder' }
if (-not $Destination) { $Destination = Join-Path ([Environment]::GetFolderPath('Desktop')) 'TaskTrack 作业管理.lnk' }
if (Test-Path -LiteralPath $Destination) { throw 'Shortcut already exists; choose a different Destination to preserve it' }
$shortcutShell = New-Object -ComObject WScript.Shell
$shortcut = $shortcutShell.CreateShortcut([IO.Path]::GetFullPath($Destination))
$shortcut.TargetPath = $javawCommand
$shortcut.Arguments = '-jar "' + $jarPath + '"'
$shortcut.WorkingDirectory = $projectRoot
$shortcut.Description = 'TaskTrack: local assignments and desktop countdown'
$shortcut.Save()
Write-Output $Destination
