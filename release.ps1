# Publishes a new Tony version to GitHub. Every phone with Tony gets an "update available" notification.
#
#   powershell -ExecutionPolicy Bypass -File release.ps1 -Notes "What changed"
#
# What it does:
#   1. raises versionCode / versionName in app/build.gradle
#   2. builds the APK (signed with this PC's key - always release from the same PC)
#   3. commits, tags (v<versionName>) and pushes to GitHub
#   4. creates a GitHub Release with the asset Tony-<versionCode>.apk
# Sign-in: uses the GitHub login Git already has (Git Credential Manager opens the browser the first time).

param([string]$Notes = "Improvements and fixes.")
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$repo = (Select-String -Path gradle.properties -Pattern '^tonyRepo=(.+)$').Matches.Groups[1].Value.Trim()
if (-not $repo) { throw "Set tonyRepo=<owner>/<repo> in gradle.properties first." }

# 1. bump the version
$gradle = Get-Content app\build.gradle -Raw
$code = [int]([regex]::Match($gradle, 'versionCode (\d+)').Groups[1].Value) + 1
$name = "1.$($code - 1)"
$gradle = $gradle -replace 'versionCode \d+', "versionCode $code" -replace "versionName '[^']*'", "versionName '$name'"
[IO.File]::WriteAllText("$PSScriptRoot\app\build.gradle", $gradle)
Write-Host "Version $name (code $code)"

# 2. build
& .\gradlew.bat assembleDebug --offline --console=plain
if ($LASTEXITCODE) { throw "Build failed" }
New-Item -ItemType Directory -Force dist | Out-Null
$apk = "dist\Tony-$code.apk"
Copy-Item app\build\outputs\apk\debug\app-debug.apk $apk -Force
Copy-Item $apk Tony-debug.apk -Force

# 3. commit, tag, push
git add -A
if ($env:TONY_COMMIT_TRAILER) { git commit -m "Tony $name" -m $Notes -m $env:TONY_COMMIT_TRAILER | Out-Null } else { git commit -m "Tony $name" -m $Notes | Out-Null }
git tag "v$name"
git push origin HEAD --tags
if ($LASTEXITCODE) { throw "git push failed" }

# 4. GitHub Release with the APK (token from Git's own credential store, never printed)
# Pass the request through a file: Windows PowerShell 5 adds a byte-order mark when piping text to git.
$req = [IO.Path]::GetTempFileName()
[IO.File]::WriteAllText($req, "protocol=https`nhost=github.com`n`n", (New-Object Text.UTF8Encoding $false))
$cred = (cmd /c "git credential fill < `"$req`"") -join "`n"
Remove-Item $req
$token = $null
if ($cred -match '(?m)^password=(.+)$') { $token = $Matches[1].Trim() }
if (-not $token) { throw "No GitHub login found for Git. Run 'git push' once and sign in." }
$headers = @{ Authorization = "Bearer $token"; Accept = "application/vnd.github+json"; "User-Agent" = "tony-release" }
$body = @{ tag_name = "v$name"; name = "Tony $name"; body = $Notes } | ConvertTo-Json
$rel = Invoke-RestMethod -Method Post -Uri "https://api.github.com/repos/$repo/releases" -Headers $headers -Body $body -ContentType "application/json"
$upload = $rel.upload_url -replace '\{.*\}', "?name=Tony-$code.apk"
Invoke-RestMethod -Method Post -Uri $upload -Headers $headers -InFile $apk -ContentType "application/vnd.android.package-archive" | Out-Null
Write-Host "Published $($rel.html_url)"
