#!/usr/bin/env bash
#
# 在 CI 上打出桌面端安装包，按渠道（std / pro）分别调用两次独立的 Gradle 进程。
#
# ## 为什么必须两个独立进程
#
# 与 `scripts/package-desktop.ps1` 同一条约束：渠道常量由
# `desktop/build.gradle.kts` 的 `generateChannelSource` 在**编译期写死**。
# 同一次 Gradle 调用里连跑两次 `package*` 会共用 `desktop/build/classes`，
# 后一次 `-Pchannel` 覆盖前一次，两个包必有一个是错的。
#
# ## 为什么用 bash 跨三个平台
#
# Windows runner 自带 Git Bash，Linux/macOS 原生就有。统一成 bash 后，
# 「循环几个渠道、产物怎么改名」只写一份，不会出现 PowerShell 与 POSIX
# 两份脚本各自漂移。Windows 上仍然调用 `gradlew.bat`（见 run_gradle）。
#
# 用法：package-desktop.sh <windows|macos|linux>
#
# 环境变量：
#   CHANNEL  both（默认）| std | pro
#
# 产物：统一落到 build/dist/，命名 CyMusic-<Std|Pro>-<版本>.<ext>

set -euo pipefail

TARGET_OS="${1:-}"
if [ -z "$TARGET_OS" ]; then
    echo "用法：$0 <windows|macos|linux>" >&2
    exit 2
fi

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$REPO_ROOT"

CHANNEL_FILTER="${CHANNEL:-both}"

# 版本号从版本目录读，与 :app / :desktop 同源（不要在这里另写一份）。
VERSION_NAME="$(grep -E '^appVersionName *= *"' gradle/libs.versions.toml | head -1 | sed -E 's/.*"(.*)".*/\1/')"
if [ -z "$VERSION_NAME" ]; then
    echo "无法从 gradle/libs.versions.toml 读取 appVersionName" >&2
    exit 1
fi

DIST_DIR="$REPO_ROOT/build/dist"
# Compose 打包器按 TargetFormat 的输出目录名落盘（Msi→msi、Dmg→dmg、Deb→deb）。
COMPOSE_BIN="$REPO_ROOT/desktop/build/compose/binaries/main"

case "$TARGET_OS" in
    windows) PACKAGE_TASK="packageMsi"; ARTIFACT_EXT="msi" ;;
    macos)   PACKAGE_TASK="packageDmg"; ARTIFACT_EXT="dmg" ;;
    linux)   PACKAGE_TASK="packageDeb"; ARTIFACT_EXT="deb" ;;
    *) echo "未知目标平台：$TARGET_OS" >&2; exit 2 ;;
esac

# gradlew 在版本库里的模式是 100644（没有执行位），Linux/macOS 上直接 ./gradlew
# 会 Permission denied。这里显式补一次，Windows 上 chmod 是空操作。
chmod +x gradlew 2>/dev/null || true

run_gradle() {
    # **不要按 TARGET_OS 选 gradlew / gradlew.bat**：这一步本来就跑在宿主 OS 上，
    # 取决于 runner 是什么，而不是「要为哪个平台打包」。
    # 两者都判一次，宿主是哪个就用哪个（Windows runner 的 Git Bash 里
    # gradlew.bat 没有可执行位，必须走 `sh` 调起；Linux/macOS 只有 gradlew）。
    if [ -f gradlew ]; then
        if [ -x gradlew ]; then
            ./gradlew "$@"
        else
            sh gradlew "$@"
        fi
    elif [ -f gradlew.bat ]; then
        # 没有 sh 版（理论上不会）时用 .bat。cmd //c 是 Git Bash 下调用批处理的写法。
        cmd //c gradlew.bat "$@"
    else
        echo "既没有 gradlew 也没有 gradlew.bat，无法构建" >&2
        exit 1
    fi
}

