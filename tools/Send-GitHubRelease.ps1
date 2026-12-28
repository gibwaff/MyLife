#requires -Version 7.0
param(
    [Parameter(Mandatory)][ValidatePattern('^[A-Za-z0-9-]+/[A-Za-z0-9_.-]+$')][string]$Repository,
    [Parameter(Mandatory)][string]$Manifest
)
$ErrorActionPreference = 'Stop'
$ghCommand = Get-Command gh -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source
if (!$ghCommand) { $ghCommand = Join-Path $PSScriptRoot '../.tools/github-cli/bin/gh.exe' }
if (!(Test-Path -LiteralPath $ghCommand)) { throw 'Install GitHub CLI and run gh auth login on the publishing computer' }
function Invoke-ReleaseGh {
    param([string[]]$Arguments)
    $output = & $ghCommand @Arguments
    if ($LASTEXITCODE) { throw "GitHub CLI failed: $($Arguments[0])" }
    return $output
}
$m = Get-Content -Raw -LiteralPath $Manifest | ConvertFrom-Json
$tag = "v$($m.versionName)"
$name = "MyLife-$($m.versionCode).apk"
$apk = Join-Path (Split-Path $Manifest) $name
if ($m.apkUrl -ne $name -or (Get-FileHash $apk).Hash -ne $m.sha256) { throw 'Local APK differs from manifest' }
Invoke-ReleaseGh @('auth','status','--hostname','github.com') | Out-Null
$r = Invoke-ReleaseGh @('api',"repos/$Repository") | ConvertFrom-Json
if ($r.private -or !$r.permissions.push) { throw 'Select a public repository with write access' }
$temp = [IO.Directory]::CreateTempSubdirectory('MyLife-release-').FullName
try {
    $releases = @(Invoke-ReleaseGh @('api',"repos/$Repository/releases?per_page=100",'--paginate','--jq','.[] | @json') | ForEach-Object { $_ | ConvertFrom-Json })
    $existing = $releases | Where-Object tag_name -CEQ $tag | Select-Object -First 1
    $stable = @($releases | Where-Object { !$_.draft -and !$_.prerelease })
    if ($stable.Count -gt 0) {
        $latest = Invoke-ReleaseGh @('api',"repos/$Repository/releases/latest") | ConvertFrom-Json
        Invoke-ReleaseGh @('release','download',$latest.tag_name,'-R',$Repository,'-p','manifest.json','-D',$temp)
        $previous = Get-Content -Raw (Join-Path $temp 'manifest.json') | ConvertFrom-Json
        if ($m.signer -ne $previous.signer -or $m.versionCode -lt $previous.versionCode -or
            ($latest.tag_name -cne $tag -and $m.versionCode -eq $previous.versionCode)) { throw 'Remote signer or version conflict' }
    }
    if ($existing -and $existing.prerelease) { throw 'Tag belongs to a prerelease' }
    if (!$existing) {
        $notes = Join-Path $temp 'notes.txt'
        [IO.File]::WriteAllText($notes,$m.changes)
        Invoke-ReleaseGh @('release','create',$tag,'-R',$Repository,'--draft','--title',"MyLife $($m.versionName)",'--notes-file',$notes)
    }
    $release = Invoke-ReleaseGh @('release','view',$tag,'-R',$Repository,'--json','assets,isDraft') | ConvertFrom-Json
    $extraApks = @($release.assets | Where-Object { $_.name -like '*.apk' -and $_.name -cne $name })
    if ($extraApks.Count) { throw 'Unexpected APK in release' }
    $verify = Join-Path $temp 'verify'
    [void][IO.Directory]::CreateDirectory($verify)
    foreach ($path in @($Manifest,$apk)) {
        $file = [IO.Path]::GetFileName($path)
        if ($file -cnotin @($release.assets.name)) {
            if (!$release.isDraft) { throw 'Published release is incomplete' }
            Invoke-ReleaseGh @('release','upload',$tag,$path,'-R',$Repository)
        }
        Invoke-ReleaseGh @('release','download',$tag,'-R',$Repository,'-p',$file,'-D',$verify)
        if ((Get-FileHash (Join-Path $verify $file)).Hash -ne (Get-FileHash $path).Hash) { throw "Remote file differs: $file" }
    }
    if ($release.isDraft) { Invoke-ReleaseGh @('release','edit',$tag,'-R',$Repository,'--draft=false','--latest') }
    $public = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repository/releases/latest"
    if ($public.tag_name -cne $tag) { throw 'Check latest release on GitHub' }
    foreach ($file in @('manifest.json',$name)) {
        $asset = @($public.assets | Where-Object name -CEQ $file)
        if ($asset.Count -ne 1) { throw "Missing public asset: $file" }
        $probe = Join-Path $temp "public-$file"
        Invoke-WebRequest -Uri $asset[0].browser_download_url -OutFile $probe
        if ((Get-FileHash $probe).Hash -ne (Get-FileHash (Join-Path $verify $file)).Hash) { throw "Public asset differs: $file" }
    }
    $public.html_url
} finally {
    # Only files created inside this invocation's private temporary directory.
    $resolvedTemp = (Resolve-Path -LiteralPath $temp).Path
    if ([IO.Path]::GetDirectoryName($resolvedTemp) -eq [IO.Path]::TrimEndingDirectorySeparator([IO.Path]::GetTempPath()) -and
        [IO.Path]::GetFileName($resolvedTemp).StartsWith('MyLife-release-')) { Remove-Item -LiteralPath $resolvedTemp -Recurse -Force }
}
