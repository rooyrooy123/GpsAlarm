# Keeps Speaker.ps1 running; restarts it five seconds after it exits.
$speaker = Join-Path $PSScriptRoot 'Speaker.ps1'
while ($true) {
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $speaker
    Start-Sleep -Seconds 5
}
