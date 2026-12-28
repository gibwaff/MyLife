#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateRange(2, 2100000000)][int]$VersionCode,
    [Parameter(Mandatory)][ValidatePattern('^[0-9A-Za-z._-]{1,48}$')][string]$VersionName,
    [Parameter(Mandatory)][ValidateLength(1,6000)][string]$Changes,
    [Parameter(Mandatory)][string]$Directory,
    [switch]$PersonalChannel,
    [ValidatePattern('^[A-Za-z0-9-]+/[A-Za-z0-9_.-]+$')][string]$GitHubRepo,
    [switch]$Publish,
    [uri]$PublicManifest
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$destination = [IO.Path]::GetFullPath($Directory)
if ($PublicManifest -and $PublicManifest.Scheme -ne 'https') { throw 'PublicManifest must use HTTPS' }
if ($Publish -and !$GitHubRepo) { throw '-Publish requires -GitHubRepo owner/repo' }
Push-Location $root
try {
    if (!$env:JAVA_HOME -and (Test-Path "$env:APPDATA/PrismLauncher/java/java-runtime-gamma/bin/javac.exe")) {
        $env:JAVA_HOME = "$env:APPDATA/PrismLauncher/java/java-runtime-gamma"
    }
    if (!$env:ANDROID_HOME -and (Test-Path '.tools/sdk')) { $env:ANDROID_HOME = "$root/.tools/sdk" }
    if (!$env:GRADLE_USER_HOME -and (Test-Path '.tools/gradle')) { $env:GRADLE_USER_HOME = "$root/.tools/gradle" }
    if ($PersonalChannel) {
        $env:MYLIFE_KEYSTORE = (Resolve-Path '.tools/android-user/debug.keystore').Path
        $env:MYLIFE_KEY_ALIAS = 'androiddebugkey'
        $env:MYLIFE_STORE_PASSWORD = 'android'
        $env:MYLIFE_KEY_PASSWORD = 'android'
    }
    if (!$env:MYLIFE_KEYSTORE) { throw 'Configure signing variables or use -PersonalChannel for the original installation.' }
    & .\gradlew.bat :app:assembleRelease "-PreleaseCode=$VersionCode" "-PreleaseName=$VersionName" "-PgithubRepo=$GitHubRepo"
    if ($LASTEXITCODE) { throw 'Gradle build failed' }
    $apk = (Resolve-Path 'app/build/outputs/apk/release/app-release.apk').Path
    $buildTools = Join-Path $env:ANDROID_HOME 'build-tools/34.0.0'
    $cert = & "$buildTools/apksigner.bat" verify --print-certs $apk
    if ($LASTEXITCODE -or ($cert -join "`n") -notmatch 'certificate SHA-256 digest: ([0-9a-fA-F]{64})') { throw 'APK signature check failed' }
    $signer = $Matches[1].ToLowerInvariant()
    $badging = & "$buildTools/aapt.exe" dump badging $apk
    if ($LASTEXITCODE -or $badging[0] -notmatch "^package: name='app\.mylife\.shell' versionCode='$VersionCode' versionName='$([regex]::Escape($VersionName))'") { throw 'Unexpected APK metadata' }
    $min = [regex]::Match(($badging -join "`n"),"sdkVersion:'(\d+)'")
    if (!$min.Success) { throw 'Missing minSdk' }
    [IO.Directory]::CreateDirectory($destination) | Out-Null
    $lock = [IO.File]::Open((Join-Path $destination '.publish.lock'),'OpenOrCreate','ReadWrite','None')
    try {
        $manifest = Join-Path $destination 'manifest.json'
        if (Test-Path $manifest) {
            $old = Get-Content -Raw -LiteralPath $manifest | ConvertFrom-Json
            if ($Publish -and $old.versionCode -eq $VersionCode -and $old.signer -eq $signer -and
                $old.versionName -ceq $VersionName -and $old.changes -ceq $Changes -and $old.sha256 -eq (Get-FileHash $apk).Hash) {
                & "$PSScriptRoot/Send-GitHubRelease.ps1" -Repository $GitHubRepo -Manifest $manifest
                return
            }
            if ($old.versionCode -ge $VersionCode -or $old.signer -ne $signer) { throw 'Expected a higher version and the same signer' }
        }
        $name = "MyLife-$VersionCode.apk"
        $target = Join-Path $destination $name
        $hash = (Get-FileHash $apk).Hash.ToLowerInvariant()
        if (!(Test-Path $target)) {
            [IO.File]::Copy($apk, "$target.part", $true)
            if ((Get-FileHash "$target.part").Hash -ne $hash) { throw 'Copy verification failed' }
            [IO.File]::Move("$target.part",$target)
        }
        if ((Get-FileHash $target).Hash -ne $hash) { throw 'Version already has a different APK' }
        if ($PublicManifest) {
            $probe = [IO.Path]::GetTempFileName()
            try {
                Invoke-WebRequest -Uri ([uri]::new($PublicManifest,$name)) -MaximumRedirection 0 -OutFile $probe
                if ((Get-FileHash $probe).Hash -ne $hash) { throw 'Published APK hash mismatch' }
            } finally { [IO.File]::Delete($probe) }
        }
        $release = [ordered]@{format=1; applicationId='app.mylife.shell'; versionCode=$VersionCode; versionName=$VersionName;
            publishedAt=[datetime]::UtcNow.ToString('o'); minSdk=[int]$min.Groups[1].Value; apkUrl=$name;
            size=(Get-Item $target).Length; sha256=$hash; signer=$signer; changes=$Changes}
        $json = $release | ConvertTo-Json
        [IO.File]::WriteAllText((Join-Path $destination "release-$VersionCode.json"),$json)
        [IO.File]::WriteAllText("$manifest.next",$json)
        [IO.File]::Move("$manifest.next",$manifest,$true)
        Write-Output $manifest
        if ($Publish) { & "$PSScriptRoot/Send-GitHubRelease.ps1" -Repository $GitHubRepo -Manifest $manifest }
    } finally { $lock.Dispose() }
} finally { Pop-Location }
