param(
    [switch]$Quiet,
    [switch]$SkipFirewall
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms

$AppName = 'GPS目覚まし PC スピーカー'
$Version = '1.0.0'
$InstallDir = Join-Path $env:LOCALAPPDATA 'Programs\GpsAlarmSpeaker'
$StartupLink = Join-Path ([Environment]::GetFolderPath('Startup')) "$AppName.lnk"
$MenuDir = Join-Path ([Environment]::GetFolderPath('Programs')) 'GPS目覚まし'
$UninstallKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\GpsAlarmSpeaker'
$Files = 'Speaker.ps1', 'AudioEndpoint.cs', 'Watchdog.ps1', 'Settings.ps1', 'RunHidden.vbs', 'Uninstall.ps1'

function Stop-Speaker {
    Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" |
        Where-Object { $_.CommandLine -match 'Watchdog\.ps1|\\Speaker\.ps1|GpsAlarmSpeaker' } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
}

function New-Shortcut([string]$Path, [string]$Arguments, [string]$Description) {
    $shell = New-Object -ComObject WScript.Shell
    $link = $shell.CreateShortcut($Path)
    $link.TargetPath = Join-Path $env:WINDIR 'System32\wscript.exe'
    $link.Arguments = $Arguments
    $link.WorkingDirectory = $InstallDir
    $link.IconLocation = Join-Path $env:WINDIR 'System32\SndVol.exe,0'
    $link.Description = $Description
    $link.Save()
}

function Add-FirewallRules {
    $existing = Get-NetFirewallRule -DisplayName 'GPS目覚まし*' -ErrorAction SilentlyContinue
    if ($existing) { return $true }
    $command = @'
New-NetFirewallRule -DisplayName 'GPS目覚まし PC スピーカー (TCP)' -Direction Inbound -Protocol TCP -LocalPort 47833 -Profile Private -Action Allow | Out-Null
New-NetFirewallRule -DisplayName 'GPS目覚まし PC スピーカー (UDP)' -Direction Inbound -Protocol UDP -LocalPort 47834 -Profile Private -Action Allow | Out-Null
'@
    $encoded = [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($command))
    try {
        $p = Start-Process powershell.exe -Verb RunAs -Wait -PassThru -WindowStyle Hidden `
            -ArgumentList '-NoProfile', '-EncodedCommand', $encoded
        return $p.ExitCode -eq 0
    } catch {
        return $false
    }
}

Stop-Speaker
New-Item -ItemType Directory -Force $InstallDir | Out-Null
foreach ($f in $Files) { Copy-Item (Join-Path $PSScriptRoot $f) $InstallDir -Force }

# Shortcuts left by the pre-installer setup.
$legacy = @(
    (Join-Path ([Environment]::GetFolderPath('Startup')) 'GPS目覚まし PCスピーカー.lnk'),
    (Join-Path ([Environment]::GetFolderPath('Programs')) 'GPS目覚まし PC 設定.lnk')
)
$legacy | Where-Object { Test-Path $_ } | Remove-Item -Force

$runHidden = "`"$(Join-Path $InstallDir 'RunHidden.vbs')`""
New-Shortcut $StartupLink "$runHidden Watchdog.ps1" 'スマホのアラームをこの PC で鳴らします'
New-Item -ItemType Directory -Force $MenuDir | Out-Null
New-Shortcut (Join-Path $MenuDir 'GPS目覚まし PC 設定.lnk') "$runHidden Settings.ps1" 'GPS目覚まし PC スピーカーの設定'

New-Item -Path $UninstallKey -Force | Out-Null
$uninstall = "powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File `"$(Join-Path $InstallDir 'Uninstall.ps1')`""
$values = @{
    DisplayName     = $AppName
    DisplayVersion  = $Version
    Publisher       = 'GPS目覚まし'
    InstallLocation = $InstallDir
    DisplayIcon     = Join-Path $env:WINDIR 'System32\SndVol.exe'
    UninstallString = $uninstall
}
foreach ($k in $values.Keys) { Set-ItemProperty -Path $UninstallKey -Name $k -Value $values[$k] }
Set-ItemProperty -Path $UninstallKey -Name NoModify -Value 1 -Type DWord
Set-ItemProperty -Path $UninstallKey -Name NoRepair -Value 1 -Type DWord

$firewallOk = $SkipFirewall -or (Add-FirewallRules)

Start-Process wscript.exe -ArgumentList "$runHidden Watchdog.ps1"

if (-not $Quiet) {
    $message = "インストールしました。`n`nスマホのアプリで 設定 > PC のスピーカー >「PC とつなぐ」を押し、この PC に出る確認で「はい」を押してください。"
    if (-not $firewallOk) {
        $message += "`n`nファイアウォールの設定ができませんでした。スマホから見つからないときは、もう一度インストールして管理者の確認で「はい」を押してください。"
    }
    [void][System.Windows.Forms.MessageBox]::Show($message, $AppName, 'OK', 'Information')
}
