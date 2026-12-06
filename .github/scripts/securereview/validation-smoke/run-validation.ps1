$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
$out = Join-Path $env:TEMP ([guid]::NewGuid().ToString())
try {
 New-Item -ItemType Directory $out | Out-Null
 javac --release 17 -encoding UTF-8 -d $out src/main/java/secureview/action/review/CodeFix.java (Get-ChildItem src/main/java/secureview/action/validation/*.java).FullName (Get-ChildItem validation-smoke/*.java).FullName
 if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
 java -cp $out ValidationSmoke
 if ($LASTEXITCODE -ne 0) { throw 'ValidationSmoke failed' }
 java -cp $out IntegrationSmoke
 if ($LASTEXITCODE -ne 0) { throw 'IntegrationSmoke failed' }
} finally { Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue; Pop-Location }
