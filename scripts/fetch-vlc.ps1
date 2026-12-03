#Requires -Version 5.1
<#
.SYNOPSIS
    从官方发布包生成桌面端随包分发的 libVLC 运行时。

.DESCRIPTION
    `desktop/src/desktopMain/resources/vlc/` 里放的是 Windows x64 的 libVLC 与
    音频播放所需的 plugins。完整 VLC 包约 82MB，这里只保留必要部分（约 51MB）：

      保留：libvlc.dll、libvlccore.dll
            plugins/{codec,access,demux,audio_filter,audio_mixer,
                     audio_output,misc,packetizer,stream_filter,meta_engine}
      剔除：gui、video_output、video_filter、stream_out、access_output 等

    产物已在 .gitignore 中排除，需要时跑本脚本重建。

.EXAMPLE
    pwsh scripts/fetch-vlc.ps1
#>
param(
    [string]$VlcVersion = "3.0.24",
    [string]$Target = "$PSScriptRoot/../desktop/src/desktopMain/resources/vlc"
)

$ErrorActionPreference = "Stop"
$url = "https://get.videolan.org/vlc/$VlcVersion/win64/vlc-$VlcVersion-win64.zip"
$work = Join-Path $PSScriptRoot "../build/vlcdl"

Write-Host "下载 $url"
New-Item -ItemType Directory -Force -Path $work | Out-Null
$zip = Join-Path $work "vlc.zip"
if (-not (Test-Path $zip)) {
    Invoke-WebRequest -Uri $url -OutFile $zip
}

Write-Host "解压必要文件到 $Target"
New-Item -ItemType Directory -Force -Path $Target | Out-Null

Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [System.IO.Compression.ZipFile]::OpenRead($zip)
try {
    $keepDirs = @(
        "codec", "access", "demux", "audio_filter", "audio_mixer",
        "audio_output", "misc", "packetizer", "stream_filter", "meta_engine"
    )
    $keepFiles = @("libvlc.dll", "libvlccore.dll")
    # 视频专用编解码器：即使位于 codec 目录也剔除
    $dropPattern = "x265|x264|dav1d|aom|libass|zvbi|qsv|theora|vpx|mpeg2|schroedinger|svcdsub|spu"

    $manifest = New-Object System.Collections.Generic.List[string]
    $prefix = "vlc-$VlcVersion/"

    foreach ($entry in $archive.Entries) {
        if ([string]::IsNullOrEmpty($entry.Name)) { continue }
        $full = $entry.FullName
        if (-not $full.StartsWith($prefix)) { continue }
        $rel = $full.Substring($prefix.Length)

        $isCore = $keepFiles -contains $rel
        $isPlugin = $false
        if ($rel.StartsWith("plugins/")) {
            $parts = $rel.Split("/")
            if ($parts.Length -ge 3 -and ($keepDirs -contains $parts[1])) {
                if (-not ($parts[-1] -match $dropPattern)) { $isPlugin = $true }
            }
        }
        if (-not ($isCore -or $isPlugin)) { continue }

        $dest = Join-Path $Target $rel
        New-Item -ItemType Directory -Force -Path (Split-Path $dest) | Out-Null
        [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $dest, $true)
        if ($isPlugin) { $manifest.Add($rel.Substring("plugins/".Length)) }
    }

    $manifest.Sort()
    $manifest | Set-Content -Path (Join-Path $Target "plugins.list") -Encoding UTF8
    Write-Host "完成：$($manifest.Count) 个插件"
}
finally {
    $archive.Dispose()
}
