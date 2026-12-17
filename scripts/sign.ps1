# Sign a previously built APK. Signing material is always kept outside the checkout.
[CmdletBinding()]
param(
    [switch]$Initialize,
    [string]$KeyDirectory = (Join-Path $HOME '.android\airdial-signing')
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$KeyDirectory = [IO.Path]::GetFullPath($KeyDirectory)
if (($KeyDirectory + '\').StartsWith(($root + '\'), [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Choose a signing folder outside the project.'
}
$src = Join-Path $root 'app\build\outputs\apk\release\app-release-unsigned.apk'
if (!(Test-Path -LiteralPath $src)) { throw 'Run .\gradlew.bat assembleRelease first.' }
if (!$env:ANDROID_HOME -or !$env:JAVA_HOME) { throw 'Set ANDROID_HOME and JAVA_HOME first.' }
$keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
$signer = Join-Path $env:ANDROID_HOME 'build-tools\35.0.0\apksigner.bat'
foreach ($path in @($keytool, $signer)) {
    if (!(Test-Path -LiteralPath $path)) { throw "Missing $path" }
}
$key = Join-Path $KeyDirectory 'airdial.p12'
$pass = Join-Path $KeyDirectory 'airdial.pass'
if ($Initialize) {
    if ((Test-Path -LiteralPath $key) -or (Test-Path -LiteralPath $pass)) {
        throw 'Signing material already exists. Omit -Initialize.'
    }
    New-Item -ItemType Directory -Path $KeyDirectory -Force | Out-Null
    $bytes = New-Object byte[] 36
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    [IO.File]::WriteAllText($pass, [Convert]::ToBase64String($bytes), [Text.Encoding]::ASCII)
    & $keytool -genkeypair -noprompt -storetype PKCS12 -keystore $key -storepass:file $pass -keypass:file $pass -alias airdial -keyalg RSA -keysize 3072 -validity 10950 -dname 'CN=AirDial Android Release'
    if ($LASTEXITCODE -ne 0) { throw 'Key creation failed.' }
}
if (!(Test-Path -LiteralPath $key) -or !(Test-Path -LiteralPath $pass)) {
    throw 'Restore existing credentials. For a brand new project only, specify -Initialize.'
}
$version = [regex]::Match((Get-Content -LiteralPath (Join-Path $root 'app\build.gradle') -Raw), "versionName\s+'([0-9.]+)'").Groups[1].Value
$folder = Join-Path $root 'out'
New-Item -ItemType Directory -Path $folder -Force | Out-Null
$apk = Join-Path $folder "WanderDial-$version.apk"
& $signer sign --ks $key --ks-key-alias airdial --ks-pass "file:$pass" --out $apk $src
if ($LASTEXITCODE -ne 0) { throw 'Signing failed.' }
& $signer verify --verbose --print-certs $apk
if ($LASTEXITCODE -ne 0) { throw 'Verification failed.' }
$hash = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant()
"$hash  $([IO.Path]::GetFileName($apk))" | Set-Content -LiteralPath "$apk.sha256" -Encoding ascii
Write-Output "Signed $apk"
