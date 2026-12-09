# Builds dist\GpsAlarmSpeaker-<version>-windows.exe with IExpress (bundled with Windows).
# The exe name avoids "setup"/"install" so Windows does not auto-elevate it.
param([string]$Version = '1.0.0')

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$staging = Join-Path $root 'dist\staging'
$output = Join-Path $root "dist\GpsAlarmSpeaker-$Version-windows.exe"

Remove-Item $staging -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $staging | Out-Null
$files = @(Get-ChildItem (Join-Path $root 'src')) + @(Get-ChildItem (Join-Path $root 'installer'))
foreach ($f in $files) {
    if ($f.Extension -in '.ps1', '.cs') {
        # Windows PowerShell 5.1 reads BOM-less scripts as ANSI, which breaks Japanese strings.
        $text = [IO.File]::ReadAllText($f.FullName, [Text.Encoding]::UTF8)
        [IO.File]::WriteAllText((Join-Path $staging $f.Name), $text, (New-Object Text.UTF8Encoding $true))
    } elseif ($f.Extension -eq '.vbs') {
        $text = [IO.File]::ReadAllText($f.FullName, [Text.Encoding]::UTF8)
        [IO.File]::WriteAllText((Join-Path $staging $f.Name), $text, [Text.Encoding]::Unicode)
    } else {
        Copy-Item $f.FullName $staging
    }
}

$names = Get-ChildItem $staging | Select-Object -ExpandProperty Name
$strings = for ($i = 0; $i -lt $names.Count; $i++) { "FILE$i=`"$($names[$i])`"" }
$entries = for ($i = 0; $i -lt $names.Count; $i++) { "%FILE$i%=" }

$sed = @"
[Version]
Class=IEXPRESS
SEDVersion=3
[Options]
PackagePurpose=InstallApp
ShowInstallProgramWindow=1
HideExtractAnimation=1
UseLongFileName=1
InsideCompressed=0
CAB_FixedSize=0
CAB_ResvCodeSigning=0
RebootMode=N
InstallPrompt=%InstallPrompt%
DisplayLicense=%DisplayLicense%
FinishMessage=%FinishMessage%
TargetName=%TargetName%
FriendlyName=%FriendlyName%
AppLaunched=%AppLaunched%
PostInstallCmd=%PostInstallCmd%
AdminQuietInstCmd=%AdminQuietInstCmd%
UserQuietInstCmd=%UserQuietInstCmd%
SourceFiles=SourceFiles
[Strings]
InstallPrompt=
DisplayLicense=
FinishMessage=
TargetName=$output
FriendlyName=GPS Alarm PC Speaker $Version
AppLaunched=cmd /c Setup.cmd
PostInstallCmd=<None>
AdminQuietInstCmd=
UserQuietInstCmd=
$($strings -join "`r`n")
[SourceFiles]
SourceFiles0=$staging\
[SourceFiles0]
$($entries -join "`r`n")
"@
$sedPath = Join-Path $root 'dist\package.sed'
[IO.File]::WriteAllText($sedPath, $sed, [Text.Encoding]::ASCII)

Remove-Item $output -ErrorAction SilentlyContinue
$p = Start-Process (Join-Path $env:WINDIR 'System32\iexpress.exe') -ArgumentList '/N', '/Q', $sedPath -Wait -PassThru
Remove-Item $staging, $sedPath -Recurse -Force
if (-not (Test-Path $output)) { throw "IExpress failed (exit $($p.ExitCode))." }
Write-Host "Built $output"
