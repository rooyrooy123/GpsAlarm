# Creates the release signing key and keystore.properties (both are git-ignored).
# Keep the .jks file and its password safe: updates must be signed with the same key.
param(
    [string]$KeystorePath = "$PSScriptRoot\..\release.jks",
    [string]$Alias = "gpsalarm"
)

$ErrorActionPreference = 'Stop'
$keytool = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\keytool.exe' } else { 'keytool' }

if (Test-Path $KeystorePath) { throw "$KeystorePath already exists." }

$secure = Read-Host 'Keystore password (6+ chars)' -AsSecureString
$password = [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
$name = Read-Host 'Your name for the certificate (e.g. Taro Yamada)'

& $keytool -genkeypair -v -keystore $KeystorePath -alias $Alias -keyalg RSA -keysize 4096 -validity 36500 `
    -storepass $password -keypass $password -dname "CN=$name"
if ($LASTEXITCODE -ne 0) { throw 'keytool failed.' }

$props = @"
storeFile=$((Resolve-Path $KeystorePath).Path.Replace('\', '/'))
storePassword=$password
keyAlias=$Alias
keyPassword=$password
"@
Set-Content -Path "$PSScriptRoot\..\keystore.properties" -Value $props -Encoding ascii
Write-Host 'Created release.jks and keystore.properties. Back up release.jks somewhere safe.'
