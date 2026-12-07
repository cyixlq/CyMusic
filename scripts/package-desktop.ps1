#Requires -Version 5.1
<#
.SYNOPSIS
    分别打出 CyMusic 桌面端的 Std / Pro 两个 MSI 渠道包。

.DESCRIPTION
    渠道常量是**编译期写死**的（`DesktopChannel.DOWNLOADS_ENABLED`，由
    `desktop/build.gradle.kts` 的 `generateChannelSource` 生成）。因此两个渠道
    必须各自在**独立的 Gradle 进程**里构建：

      同一次 Gradle 调用里连跑两次 `packageMsi` 会共用同一份编译产物
      （`desktop/build/classes` 只有一份），后一次 `-Pchannel` 会把前一次的
      常量覆盖掉，两个包里必然有一个是错的。

    这就是本脚本按顺序起两个 `gradlew.bat` 而不是在一个 Gradle 进程里声明
    两个任务的原因。任何一步非零退出都会立刻中止（`$ErrorActionPreference` +
    显式检查 `$LASTEXITCODE`），绝不静默跳过。

    产物由 Compose 的多平台打包器按 `packageName` 命名（`CyMusic-Std` /
    `CyMusic-Pro`），这里再统一改名为 `CyMusic-<渠道>-<版本>.msi`，与 Android
    APK 的渠道后缀命名保持一致，便于分发时一眼区分。

.PARAMETER Version
    产物名里的版本号。默认 `2.0.0`，与 `desktop/build.gradle.kts` 的
    `packageVersion` 同步；两者不一致时脚本只影响文件名，不影响安装包元数据。

.PARAMETER OutputDir
    汇总产物的目录。默认 `build/dist`（`build/` 已在 .gitignore 中）。

.PARAMETER SkipVlc
    跳过 `fetch-vlc.ps1`。默认不跳过：`desktop/src/desktopMain/resources/vlc/`
    不进版本库，缺了它打出来的包没有音频引擎。

.EXAMPLE
    pwsh scripts/package-desktop.ps1

.EXAMPLE
    # 只重打产物名，不动版本
    pwsh scripts/package-desktop.ps1 -Version 2.0.0
#>
param(
    [string]$Version = "2.0.0",
    [string]$OutputDir = "$PSScriptRoot/../build/dist",
    [switch]$SkipVlc
)

$ErrorActionPreference = "Stop"

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$gradlew = Join-Path $repoRoot "gradlew.bat"

# Compose 打包器把 MSI 落在 desktop/build/compose/binaries/main/msi/ 下。
$msiDir = Join-Path $repoRoot "desktop/build/compose/binaries/main/msi"

function Invoke-ChannelBuild {
    param([string]$Channel)

    Write-Host "==== 构建渠道 $Channel ===="

    # 独立进程：这是整个脚本存在的理由，不要合并成一次调用。
    & $gradlew ":desktop:packageMsi" "-Pchannel=$Channel" "--console=plain"
    if ($LASTEXITCODE -ne 0) {
        throw "渠道 $Channel 打包失败（gradlew 退出码 $LASTEXITCODE）。已中止，本次产物会被回滚。"
    }
}

function Move-ChannelMsi {
    param([string]$Channel, [string]$Label)

    $source = Join-Path $msiDir "CyMusic-$Label-$Version.msi"
    if (-not (Test-Path $source)) {
        # 打包器对版本号的处理可能与脚本参数不同，退一步按渠道名找唯一一个 msi。
        $candidates = @(Get-ChildItem -Path $msiDir -Filter "CyMusic-$Label*.msi" -ErrorAction SilentlyContinue)
        if ($candidates.Count -ne 1) {
            $found = if ($candidates.Count -eq 0) { "没有找到" } else { "找到 $($candidates.Count) 个" }
            throw "渠道 $Channel 的产物缺失：$msiDir 下$found CyMusic-$Label*.msi。"
        }
        $source = $candidates[0].FullName
    }

    $target = Join-Path $OutputDir "CyMusic-$Label-$Version.msi"
    # Move-Item 在目标已存在且是只读文件时会失败；先删掉占位。
    if (Test-Path $target) { Remove-Item -Force $target }
    Move-Item -Path $source -Destination $target -Force
    Write-Host "渠道 $Channel -> $target"
}

if (-not $SkipVlc) {
    $vlcScript = Join-Path $PSScriptRoot "fetch-vlc.ps1"
    $vlcDir = Join-Path $repoRoot "desktop/src/desktopMain/resources/vlc"
    if (-not (Test-Path (Join-Path $vlcDir "libvlc.dll"))) {
        Write-Host "缺少随包 VLC 运行时，先执行 fetch-vlc.ps1"
        & $vlcScript
        if ($LASTEXITCODE -ne 0) { throw "fetch-vlc.ps1 失败（退出码 $LASTEXITCODE）" }
    } else {
        Write-Host "随包 VLC 运行时已存在，跳过下载"
    }
}

New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null

# 顺序执行，各自独立进程。Std 先打：产物更小，能更早暴露打包环境问题。
Invoke-ChannelBuild -Channel "std"
# 记录本次运行前 OutputDir 里已有的产物：pro 失败时只回滚本次移动的 std，
# 不碰上一次运行留下的旧包（否则会把用户已有的产物一起删掉）。
$preExisting = @(Get-ChildItem -Path $OutputDir -Filter "CyMusic-*.msi" -ErrorAction SilentlyContinue |
    Select-Object -ExpandProperty FullName)

try {
    Invoke-ChannelBuild -Channel "std"
    Move-ChannelMsi -Channel "std" -Label "Std"

    Invoke-ChannelBuild -Channel "pro"
    Move-ChannelMsi -Channel "pro" -Label "Pro"
} catch {
    # 单渠道失败时留下半套产物最危险：用户很容易把「只有 Std」当成完整发布。
    # 回滚本次新产生的包，让目录回到运行前的状态，再抛出原始错误。
    $produced = @(Get-ChildItem -Path $OutputDir -Filter "CyMusic-*.msi" -ErrorAction SilentlyContinue |
        Where-Object { $preExisting -notcontains $_.FullName })
    if ($produced.Count -gt 0) {
        $produced | ForEach-Object { Remove-Item $_.FullName -Force }
        Write-Warning "已回滚本次生成的 $($produced.Count) 个产物；目录不含半套发布。"
    }
    throw
}

Write-Host "完成：$OutputDir"
Get-ChildItem -Path $OutputDir -Filter "CyMusic-*.msi" | Format-Table Name, Length
