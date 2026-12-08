#!/usr/bin/env python3
"""
把 macOS 的 VLC dmg 解成可随包分发的运行时资源。

## 为什么需要这个脚本

Windows 上的 `7z.exe` 能直接读 dmg，但**创建不了符号链接**（需要管理员权限）。
macOS 的 VLC.app 里 `libvlc.dylib` 是指向 `libvlc.5.dylib` 的软链，
解出来会变成 0 字节文件——而插件依赖的正是那个不带版本号的名字
（`@rpath/libvlccore.dylib`），0 字节的库会让 libVLC 加载直接失败。

所以这个脚本做三件事：
1. 用 7z 解 dmg；
2. **把 0 字节的软链占位替换成真库的副本**；
3. 只保留音频需要的插件，生成 `plugins.list`。

## 用法

    python scripts/extract-vlc-macos.py --dmg <path.dmg> --out <resources/vlc> --7z <path/7z.exe>

`--7z` 可省略，脚本会在 PATH 与常见安装路径里找。
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import tempfile

# macOS 的 dmg 里插件**平铺**在 `plugins/` 下（不像 Windows 分 codec/access 子目录），
# 文件名形如 `<模块>_plugin.dylib`。
#
# **必须用排除制，不能用白名单前缀**：实测 dmg 里解码器叫 `libavcodec_plugin.dylib`，
# 并不以 `libcodec_` 开头。按前缀白名单筛会把它连同绝大多数解码器一起漏掉，
# 表现为「能加载 libVLC 但什么歌都放不出声」。
#
# 因此默认全收，只剔除**明确的视频/界面/视频输出**类别。
DROP_PATTERN = re.compile(
    r"^(lib)?("
    r"video|vout|visual|skins2?|qt_|ncurses|lua_|"
    r"gl_|egl_|libplacebo_|d3d|android_display|wayland_|"
    r"yuv|i420|i422|yuy2|yv12|yuvp|"
    r"scene_|spu|subsdec|substext|zvbi|svcdsub|"
    r"x265|x264|dav1d|aom|theora|vpx|daala|schroedinger|mpeg2"
    r")",
    re.IGNORECASE,
)

# 需要把软链占位替换成真库副本的映射。
# 左侧是 dmg 里的真库文件名，右侧是插件/install_name 期望的名字。
SYMLINK_TARGETS = {
    "libvlc.5.dylib": "libvlc.dylib",
    "libvlccore.9.dylib": "libvlccore.dylib",
}


def find_7z(explicit: str | None) -> str:
    if explicit:
        return explicit
    for candidate in (
        "7z", "7za", "7zz",
        r"C:\Program Files\7-Zip\7z.exe",
        "/usr/local/bin/7z",
        "/opt/homebrew/bin/7z",
    ):
        if shutil.which(candidate) or (os.path.isabs(candidate) and os.path.isfile(candidate)):
            return candidate
    sys.exit(
        "找不到 7z。请安装 7-Zip（https://www.7-zip.org/），或用 --7z 指定路径。\n"
        "注意：7zr.exe 不支持 dmg，需要完整版 7z.exe。"
    )


def extract_dmg(seven_zip: str, dmg: str, dest: str) -> None:
    print(f"解包 {dmg}")
    # 符号链接创建失败是预期的（Windows 权限），不影响文件本体解出。
    result = subprocess.run(
        [seven_zip, "x", dmg, f"-o{dest}", "-y"],
        capture_output=True, text=True,
    )
    # 7z 在有软链错误时返回非零，但文件已解出。只在「完全没产物」时判失败。
    if not os.path.isdir(dest):
        sys.exit(f"解包失败：{result.stdout[-800:]}\n{result.stderr[-800:]}")


def find_app_dir(root: str) -> str:
    """在解包结果里找到 VLC.app 的 MacOS 目录。"""
    for dirpath, dirnames, _ in os.walk(root):
        if dirpath.endswith(os.path.join("VLC.app", "Contents", "MacOS")):
            return dirpath
    sys.exit("解包结果里找不到 VLC.app/Contents/MacOS")


def copy_core(app_macos: str, out: str) -> None:
    lib_src = os.path.join(app_macos, "lib")
    if not os.path.isdir(lib_src):
        sys.exit(f"找不到 {lib_src}")

    # 核心库放 `lib/`，插件放 `plugins/`——与官方 VLC.app 布局一致。
    # 运行时侧（VlcRuntime）按同样的相对路径解压，两边不能各写一套。
    lib_out = os.path.join(out, "lib")
    os.makedirs(lib_out, exist_ok=True)
    for real_name, wanted_name in SYMLINK_TARGETS.items():
        src = os.path.join(lib_src, real_name)
        if not os.path.isfile(src):
            sys.exit(f"缺少核心库 {real_name}（目录 {lib_src}）")
        dst = os.path.join(lib_out, wanted_name)
        shutil.copy2(src, dst)
        size = os.path.getsize(dst)
        # 断言：拷出来的必须是真库而不是 0 字节占位。
        if size == 0:
            sys.exit(f"{wanted_name} 拷成了 0 字节，源文件可能是软链占位")
        print(f"  {wanted_name}  <-  {real_name}  ({size} bytes)")


def copy_plugins(app_macos: str, out: str) -> int:
    plugins_src = os.path.join(app_macos, "plugins")
    if not os.path.isdir(plugins_src):
        sys.exit(f"找不到 {plugins_src}")

    dst_dir = os.path.join(out, "plugins")
    os.makedirs(dst_dir, exist_ok=True)

    manifest: list[str] = []
    # 插件平铺在 plugins/ 下；只处理顶层 .dylib，不递归。
    for name in sorted(os.listdir(plugins_src)):
        if not name.endswith(".dylib"):
            continue
        if DROP_PATTERN.match(name):
            continue
        src = os.path.join(plugins_src, name)
        if not os.path.isfile(src) or os.path.getsize(src) == 0:
            # 软链占位：跳过（真库已被 copy_core 处理）。
            continue
        shutil.copy2(src, os.path.join(dst_dir, name))
        manifest.append(name)

    manifest_path = os.path.join(out, "plugins.list")
    with open(manifest_path, "w", encoding="utf-8") as f:
        f.write("\n".join(manifest) + "\n")
    print(f"  插件 {len(manifest)} 个 -> {dst_dir}")
    return len(manifest)


def fix_rpath(out: str) -> None:
    """
    把 `@rpath/...` 改写成 `@loader_path/...`。

    ## 为什么必须做

    官方 dmg 里的 `libvlc.dylib` 记录的依赖是 `@rpath/libvlccore.dylib`，
    插件同样依赖 `@rpath/libvlccore.dylib`。`@rpath` 的解析依赖可执行文件里
    编译期写入的 `LC_RPATH`——那是 VLC.app 自己的主程序里写的，我们的
    Java 应用里没有。结果是：库文件都在同一目录，dyld 却找不到。

    `@loader_path` 则是「相对于加载它的那个文件所在目录」，不依赖任何外部
    rpath 声明，正好对应「所有库与插件都在同一套目录里」的随包布局。

    ## 只能在 macOS 上做

    需要 `install_name_tool`（Xcode CLT 自带）。在 Windows/Linux 上提取 dmg
    时这一步跳过——那样打出的 dmg 需要用户机器上跑一次本步，所以**推荐直接在
    macOS 机器上提取**，让产物自带正确的 install_name。
    """
    if not shutil.which("install_name_tool"):
        print("  [跳过] 没有 install_name_tool（非 macOS 环境）。")
        print("         注意：打出的包在 macOS 上可能因 @rpath 解析失败而起不了播。")
        print("         建议在 macOS 机器上重新运行本脚本。")
        return

    lib_dir = os.path.join(out, "lib")
    plugins_dir = os.path.join(out, "plugins")

    def rewrite(path: str) -> None:
        for old, new in (
            ("@rpath/libvlccore.dylib", "@loader_path/libvlccore.dylib"),
            ("@rpath/libvlc.dylib", "@loader_path/libvlc.dylib"),
        ):
            subprocess.run(
                ["install_name_tool", "-change", old, new, path],
                capture_output=True,
            )

    changed = 0
    for d in (lib_dir, plugins_dir):
        if not os.path.isdir(d):
            continue
        for name in os.listdir(d):
            if name.endswith(".dylib"):
                rewrite(os.path.join(d, name))
                changed += 1

    # libvlccore 自身也可能带 @rpath（指向自己），一并改掉。
    for dylib in ("libvlc.dylib", "libvlccore.dylib"):
        p = os.path.join(lib_dir, dylib)
        if os.path.isfile(p):
            subprocess.run(
                ["install_name_tool", "-id", f"@loader_path/{dylib}", p],
                capture_output=True,
            )
    print(f"  已修正 {changed} 个 dylib 的 install_name（@rpath → @loader_path）")


def main() -> None:
    ap = argparse.ArgumentParser(description="从 macOS VLC dmg 提取随包运行时")
    ap.add_argument("--dmg", required=True, help="vlc-<ver>-<arch>.dmg 路径")
    ap.add_argument("--out", required=True, help="输出目录（resources/vlc）")
    ap.add_argument("--seven-zip", dest="seven_zip", default=None, help="7z 可执行文件路径")
    args = ap.parse_args()

    seven_zip = find_7z(args.seven_zip)
    with tempfile.TemporaryDirectory(prefix="vlc-dmg-") as work:
        extract_dmg(seven_zip, args.dmg, work)
        app_macos = find_app_dir(work)
        print(f"VLC.app: {app_macos}")
        copy_core(app_macos, args.out)
        count = copy_plugins(app_macos, args.out)
        if count == 0:
            sys.exit("一个插件都没提取到，检查 DROP_PATTERN 是否把全部插件都排除了")
        fix_rpath(args.out)
    print(f"完成 -> {args.out}")


if __name__ == "__main__":
    main()