# WiX 是打 MSI 的前提。Compose 默认会从 GitHub 下载
# `wix311-binaries.zip`；但下载链路上的证书/代理问题（例如企业 MITM 证书、
# 或 runner 证书库陈旧）会让打包在**下载阶段**就失败，跟代码无关。
# GitHub 的 windows runner 预装了 WiX，因此优先用预装的：
#   - `compose.desktop.application.downloadWix=false` 关掉自动下载
#   - `-Dwix.path` 指向预装目录（compose 与 WiX 自己都认这个系统属性）
# 只有在找不到预装目录时才退回默认行为。
WIX_ARGS=()
if [ "$TARGET_OS" = "windows" ]; then
    WIX_DIR=""
    for candidate in \
        "/c/Program Files (x86)/WiX Toolset v3.14/bin" \
        "/c/Program Files (x86)/WiX Toolset v3.11/bin" \
        "C:/Program Files (x86)/WiX Toolset v3.14/bin" \
        "C:/Program Files (x86)/WiX Toolset v3.11/bin"; do
        if [ -x "$candidate/candle.exe" ] || [ -x "$candidate/candle" ]; then
            WIX_DIR="$candidate"
            break
        fi
    done

    if [ -n "$WIX_DIR" ]; then
        echo "使用预装 WiX：$WIX_DIR"
        WIX_ARGS=(
            "-Dorg.gradle.project.compose.desktop.application.downloadWix=false"
            "-Dwix.path=$WIX_DIR"
        )
    else
        echo "未找到预装 WiX，回退到 Compose 自动下载（需要能访问 GitHub Releases）"
    fi
fi

# 渠道名 → 渠道标签（与 packageName / versionNameSuffix 大小写一致）。
label_of() {
    case "$1" in
        std) echo "Std" ;;
        pro) echo "Pro" ;;
        *) echo "未知渠道：$1" >&2; exit 2 ;;
    esac
}

# 逐个渠道构建。顺序固定 std → pro（std 产物更小，先暴露环境问题）。
build_channel() {
    local channel="$1"
    local label
    label="$(label_of "$channel")"

    # 变量后面紧跟全角括号时必须加 {}：macOS 自带的 bash 3.2 会把 0x80 以上
    # 的字节并进变量名，报 channel（: unbound variable。Linux 上不复现，
    # 所以只有 macOS 那个 job 挂。
    echo "==== 构建渠道 ${channel}（$TARGET_OS / ${PACKAGE_TASK}）===="
    # 每一步都是独立进程：这是脚本存在的理由，不要合并。
    # WIX_ARGS 只在 windows 下非空（见文件上方说明）。
    run_gradle ":desktop:$PACKAGE_TASK" "-Pchannel=$channel" \
        ${WIX_ARGS[@]+"${WIX_ARGS[@]}"} --console=plain --stacktrace

    local src_dir="$COMPOSE_BIN/$ARTIFACT_EXT"
    local src="$src_dir/CyMusic-$label-$VERSION_NAME.$ARTIFACT_EXT"

    if [ ! -f "$src" ]; then
        # 打包器对版本号/命名的处理可能与脚本预期不同，退一步按渠道名找唯一产物。
        local candidates
        candidates="$(find "$src_dir" -maxdepth 1 -name "CyMusic-$label*.$ARTIFACT_EXT" -type f 2>/dev/null || true)"
        local count
        count="$(printf '%s\n' "$candidates" | grep -c . || true)"
        if [ "$count" -ne 1 ]; then
            if [ "$count" -eq 0 ]; then
                echo "渠道 $channel 的产物缺失：$src_dir 下没有 CyMusic-$label*.$ARTIFACT_EXT" >&2
            else
                echo "渠道 $channel 的产物不唯一（$count 个）：" >&2
                printf '%s\n' "$candidates" >&2
            fi
            exit 1
        fi
        src="$candidates"
    fi

    mkdir -p "$DIST_DIR"
    local dst="$DIST_DIR/CyMusic-$label-$VERSION_NAME.$ARTIFACT_EXT"
    # 覆盖上一次的占位：CI 是干净环境，但本地重跑时会撞名。
    rm -f "$dst"
    cp -v "$src" "$dst"
}

case "$CHANNEL_FILTER" in
    both) build_channel std; build_channel pro ;;
    std)  build_channel std ;;
    pro)  build_channel pro ;;
    *) echo "未知 CHANNEL：${CHANNEL_FILTER}（只接受 both / std / pro）" >&2; exit 2 ;;
esac

echo "==== 产物汇总 ===="
ls -la "$DIST_DIR"
