$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$bin = if ($env:JAVA_HOME) {
    Join-Path $env:JAVA_HOME 'bin'
} elseif (Test-Path .jdk/jdk*/bin/javac.exe) {
    Split-Path (Get-Item .jdk/jdk*/bin/javac.exe | Select-Object -First 1).FullName
} else {
    Split-Path (Get-Command javac.exe).Source
}
New-Item -ItemType Directory -Force build, dist | Out-Null
Remove-Item -Recurse -Force build/minecraftmcp -ErrorAction SilentlyContinue
'Premain-Class: minecraftmcp.Agent' | Set-Content build/manifest.txt -Encoding ascii
$sources = Get-ChildItem -Path src -Filter *.java | ForEach-Object { $_.FullName }
& "$bin/javac.exe" --release 21 -d build @sources
if ($LASTEXITCODE) { throw "javac failed" }
& "$bin/jar.exe" --create --file dist/minecraft-mcp.jar --manifest build/manifest.txt -C build minecraftmcp
if ($LASTEXITCODE) { throw "jar failed" }
