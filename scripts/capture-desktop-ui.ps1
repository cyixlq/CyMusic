#Requires -Version 5.1
<#
.SYNOPSIS
    截取 CyMusic 桌面端窗口，输出 PNG。

.DESCRIPTION
    用 PrintWindow + PW_RENDERFULLCONTENT 抓窗口位图，而不是屏幕截图。
    这一点是必需的：Compose Desktop 的窗口由 Skiko 硬件加速渲染，
    常规的 GDI CopyFromScreen 只能拿到一块纯色。

    另一个好处是 PrintWindow 不要求窗口在前台、也不要求屏幕解锁——
    锁屏状态下依然能截到内容（但见下方 .NOTES 关于切页的说明）。

.PARAMETER OutFile
    输出 PNG 路径。目录不存在时会自动创建。
    默认 build/screenshots/desktop-ui.png（build/ 已在 .gitignore 中）。

.PARAMETER TitleLike
    窗口标题匹配模式（-like 通配）。默认 "Cy音乐助手"
    （窗口标题取自共享资源 `Res.string.app_name`，与 Android 的 `app_name` 同值、无空格）。

    注意不要用太短的词（比如 "Cy"）：编辑器、浏览器、MOSS 自身的窗口
    标题里都可能带 "CyMusic" 字样，会被误匹配。脚本虽然会优先挑 JVM
    进程并取面积最大的窗口，但精确的标题模式才是可靠做法。

.PARAMETER WaitSeconds
    等待窗口出现的秒数。0 表示不等待，窗口不存在直接失败。
    应用刚启动时用它等窗口出来，比手工 sleep 可靠。

.PARAMETER Restore
    截图前先还原最小化的窗口（SW_RESTORE）。默认开启。

.EXAMPLE
    pwsh scripts/capture-desktop-ui.ps1

.EXAMPLE
    # 等应用启动，截到指定文件
    pwsh scripts/capture-desktop-ui.ps1 -WaitSeconds 120 -OutFile D:/shots/home.png

.NOTES
    已知限制：本脚本只截「当前显示的页面」，不能切换页签。
    切换页签需要向窗口发送鼠标事件，而锁屏状态下所有鼠标事件都会被
    锁屏界面吞掉（SetCursorPos / mouse_event / AttachThreadInput 都无效，
    WindowFromPoint 始终返回锁屏窗口）。因此要多页截图，需先解锁屏幕、
    手工切到目标页，再运行本脚本。

    这也是为什么没有把「模拟点击」一并放进来的原因——它在最常见的
    无人值守场景（锁屏）下必然失败，留着只会误导。
#>
param(
    [string]$OutFile = "$PSScriptRoot/../build/screenshots/desktop-ui.png",
    [string]$TitleLike = "Cy音乐助手",
    [int]$WaitSeconds = 0,
    [switch]$Restore = $true
)

$ErrorActionPreference = "Stop"

Add-Type -AssemblyName System.Drawing

$native = @'
using System;
using System.Runtime.InteropServices;

public class CyMusicCapture {
    [DllImport("user32.dll", SetLastError = true)]
    public static extern bool PrintWindow(IntPtr hWnd, IntPtr hdcBlt, uint nFlags);

    [DllImport("user32.dll")]
    public static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);

    [DllImport("user32.dll")]
    public static extern bool IsIconic(IntPtr hWnd);

    [DllImport("user32.dll")]
    public static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);

    [StructLayout(LayoutKind.Sequential)]
    public struct RECT { public int Left, Top, Right, Bottom; }
}
'@

if (-not ("CyMusicCapture" -as [type])) {
    Add-Type -TypeDefinition $native
}

# PW_RENDERFULLCONTENT：让 PrintWindow 走 DWM 合成结果。
# 对 Skiko 这类硬件加速窗口，不带这个标志只能拿到纯色。
$PW_RENDERFULLCONTENT = 2
$SW_RESTORE = 9

