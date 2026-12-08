#!/bin/sh
# =============================================================================
# 为随包分发的桌面端 libVLC 准备运行时（macOS / Linux）。
#
# 与 Windows 的 scripts/fetch-vlc.ps1 对应，产物落在同一位置：
#   desktop/src/desktopMain/resources/vlc/
# 该目录**不进版本库**（见 .gitignore），由本脚本按需生成。
#
# ## 为什么不用一个脚本通吃三平台
#
# 各平台的官方分发形态完全不同，提取工具也不同：
#   Windows : vlc-<ver>-win64.zip   → unzip
#   macOS   : vlc-<ver>-<arch>.dmg  → hdiutil（macOS 专有）
#   Linux   : 发行版 deb / snap     → dpkg-deb（无官方 tarball）
# 把三套逻辑塞进一个脚本只会让每一条分支都难以维护。
#
# ## 用法
#
#   macOS : sh scripts/fetch-vlc.sh          # 自动识别 arm64 / x86_64
#   Linux : sh scripts/fetch-vlc.sh          # 从系统已安装的 VLC 复制
#
# 环境变量：
#   VLC_VERSION  默认 3.0.24
#   VLC_SRC      Linux 下 VLC 库所在目录（默认自动探测）
# =============================================================================
set -eu

VLC_VERSION="${VLC_VERSION:-3.0.24}"
TARGET="$(cd "$(dirname "$0")/.." && pwd)/desktop/src/desktopMain/resources/vlc"
OS="$(uname -s)"

# 只保留音频播放需要的插件目录，与 Windows 脚本保持一致。
KEEP_DIRS="codec access demux audio_filter audio_mixer audio_output misc packetizer stream_filter meta_engine"
# 视频专用编解码器即使在这些目录里也剔除（本项目只播音频）。
DROP_PATTERN="x265|x264|dav1d|aom|libass|zvbi|qsv|theora|vpx|mpeg2|schroedinger|svcdsub|spu"

# macOS 的插件平铺在 plugins/ 下，没有目录可以筛选，只能按文件名排除。
# **不能用白名单前缀**：实测解码器叫 libavcodec_plugin.dylib，不以 libcodec_ 开头，
# 白名单会把它和绝大多数解码器一起漏掉（表现为能加载 libVLC 但没声音）。
MACOS_DROP_PATTERN="^(lib)?(video|vout|visual|skins2?|qt_|ncurses|lua_|gl_|egl_|libplacebo_|d3d|yuv|i420|i422|yuy2|yv12|yuvp|scene_|spu|subsdec|substext|zvbi|svcdsub|x265|x264|dav1d|aom|theora|vpx|daala|schroedinger|mpeg2)"

