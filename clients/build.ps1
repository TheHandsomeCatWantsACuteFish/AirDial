$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
$ver = (Get-Content package.json -Raw | ConvertFrom-Json).version
$work = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\build\clients'))
$dest = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\out'))
$win = "$dest\WanderDial-Windows-x64-$ver"
$ext = "$dest\WanderDial-Chrome-Edge-$ver"
node build.mjs
if ($LASTEXITCODE) { throw "UI build failed" }
$version = '1.0.3537.50'
$pkg = "$work\webview2-$version.zip"
if (!(Test-Path $pkg)) {
    curl.exe --retry 3 -fsSL "https://api.nuget.org/v3-flatcontainer/microsoft.web.webview2/$version/microsoft.web.webview2.$version.nupkg" -o $pkg
}
if ((Get-FileHash $pkg).Hash -ne '5EA526BBD728ADDA0DA4D31219267E96460494A427E4894C4E09D9F320F4B9AA') { throw 'Unexpected WebView2 file' }
Expand-Archive $pkg "$work\wv" -Force
foreach ($name in 'Core','WinForms') { Copy-Item "$work\wv\lib\net462\Microsoft.Web.WebView2.$name.dll" $win }
Copy-Item "$work\wv\runtimes\win-x64\native\WebView2Loader.dll" $win
Copy-Item "$work\wv\LICENSE.txt","$work\wv\NOTICE.txt" $win
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:winexe /platform:x64 /optimize+ /utf8output /codepage:65001 /win32manifest:windows.manifest "/win32icon:$work\icon.ico" "/out:$win\WanderDial.exe" "/r:$win\Microsoft.Web.WebView2.Core.dll" "/r:$win\Microsoft.Web.WebView2.WinForms.dll" /r:System.Net.Http.dll WanderDial.cs
if ($LASTEXITCODE) { throw 'Windows compile failed' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach ($dir in $win,$ext) {
    $zip = "$dir.zip"
    if (Test-Path -LiteralPath $zip) { Remove-Item -LiteralPath $zip }
    [IO.Compression.ZipFile]::CreateFromDirectory($dir,$zip)
    Get-FileHash -LiteralPath $zip
}
} finally {
    Pop-Location
}