function Find-AppWindow {
    param([string]$Pattern)

    $candidates = @(Get-Process | Where-Object {
        $_.MainWindowHandle -ne 0 -and $_.MainWindowTitle -like "*$Pattern*"
    })

    if ($candidates.Count -eq 0) { return $null }
    if ($candidates.Count -eq 1) { return $candidates[0] }

    # 多个匹配时优先 JVM 进程：桌面端是 Gradle 起的 java.exe，
    # 而编辑器 / 浏览器 / MOSS 的标题里也可能出现项目名。
    $jvm = @($candidates | Where-Object { $_.ProcessName -match '^(java|javaw)$' })
    if ($jvm.Count -eq 1) { return $jvm[0] }
    if ($jvm.Count -gt 1) { $candidates = $jvm }

    # 仍不唯一时取窗口面积最大的：真正的应用窗口通常比残留的提示窗大。
    $best = $null
    $bestArea = -1
    foreach ($p in $candidates) {
        $r = New-Object CyMusicCapture+RECT
        if ([CyMusicCapture]::GetWindowRect($p.MainWindowHandle, [ref]$r)) {
            $area = ($r.Right - $r.Left) * ($r.Bottom - $r.Top)
            if ($area -gt $bestArea) {
                $bestArea = $area
                $best = $p
            }
        }
    }
    return $best
}

$proc = $null
if ($WaitSeconds -gt 0) {
    Write-Host "等待窗口出现（最多 $WaitSeconds 秒）…"
    $deadline = (Get-Date).AddSeconds($WaitSeconds)
    while ((Get-Date) -lt $deadline) {
        $proc = Find-AppWindow -Pattern $TitleLike
        if ($proc) { break }
        Start-Sleep -Milliseconds 1000
    }
} else {
    $proc = Find-AppWindow -Pattern $TitleLike
}

if (-not $proc) {
    Write-Error "未找到标题包含 '$TitleLike' 的窗口。应用是否已启动？"
    exit 2
}

$h = $proc.MainWindowHandle
Write-Host "目标窗口：pid=$($proc.Id) hwnd=$h title=$($proc.MainWindowTitle)"

if ($Restore -and [CyMusicCapture]::IsIconic($h)) {
    Write-Host "窗口已最小化，先还原。"
    [void][CyMusicCapture]::ShowWindow($h, $SW_RESTORE)
    Start-Sleep -Milliseconds 800
}

$rect = New-Object CyMusicCapture+RECT
if (-not [CyMusicCapture]::GetWindowRect($h, [ref]$rect)) {
    Write-Error "GetWindowRect 失败（hwnd=$h）。"
    exit 3
}

$width = $rect.Right - $rect.Left
$height = $rect.Bottom - $rect.Top
if ($width -le 0 -or $height -le 0) {
    Write-Error "窗口尺寸无效：${width}x${height}"
    exit 4
}

$dir = Split-Path -Parent $OutFile
if ($dir -and -not (Test-Path $dir)) {
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
}

# 先试 PW_RENDERFULLCONTENT，失败再退回 0（老式 WM_PRINT）。
# 每次失败都重建位图：PrintWindow 失败时位图内容不可信。
$flags = @($PW_RENDERFULLCONTENT, 0)
$saved = $false

foreach ($flag in $flags) {
    for ($attempt = 1; $attempt -le 5; $attempt++) {
        $bmp = New-Object System.Drawing.Bitmap($width, $height)
        $g = [System.Drawing.Graphics]::FromImage($bmp)
        $hdc = $g.GetHdc()
        $ok = $false
        try {
            $ok = [CyMusicCapture]::PrintWindow($h, $hdc, [uint32]$flag)
        } finally {
            $g.ReleaseHdc($hdc)
            $g.Dispose()
        }

        if ($ok) {
            $bmp.Save($OutFile, [System.Drawing.Imaging.ImageFormat]::Png)
            $bmp.Dispose()
            $saved = $true
            Write-Host "已保存：$OutFile（${width}x${height}，flag=$flag，第 $attempt 次尝试）"
            break
        }

        $bmp.Dispose()
        Start-Sleep -Milliseconds 600
    }
    if ($saved) { break }
}

if (-not $saved) {
    Write-Error "PrintWindow 多次重试仍失败。窗口可能正在销毁，或进程已退出。"
    exit 5
}

exit 0
