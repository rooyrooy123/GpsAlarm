<#
.SYNOPSIS
    Plays GPS Alarm alarms on this PC's speakers when the phone asks.

.DESCRIPTION
    HTTP on TCP 47833 (every request except /pair needs ?t=<token>):
        GET  /status                  default output device, volume, mute
        POST /play?mode=wav           loop the WAV in the body
        POST /play?mode=tts&gain=x    keep announcing the time
        POST /play?mode=combo&gain=x  alternate the WAV and the time announcement
        GET  /keep                    keep-alive; playback stops after 45 s without one
        GET  /stop
        GET  /pair?name=<device>      asks the user on screen, returns the token on approval
    UDP 47834: replies "GPSALARM_HERE <port>" to "GPSALARM_DISCOVER".
#>
param(
    [int]$Port = 47833,
    [int]$DiscoveryPort = 47834
)

$ErrorActionPreference = 'Stop'
Add-Type -Path (Join-Path $PSScriptRoot 'AudioEndpoint.cs')
Add-Type -AssemblyName System.Speech
Add-Type -AssemblyName System.Windows.Forms

$DataDir = Join-Path $env:APPDATA 'GpsAlarmSpeaker'
$TokenFile = Join-Path $DataDir 'token.txt'
$LogFile = Join-Path $DataDir 'log.txt'
$AlarmWav = Join-Path $DataDir 'alarm.wav'
$TimeWav = Join-Path $DataDir 'time.wav'
$KeepAliveSeconds = 45
New-Item -ItemType Directory -Force $DataDir | Out-Null

function Write-Log([string]$Message) {
    try { Add-Content -Path $LogFile -Value ('{0:yyyy-MM-dd HH:mm:ss} {1}' -f (Get-Date), $Message) -Encoding UTF8 } catch {}
}

function Get-Token {
    if (-not (Test-Path $TokenFile)) {
        $chars = 'abcdefghjkmnpqrstuvwxyz23456789'.ToCharArray()
        [IO.File]::WriteAllText($TokenFile, -join (1..8 | ForEach-Object { $chars | Get-Random }))
    }
    [IO.File]::ReadAllText($TokenFile).Trim()
}

$token = Get-Token
$tokenStamp = (Get-Item $TokenFile).LastWriteTimeUtc

# Windows.Media voices (Ayumi, Haruka, Ichiro) sound clearer than System.Speech; fall back if WinRT is unavailable.
$script:asTaskStream = $null
try {
    Add-Type -AssemblyName System.Runtime.WindowsRuntime
    [void][Windows.Media.SpeechSynthesis.SpeechSynthesizer, Windows.Media.SpeechSynthesis, ContentType = WindowsRuntime]
    [void][Windows.Media.SpeechSynthesis.SpeechSynthesisStream, Windows.Media.SpeechSynthesis, ContentType = WindowsRuntime]
    $asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
        $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
        $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
    } | Select-Object -First 1
    $script:asTaskStream = $asTask.MakeGenericMethod([Windows.Media.SpeechSynthesis.SpeechSynthesisStream])
} catch {
    Write-Log 'WinRT speech unavailable; using System.Speech'
}

$state = @{
    Player     = $null
    Mode       = $null      # $null, 'wav', 'tts', 'combo'
    Gain       = 1.0
    Voice      = 'Ayumi'
    ComboPhase = 'tone'
    ToneLength = 3.0
    NextAt     = [DateTime]::MinValue
    LastKeep   = [DateTime]::MinValue
}

function Stop-Playback {
    if ($state.Player) { $state.Player.Stop(); $state.Player.Dispose(); $state.Player = $null }
    $state.Mode = $null
}

function Start-Wav([string]$Path, [switch]$Loop) {
    if ($state.Player) { $state.Player.Dispose() }
    $state.Player = New-Object System.Media.SoundPlayer $Path
    if ($Loop) { $state.Player.PlayLooping() } else { $state.Player.Play() }
}

