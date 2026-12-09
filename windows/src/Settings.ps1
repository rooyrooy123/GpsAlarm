# Small settings window: service status, pairing token, restart, log.
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
[System.Windows.Forms.Application]::EnableVisualStyles()

$DataDir = Join-Path $env:APPDATA 'GpsAlarmSpeaker'
$TokenFile = Join-Path $DataDir 'token.txt'
$LogFile = Join-Path $DataDir 'log.txt'
$Port = 47833

function Get-Token { if (Test-Path $TokenFile) { [IO.File]::ReadAllText($TokenFile).Trim() } else { '' } }

function Get-ServiceStatus {
    try {
        $t = [Uri]::EscapeDataString((Get-Token))
        $s = Invoke-RestMethod -TimeoutSec 2 "http://127.0.0.1:$Port/status?t=$t"
        $kind = if ($s.kind -eq 'headphones') { 'ヘッドホン' } else { 'スピーカー' }
        "動いています  $($s.name) / $kind / 音量 $([int]($s.volume * 100))%"
    } catch { '止まっています' }
}

function Restart-Speaker {
    Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" |
        Where-Object { $_.CommandLine -like '*\Speaker.ps1*' } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force }
    $watchdog = Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" |
        Where-Object { $_.CommandLine -like '*\Watchdog.ps1*' }
    if (-not $watchdog) {
        Start-Process wscript.exe -ArgumentList "`"$(Join-Path $PSScriptRoot 'RunHidden.vbs')`" Watchdog.ps1"
    }
}

$addresses = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' } |
    ForEach-Object { "$($_.IPAddress):$Port" }

$form = New-Object System.Windows.Forms.Form -Property @{
    Text = 'GPS目覚まし PC 設定'; StartPosition = 'CenterScreen'; FormBorderStyle = 'FixedDialog'
    MaximizeBox = $false; AutoScaleMode = 'Dpi'; AutoSize = $true; AutoSizeMode = 'GrowAndShrink'
    Font = New-Object System.Drawing.Font('Yu Gothic UI', 10); Padding = New-Object System.Windows.Forms.Padding(16)
}
$layout = New-Object System.Windows.Forms.FlowLayoutPanel -Property @{
    FlowDirection = 'TopDown'; AutoSize = $true; WrapContents = $false; Dock = 'Fill'
}
$form.Controls.Add($layout)

function Add-Heading([string]$Text) {
    $label = New-Object System.Windows.Forms.Label -Property @{
        Text = $Text; AutoSize = $true; Margin = New-Object System.Windows.Forms.Padding(0, 12, 0, 4)
        Font = New-Object System.Drawing.Font('Yu Gothic UI', 11, [System.Drawing.FontStyle]::Bold)
    }
    $layout.Controls.Add($label)
}
function Add-Text([string]$Text) {
    $label = New-Object System.Windows.Forms.Label -Property @{ Text = $Text; AutoSize = $true; MaximumSize = New-Object System.Drawing.Size(460, 0) }
    $layout.Controls.Add($label)
    $label
}
function New-Row { New-Object System.Windows.Forms.FlowLayoutPanel -Property @{ AutoSize = $true; WrapContents = $false } }
function New-Button([string]$Text, [scriptblock]$OnClick) {
    $b = New-Object System.Windows.Forms.Button -Property @{ Text = $Text; AutoSize = $true; Padding = New-Object System.Windows.Forms.Padding(8, 2, 8, 2) }
    $b.Add_Click($OnClick)
    $b
}

Add-Heading 'スマホとつなぐ'
Add-Text 'スマホのアプリで 設定 > PC のスピーカー >「PC とつなぐ」を押し、この PC に出る確認で「はい」を押します。' | Out-Null

Add-Heading '受け口'
$status = Add-Text (Get-ServiceStatus)
Add-Text ('アドレス  ' + ($addresses -join '   ')) | Out-Null
$serviceRow = New-Row
$serviceRow.Controls.Add((New-Button '起動し直す' {
    $status.Text = '起動し直しています…'
    $form.Refresh()
    Restart-Speaker
    Start-Sleep -Seconds 8
    $status.Text = Get-ServiceStatus
}))
$serviceRow.Controls.Add((New-Button '記録を開く' { if (Test-Path $LogFile) { Start-Process notepad.exe $LogFile } }))
$layout.Controls.Add($serviceRow)

Add-Heading '合言葉'
$tokenRow = New-Row
$tokenBox = New-Object System.Windows.Forms.TextBox -Property @{ Text = (Get-Token); ReadOnly = $true; Width = 160 }
$tokenRow.Controls.Add($tokenBox)
$tokenRow.Controls.Add((New-Button 'コピー' { [System.Windows.Forms.Clipboard]::SetText($tokenBox.Text) }))
$tokenRow.Controls.Add((New-Button '作り直す' {
    $answer = [System.Windows.Forms.MessageBox]::Show($form,
        '作り直すと、つないでいるスマホは「つなぎ直す」を押すまで PC で鳴らせなくなります。作り直しますか？',
        'GPS目覚まし', 'YesNo', 'Warning')
    if ($answer -ne 'Yes') { return }
    $chars = 'abcdefghjkmnpqrstuvwxyz23456789'.ToCharArray()
    New-Item -ItemType Directory -Force $DataDir | Out-Null
    [IO.File]::WriteAllText($TokenFile, -join (1..8 | ForEach-Object { $chars | Get-Random }))
    $tokenBox.Text = Get-Token
}))
$layout.Controls.Add($tokenRow)

[void]$form.ShowDialog()
