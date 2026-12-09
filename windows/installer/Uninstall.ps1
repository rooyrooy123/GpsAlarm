param([switch]$Quiet)

Add-Type -AssemblyName System.Windows.Forms

$AppName = 'GPS目覚まし PC スピーカー'
$InstallDir = Join-Path $env:LOCALAPPDATA 'Programs\GpsAlarmSpeaker'
$DataDir = Join-Path $env:APPDATA 'GpsAlarmSpeaker'

if (-not $Quiet) {
    $answer = [System.Windows.Forms.MessageBox]::Show("$AppName をアンインストールしますか？", $AppName, 'YesNo', 'Question')
    if ($answer -ne 'Yes') { return }
}

Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" |
    Where-Object { $_.CommandLine -match 'Watchdog\.ps1|\\Speaker\.ps1' } |
    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }

Remove-Item (Join-Path ([Environment]::GetFolderPath('Startup')) "$AppName.lnk") -ErrorAction SilentlyContinue
Remove-Item (Join-Path ([Environment]::GetFolderPath('Programs')) 'GPS目覚まし') -Recurse -ErrorAction SilentlyContinue
Remove-Item 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\GpsAlarmSpeaker' -Recurse -ErrorAction SilentlyContinue

if (Get-NetFirewallRule -DisplayName 'GPS目覚まし*' -ErrorAction SilentlyContinue) {
    $command = "Remove-NetFirewallRule -DisplayName 'GPS目覚まし*'"
    $encoded = [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($command))
    try {
        Start-Process powershell.exe -Verb RunAs -Wait -WindowStyle Hidden -ArgumentList '-NoProfile', '-EncodedCommand', $encoded
    } catch {}
}

Remove-Item $DataDir -Recurse -Force -ErrorAction SilentlyContinue
Remove-Item $InstallDir -Recurse -Force -ErrorAction SilentlyContinue

if (-not $Quiet) {
    [void][System.Windows.Forms.MessageBox]::Show('アンインストールしました。', $AppName, 'OK', 'Information')
}