function New-SpeechWav([string]$Text) {
    if ($script:asTaskStream) {
        try {
            $synth = New-Object Windows.Media.SpeechSynthesis.SpeechSynthesizer
            $voices = [Windows.Media.SpeechSynthesis.SpeechSynthesizer]::AllVoices
            $voice = $voices | Where-Object { $_.DisplayName -like "*$($state.Voice)*" } | Select-Object -First 1
            if (-not $voice) { $voice = $voices | Where-Object { $_.Language -eq 'ja-JP' } | Select-Object -First 1 }
            if ($voice) { $synth.Voice = $voice }
            $synth.Options.AudioPitch = 1.1
            $synth.Options.SpeakingRate = 0.9
            $task = $script:asTaskStream.Invoke($null, @($synth.SynthesizeTextToStreamAsync($Text)))
            [void]$task.Wait(5000)
            $buffer = New-Object IO.MemoryStream
            [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($task.Result).CopyTo($buffer)
            $synth.Dispose()
            return $buffer.ToArray()
        } catch {}
    }
    $buffer = New-Object IO.MemoryStream
    $synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
    try { $synth.SelectVoiceByHints('NotSet', 'NotSet', 0, [Globalization.CultureInfo]'ja-JP') } catch {}
    $synth.Volume = 100
    $format = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(22050,
        [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
    $synth.SetOutputToAudioStream($buffer, $format)
    $synth.Speak($Text)
    $synth.Dispose()
    [GpsAlarm.Pcm]::Wav($buffer.ToArray(), 22050)
}

# Speaks the current time once and returns how long it lasts, in seconds.
function Invoke-TimeAnnouncement {
    $now = Get-Date
    $text = if ($now.Minute -eq 0) { "$($now.Hour)時ちょうど" } else { "$($now.Hour)時$($now.Minute)分" }
    $wav = [GpsAlarm.Pcm]::ApplyGain((New-SpeechWav $text), $state.Gain)
    [IO.File]::WriteAllBytes($TimeWav, $wav)
    Start-Wav $TimeWav
    [GpsAlarm.Pcm]::DurationSeconds($wav)
}

function Update-Playback {
    if (-not $state.Mode) { return }
    $now = Get-Date
    if (($now - $state.LastKeep).TotalSeconds -gt $KeepAliveSeconds) { Stop-Playback; return }
    if ($now -lt $state.NextAt) { return }
    switch ($state.Mode) {
        'tts' {
            $state.NextAt = $now.AddSeconds((Invoke-TimeAnnouncement) + 0.6)
        }
        'combo' {
            if ($state.ComboPhase -eq 'tone') {
                Start-Wav $AlarmWav
                $state.NextAt = $now.AddSeconds($state.ToneLength + 0.6)
                $state.ComboPhase = 'speech'
            } else {
                $state.NextAt = $now.AddSeconds((Invoke-TimeAnnouncement) + 0.3)
                $state.ComboPhase = 'tone'
            }
        }
    }
}

function Get-OutputStatus {
    $endpoint = [GpsAlarm.AudioEndpoint]::GetDefault()
    $headphoneWords = 'ヘッドホン|ヘッドフォン|ヘッドセット|イヤホン|イヤフォン|headphone|headset|earphone|earbud|airpods|buds'
    $isHeadphones = ($endpoint.FormFactor -in 3, 5, 6) -or ($endpoint.Name -match $headphoneWords)
    [ordered]@{
        name    = $endpoint.Name
        kind    = $(if ($isHeadphones) { 'headphones' } else { 'speakers' })
        volume  = [math]::Round([double]$endpoint.Volume, 3)
        muted   = [bool]$endpoint.Muted
        playing = [bool]$state.Mode
    }
}

function Confirm-Pairing([string]$DeviceName) {
    $owner = New-Object System.Windows.Forms.Form -Property @{
        TopMost = $true; ShowInTaskbar = $false; Opacity = 0; StartPosition = 'CenterScreen'
    }
    $owner.Show()
    $owner.Activate()
    $answer = [System.Windows.Forms.MessageBox]::Show($owner,
        "スマホ「$DeviceName」が GPS目覚まし とつなごうとしています。`n`nこの PC のスピーカーでアラームを鳴らせるようにしますか？",
        'GPS目覚まし', 'YesNo', 'Question')
    $owner.Close()
    $answer -eq 'Yes'
}

function Read-HttpRequest($Stream) {
    $head = New-Object System.Collections.Generic.List[byte]
    while ($head.Count -lt 16384) {
        $b = $Stream.ReadByte()
        if ($b -lt 0) { break }
        $head.Add([byte]$b)
        $n = $head.Count
        if ($n -ge 4 -and $head[$n - 4] -eq 13 -and $head[$n - 3] -eq 10 -and $head[$n - 2] -eq 13 -and $head[$n - 1] -eq 10) { break }
    }
    $lines = [Text.Encoding]::ASCII.GetString($head.ToArray()) -split "`r`n"
    $requestLine = $lines[0] -split ' '
    $length = 0
    foreach ($line in $lines) { if ($line -match '^Content-Length:\s*(\d+)') { $length = [int]$Matches[1] } }
    $body = New-Object byte[] $length
    $read = 0
    while ($read -lt $length) {
        $r = $Stream.Read($body, $read, $length - $read)
        if ($r -le 0) { break }
        $read += $r
    }
    $path, $queryString = $requestLine[1] -split '\?', 2
    $query = @{}
    if ($queryString) {
        foreach ($pair in $queryString -split '&') {
            $k, $v = $pair -split '=', 2
            if ($null -ne $v) { $query[$k] = [Uri]::UnescapeDataString($v) }
        }
    }
    @{ Method = $requestLine[0]; Path = $path; Query = $query; Body = $body }
}

function Send-HttpResponse($Stream, [int]$Status, [string]$Json) {
    $body = [Text.Encoding]::UTF8.GetBytes($Json)
    $head = [Text.Encoding]::ASCII.GetBytes(
        "HTTP/1.1 $Status OK`r`nContent-Type: application/json; charset=utf-8`r`nContent-Length: $($body.Length)`r`nConnection: close`r`n`r`n")
    $Stream.Write($head, 0, $head.Length)
    $Stream.Write($body, 0, $body.Length)
}

function Invoke-Request($Request, $Stream) {
    switch ($Request.Path) {
        '/status' { Send-HttpResponse $Stream 200 (Get-OutputStatus | ConvertTo-Json -Compress) }
        '/play' {
            Stop-Playback
            $q = $Request.Query
            if ($q['gain']) {
                $g = [double]::Parse($q['gain'], [Globalization.CultureInfo]::InvariantCulture)
                $state.Gain = [math]::Max(0.1, [math]::Min(4.0, $g))
            }
            if ($q['voice']) { $state.Voice = $q['voice'] }
            switch ($q['mode']) {
                'tts' { $state.Mode = 'tts' }
                'combo' {
                    [IO.File]::WriteAllBytes($AlarmWav, $Request.Body)
                    $state.ToneLength = [math]::Max(0.5, [GpsAlarm.Pcm]::DurationSeconds($Request.Body))
                    $state.ComboPhase = 'tone'
                    $state.Mode = 'combo'
                }
                default {
                    [IO.File]::WriteAllBytes($AlarmWav, $Request.Body)
                    Start-Wav $AlarmWav -Loop
                    $state.Mode = 'wav'
                }
            }
            $state.NextAt = [DateTime]::MinValue
            $state.LastKeep = Get-Date
            Send-HttpResponse $Stream 200 '{"ok":true}'
        }
        '/keep' { $state.LastKeep = Get-Date; Send-HttpResponse $Stream 200 '{"ok":true}' }
        '/stop' { Stop-Playback; Send-HttpResponse $Stream 200 '{"ok":true}' }
        default { Send-HttpResponse $Stream 404 '{"error":"not_found"}' }
    }
}

$listener = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Any, $Port)
$listener.Start()
$udp = New-Object System.Net.Sockets.UdpClient($DiscoveryPort)
Write-Log "started on $Port/$DiscoveryPort"

try {
    while ($true) {
        try {
            Update-Playback
            if ($udp.Available -gt 0) {
                $remote = New-Object System.Net.IPEndPoint([System.Net.IPAddress]::Any, 0)
                $data = $udp.Receive([ref]$remote)
                if ([Text.Encoding]::ASCII.GetString($data) -eq 'GPSALARM_DISCOVER') {
                    $reply = [Text.Encoding]::ASCII.GetBytes("GPSALARM_HERE $Port")
                    [void]$udp.Send($reply, $reply.Length, $remote)
                }
            }
        } catch {
            Write-Log "playback error: $($_.Exception.Message)"
            $state.NextAt = (Get-Date).AddSeconds(2)
        }

        if (-not $listener.Pending()) { Start-Sleep -Milliseconds 100; continue }
        $client = $listener.AcceptTcpClient()
        $client.ReceiveTimeout = 5000
        $stream = $client.GetStream()
        try {
            $request = Read-HttpRequest $stream
            $stamp = (Get-Item $TokenFile).LastWriteTimeUtc
            if ($stamp -ne $tokenStamp) { $token = Get-Token; $tokenStamp = $stamp }

            if ($request.Path -eq '/pair') {
                $name = if ($request.Query['name']) { $request.Query['name'] } else { 'スマホ' }
                if (Confirm-Pairing $name) {
                    Write-Log "paired with $name"
                    Send-HttpResponse $stream 200 (@{ token = $token } | ConvertTo-Json -Compress)
                } else {
                    Send-HttpResponse $stream 403 '{"error":"denied"}'
                }
            } elseif ($request.Query['t'] -ne $token) {
                Send-HttpResponse $stream 403 '{"error":"token"}'
            } else {
                Invoke-Request $request $stream
            }
        } catch {
            Write-Log "request error: $($_.Exception.Message)"
            try { Send-HttpResponse $stream 500 '{"error":"internal"}' } catch {}
        } finally {
            $stream.Dispose()
            $client.Close()
        }
    }
} catch {
    Write-Log "stopped: $($_.Exception.Message)"
    throw
} finally {
    Stop-Playback
    $listener.Stop()
    $udp.Close()
}