# -----------------------------------------------------------------------------
# macOS：从官方 dmg 里取出 VLC.app 的 lib 目录与 plugins
# -----------------------------------------------------------------------------
prepare_macos() {
    ARCH="$(uname -m)"           # arm64 / x86_64
    case "$ARCH" in
        arm64)  DMG_ARCH="arm64" ;;
        x86_64) DMG_ARCH="intel64" ;;
        *) echo "不支持的 macOS 架构: $ARCH" >&2; exit 1 ;;
    esac

    URL="https://get.videolan.org/vlc/$VLC_VERSION/macosx/vlc-$VLC_VERSION-$DMG_ARCH.dmg"
    WORK="$(cd "$(dirname "$0")/.." && pwd)/build/vlcdl"
    mkdir -p "$WORK"

    DMG="$WORK/vlc-$VLC_VERSION-$DMG_ARCH.dmg"
    if [ ! -f "$DMG" ]; then
        echo "下载 $URL"
        curl -fL --retry 3 -o "$DMG" "$URL"
    fi

    echo "挂载 dmg"
    MNT="$(mktemp -d)"
    hdiutil attach "$DMG" -mountpoint "$MNT" -nobrowse -quiet
    # 卸载要在任何退出路径上发生，否则下次挂载会冲突。
    trap 'hdiutil detach "$MNT" -quiet || true; rmdir "$MNT" 2>/dev/null || true' EXIT

    APP_LIB="$MNT/VLC.app/Contents/MacOS/lib"
    APP_PLUGINS="$MNT/VLC.app/Contents/MacOS/plugins"
    if [ ! -d "$APP_LIB" ]; then
        echo "dmg 里没有找到 VLC.app/Contents/MacOS/lib" >&2
        exit 1
    fi

    mkdir -p "$TARGET/lib"
    echo "复制核心库到 lib/"
    # 官方 dmg 里 libvlc.dylib 是指向 libvlc.5.dylib 的软链。
    # 用 cp -L 解引用，避免在非 HFS+ 文件系统上拷成 0 字节的坏文件。
    cp -fL "$APP_LIB/libvlc.5.dylib"     "$TARGET/lib/libvlc.dylib"
    cp -fL "$APP_LIB/libvlccore.9.dylib" "$TARGET/lib/libvlccore.dylib"

    # 官方 dmg 的插件**平铺**在 plugins/ 下（不像 Windows 分 codec/access 子目录）。
    # 只能按文件名排除，不能用白名单前缀——解码器叫 libavcodec_plugin.dylib，
    # 并不以 libcodec_ 开头。
    echo "复制插件（排除视频/界面类）"
    MANIFEST="$TARGET/plugins.list"
    : > "$MANIFEST"
    mkdir -p "$TARGET/plugins"
    for f in "$APP_PLUGINS"/*.dylib; do
        [ -f "$f" ] || continue
        base="$(basename "$f")"
        # 用 grep -Ei，兼容 macOS 的 BSD grep。
        if printf '%s' "$base" | grep -Eiq "$MACOS_DROP_PATTERN"; then continue; fi
        cp -f "$f" "$TARGET/plugins/"
        printf '%s\n' "$base" >> "$MANIFEST"
    done
    # 排序让产物可复现（同样的输入得到同样的清单）。
    sort -o "$MANIFEST" "$MANIFEST"

    # @rpath → @loader_path：VLC.app 的主程序里写了 LC_RPATH，我们的 Java 应用没有。
    # 不改的话，库即使都在同一目录，dyld 也解析不到。
    if command -v install_name_tool >/dev/null 2>&1; then
        for f in "$TARGET/lib"/*.dylib "$TARGET/plugins"/*.dylib; do
            [ -f "$f" ] || continue
            install_name_tool -change @rpath/libvlccore.dylib @loader_path/libvlccore.dylib "$f" 2>/dev/null || true
            install_name_tool -change @rpath/libvlc.dylib @loader_path/libvlc.dylib "$f" 2>/dev/null || true
        done
        install_name_tool -id @loader_path/libvlc.dylib     "$TARGET/lib/libvlc.dylib" 2>/dev/null || true
        install_name_tool -id @loader_path/libvlccore.dylib "$TARGET/lib/libvlccore.dylib" 2>/dev/null || true
        echo "已把 @rpath 修正为 @loader_path"
    fi

    echo "完成：$(wc -l < "$MANIFEST" | tr -d ' ') 个插件 → $TARGET"
}

# -----------------------------------------------------------------------------
# Linux：从系统已安装的 VLC 复制（官方不提供 Linux tarball）
# -----------------------------------------------------------------------------
prepare_linux() {
    # VLC 在发行版里通常是 apt/dnf 装的，库位置随发行版与架构变化。
    if [ -z "${VLC_SRC:-}" ]; then
        for d in /usr/lib/x86_64-linux-gnu/vlc /usr/lib64/vlc /usr/lib/vlc /usr/local/lib/vlc; do
            if [ -d "$d/plugins" ]; then VLC_SRC="$d"; break; fi
        done
    fi
    if [ -z "${VLC_SRC:-}" ] || [ ! -d "$VLC_SRC" ]; then
        cat >&2 <<'MSG'
没有找到系统安装的 VLC 库目录。

Linux 上 VLC 官方不提供可解包的 tarball，随包运行时只能从系统安装取。
请先安装 VLC：

  Debian/Ubuntu : sudo apt install vlc
  Fedora        : sudo dnf install vlc
  Arch          : sudo pacman -S vlc

装好后重新运行本脚本。如果 VLC 装在非标准位置，用 VLC_SRC 指定：

  VLC_SRC=/opt/vlc/lib sh scripts/fetch-vlc.sh
MSG
        exit 1
    fi

    echo "使用 VLC 库目录: $VLC_SRC"
    mkdir -p "$TARGET"

    echo "复制核心库"
    # soname（.so.5 / .so.9）与不带版本号的名字都带上：
    # loader 找 soname，部分插件按不带版本的名字找。
    for f in libvlc.so.5 libvlc.so libvlccore.so.9 libvlccore.so; do
        if [ -f "$VLC_SRC/$f" ]; then cp -f "$VLC_SRC/$f" "$TARGET/"; fi
    done

    echo "复制插件（仅音频相关目录）"
    MANIFEST="$TARGET/plugins.list"
    : > "$MANIFEST"
    PLUGINS=""
    for d in "$VLC_SRC/plugins" "$VLC_SRC/vlc/plugins" /usr/lib/x86_64-linux-gnu/vlc/plugins; do
        if [ -d "$d" ]; then PLUGINS="$d"; break; fi
    done
    if [ -z "$PLUGINS" ]; then
        echo "找不到 plugins 目录，播放将缺少编解码器" >&2
        exit 1
    fi

    for dir in $KEEP_DIRS; do
        [ -d "$PLUGINS/$dir" ] || continue
        mkdir -p "$TARGET/plugins/$dir"
        for f in "$PLUGINS/$dir"/*.so; do
            [ -f "$f" ] || continue
            base="$(basename "$f")"
            if printf '%s' "$base" | grep -Eiq "$DROP_PATTERN"; then continue; fi
            cp -f "$f" "$TARGET/plugins/$dir/"
            printf '%s/%s\n' "$dir" "$base" >> "$MANIFEST"
        done
    done
    sort -o "$MANIFEST" "$MANIFEST"

    echo "完成：$(wc -l < "$MANIFEST" | tr -d ' ') 个插件 → $TARGET"
    echo ""
    echo "注意：Linux 的 .so 依赖系统库（libx11、libdbus、libpulse 等）。"
    echo "打包成 AppImage 由 jpackage 收集依赖闭包；若运行时仍报缺库，"
    echo "用 ldd $TARGET/libvlc.so.5 查看具体缺哪一个。"
}

case "$OS" in
    Darwin) prepare_macos ;;
    Linux)  prepare_linux ;;
    *) echo "本脚本只处理 macOS / Linux；Windows 请用 scripts/fetch-vlc.ps1" >&2; exit 1 ;;
esac
