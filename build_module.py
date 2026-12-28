#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""组装 ag2a Magisk 模块 zip。

用法: python build_module.py [版本号]
  - 源码壳:  src/           (module.prop / *.sh / customize.sh)
  - arm64 运行集: rootfs/    (usr/local/bin/agent2api-server + lib/*.so + app/ui + etc + usr/share/zoneinfo)
  - 伴生 App: android-widget/build/outputs/apk/release/*.apk（先 gradle assembleRelease；缺了直接报错）
  - 产物:    publish/Agent2API-Magisk-v<版本>.zip

rootfs/ 保持镜像内目录结构（usr/local/bin、app/ui、usr/share/zoneinfo），
打包时映射到模块内的 bin/、ui/、zoneinfo/。
"""
import os
import re
import shutil
import subprocess
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, "src")
ROOTFS = os.path.join(HERE, "rootfs")
PUB = os.path.join(HERE, "publish")
STAGE = os.path.join(HERE, ".stage")

RUNTIME = {
    os.path.join(ROOTFS, "usr", "local", "bin", "agent2api-server"): "bin/agent2api-server",
    os.path.join(ROOTFS, "lib", "ld-linux-aarch64.so.1"): "lib/ld-linux-aarch64.so.1",
    os.path.join(ROOTFS, "lib", "libc.so.6"): "lib/libc.so.6",
    os.path.join(ROOTFS, "lib", "libm.so.6"): "lib/libm.so.6",
    os.path.join(ROOTFS, "lib", "libgcc_s.so.1"): "lib/libgcc_s.so.1",
    # spawn hook：让 glibc 插件在缺 /lib 的 Android 上能被拉起来（源码见 src/spawnhook/）
    os.path.join(SRC, "spawnhook", "libspawnhook.so"): "lib/libspawnhook.so",
    # 老 soname 空壳：Bun（脚本插件运行时）仍写死 NEEDED libpthread.so.0 等，
    # glibc 2.34 起它们并进 libc，只剩发行版里的空壳，见 src/compat/README.md
    os.path.join(SRC, "compat", "libpthread.so.0"): "lib/libpthread.so.0",
    os.path.join(SRC, "compat", "libdl.so.2"): "lib/libdl.so.2",
    os.path.join(SRC, "compat", "librt.so.1"): "lib/librt.so.1",
    # DNS 应答器：3.5.1 起网关不再自带 dnsproxy，而 Android 没有 /etc/resolv.conf，
    # glibc 会回落到 127.0.0.1:53 发查询 —— 必须有人在 53 应答，否则全部 dns error。
    # 源码见 src/dnsfix/dnsstub.c，由 CI 用 aarch64 gcc 编译（见 .github/workflows/build.yml）。
    os.path.join(SRC, "bin", "dnsstub"): "bin/dnsstub",
    os.path.join(ROOTFS, "etc", "ca-certificates.crt"): "etc/ca-certificates.crt",
    os.path.join(ROOTFS, "usr", "share", "zoneinfo", "Asia", "Shanghai"): "zoneinfo/Asia/Shanghai",
}

SHELLS = ["service.sh", "control.sh", "refresh.sh", "rt.sh", "updater.sh", "action.sh", "uninstall.sh", "watchdog.sh", "dnsd.sh"]
# loader 也要带执行位：KernelSU 的安装器会先 set_perm_recursive 0644 再跑 customize.sh，
# 这里写对能少一层依赖（正常路径下 customize.sh / service.sh 都还会再兜一次）。
EXEC = set(SHELLS) | {"customize.sh", "check.sh", "lib/ld-linux-aarch64.so.1"}
S_IFREG = 0o100000   # zip 的 external_attr 里不带这个位时，部分解压器会按 DOS 属性当普通文件

EM_AARCH64 = 0xB7   # 防呆：曾经把 amd64 的 so 打进包里


def elf_machine(path):
    with open(path, "rb") as f:
        head = f.read(20)
    if head[:4] != b"\x7fELF":
        return None
    return int.from_bytes(head[18:20], "little")


def version_code(ver):
    """版本号 → versionCode（必须是递增整数，模块管理器只认这个）。

    现在的命名：`26.10.26_3` = 2026-10-26 当天的第 3 个版本 → 26102600 + 3 = 26102603。
    老命名 `1.9.2` 仍兼容（→ 10902），免得历史包重打时编号跳变。
    """
    m = re.match(r"^(\d{2})\.(\d{2})\.(\d{2})_(\d{1,2})$", ver)
    if m:
        yy, mm, dd, n = m.groups()
        return int(yy + mm + dd) * 100 + int(n)
    parts = (ver.split(".") + ["0", "0"])[:3]
    return int(parts[0]) * 10000 + int(parts[1]) * 100 + int(parts[2])


def main():
    ver = sys.argv[1] if len(sys.argv) > 1 else "1.1.0"
    os.makedirs(PUB, exist_ok=True)
    shutil.rmtree(STAGE, ignore_errors=True)
    os.makedirs(STAGE)

    # 1) 壳
    for name in os.listdir(SRC):
        s = os.path.join(SRC, name)
        if os.path.isfile(s):
            shutil.copy2(s, os.path.join(STAGE, name))

    # 1b) webroot：管理器里的「打开」按钮入口（APatch / KernelSU 原生支持）。
    #     Magisk 上游没有 WebView，需要 KsuWebUI / MMRL 之类的宿主才会显示，
    #     但目录带进去无害，不认识的实现直接忽略。
    wr = os.path.join(SRC, "webroot")
    if not os.path.isdir(wr):
        sys.exit("缺少 webroot 目录")
    shutil.copytree(wr, os.path.join(STAGE, "webroot"))

    # 1c) 注入本仓库地址：WebUI 的「打开 GitHub 更新地址」+ module.prop 的 updateJson。
    #     CI 传 $AG2A_SELF_REPO=${{ github.repository }}；本地构建用下面默认值。
    #     二进制替换，避免换行/编码搅乱；漏替换在打包前直接报错。
    #     updateJson 走 GitHub Pages（raw.githubusercontent 国内连不上，gh-proxy 又要多一跳、
    #     还可能被管理器判超时 ⇒ 拉不到 update.json 就等于「永远没更新」）。
    self_repo = os.environ.get("AG2A_SELF_REPO", "line-zys/Agent2API-Magisk").strip()
    _owner, _, _name = self_repo.partition("/")
    # 不含 "/" 时 pages 会变成空串 ⇒ updateJson=https:///update.json：占位符检查只查
    # token 残留，查不出这种坏 URL，管理器那边就是「永远查不到更新」。直接拦下。
    if not _owner or not _name:
        sys.exit("AG2A_SELF_REPO 必须是 owner/repo，当前是 %r" % self_repo)
    pages = "%s.github.io/%s" % (_owner, _name)
    subs = [(b"__AG2A_REPO__", self_repo.encode("utf-8")),
            (b"__AG2A_PAGES__", pages.encode("utf-8"))]
    for rel in ("webroot/index.html", "module.prop"):
        p = os.path.join(STAGE, rel.replace("/", os.sep))
        with open(p, "rb") as f:
            data = f.read()
        for tok, val in subs:
            data = data.replace(tok, val)
        with open(p, "wb") as f:
            f.write(data)

    # 2) 运行集（ELF 架构校验）
    for src, rel in RUNTIME.items():
        if not os.path.isfile(src):
            sys.exit("缺少文件: %s" % src)
        if rel.startswith(("bin/", "lib/")):
            m = elf_machine(src)
            if m != EM_AARCH64:
                sys.exit("架构不对: %s machine=%s（要 aarch64 0xB7）" % (src, hex(m) if m else "非ELF"))
        dst = os.path.join(STAGE, rel.replace("/", os.sep))
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copy2(src, dst)

    # 3) ui 整目录
    ui_src = os.path.join(ROOTFS, "app", "ui")
    if not os.path.isdir(ui_src):
        ui_src = os.path.join(ROOTFS, "ui")
    if not os.path.isdir(ui_src):
        sys.exit("缺少 ui 目录")
    ui_dst = os.path.join(STAGE, "ui")
    shutil.copytree(ui_src, ui_dst)
    # 手机面板前端补丁：连通测试弹窗支持选择网关 API Key（幂等，锚点变动会报错防呆）
    subprocess.run([sys.executable, os.path.join(HERE, "scripts", "ci", "patch_mobile_ui.py"),
                    os.path.join(ui_dst, "m", "mobile.js")], check=True)
    ui_files = sum(len(f) for _, _, f in os.walk(ui_dst))

    # 3b) 伴生小组件 App：打进模块 app/，刷入时由 customize.sh 用 pm install 自动安装。
    #     固定签名（android-widget/keystore/ag2a-widget.jks）保证覆盖升级不丢数据。
    widget_dir = os.path.join(HERE, "android-widget")
    # 模块分发 release（不可调试）包；签名由 android-widget/build.gradle.kts 的 companion 固定
    widget_out = os.path.join(widget_dir, "build", "outputs", "apk", "release")
    widget_apks = sorted(
        f for f in os.listdir(widget_out) if f.endswith(".apk")
    ) if os.path.isdir(widget_out) else []
    if not widget_apks:
        sys.exit("缺少 release 伴生 APK：请先在 android-widget/ 运行 gradle assembleRelease（产物在 %s）" % widget_out)
    if len(widget_apks) != 1:
        sys.exit("伴生 APK 不唯一（%s）：请先清理 android-widget/build 后重新 assembleRelease" % ", ".join(widget_apks))
    widget_apk = os.path.join(widget_out, widget_apks[0])
    app_dst = os.path.join(STAGE, "app")
    os.makedirs(app_dst, exist_ok=True)
    shutil.copy2(widget_apk, os.path.join(app_dst, "Agent2API-Widget.apk"))
    # 写 versionCode 供 customize.sh / service.sh 判断是否需要覆盖安装
    with open(os.path.join(widget_dir, "build.gradle.kts"), "r", encoding="utf-8") as f:
        m = re.search(r"versionCode\s*=\s*(\d+)", f.read())
    if not m:
        sys.exit("读不到 android-widget/build.gradle.kts 的 versionCode")
    with open(os.path.join(app_dst, "Agent2API-Widget.version"), "w", encoding="utf-8", newline="\n") as f:
        f.write(m.group(1) + "\n")
    widget_ver = m.group(1)

    # 4) module.prop：换版本号 + 上游版本标注
    #    上游版本**必须**取 CI 传进来的 $UPSTREAM_TAG：从源码里读会一直停在上次手写的那个
    #    （26.10.26_4 之后一直是 beta.4，CI 抓的是 beta.5，列表里就显示成旧的上游版本）。
    mp = os.path.join(STAGE, "module.prop")
    with open(mp, "r", encoding="utf-8") as f:
        raw = f.read()
    up_env = os.environ.get("UPSTREAM_TAG", "").strip()
    if up_env:
        up = "(ag2a %s)" % up_env
    else:
        up = ""
        for ln in raw.splitlines():
            if ln.startswith("version=") and "(ag2a " in ln:
                up = ln[ln.index("(ag2a "):]
    out = []
    for ln in raw.splitlines():
        if ln.startswith("version="):
            out.append(("version=%s %s" % (ver, up)) if up else ("version=%s" % ver))
        elif ln.startswith("versionCode="):
            out.append("versionCode=%d" % version_code(ver))
        else:
            out.append(ln)
    with open(mp, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(out) + "\n")

    # 5) 换行统一 LF（Android 上 CRLF 会让 sh 报错）
    for name in SHELLS + ["customize.sh", "lib.sh", "module.prop"]:
        p = os.path.join(STAGE, name)
        if os.path.isfile(p):
            with open(p, "rb") as f:
                data = f.read().replace(b"\r\n", b"\n")
            with open(p, "wb") as f:
                f.write(data)

    zip_path = os.path.join(PUB, "Agent2API-Magisk-v%s.zip" % ver)
    if os.path.exists(zip_path):
        os.remove(zip_path)

    # 占位符漏替换 = updateJson / WebUI 指向不存在的仓库，直接拦下
    for root, _dirs, files in os.walk(STAGE):
        for fn in files:
            if fn.endswith((".html", ".prop")):
                p = os.path.join(root, fn)
                with open(p, "rb") as f:
                    _d = f.read()
                for _tok, _v in subs:
                    if _tok in _d:
                        sys.exit("占位符 %s 未替换: %s" % (_tok.decode(), p))

    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for root, dirs, files in os.walk(STAGE):
            dirs.sort()
            for fn in sorted(files):
                full = os.path.join(root, fn)
                rel = os.path.relpath(full, STAGE).replace(os.sep, "/")
                zi = zipfile.ZipInfo(rel, date_time=(1980, 1, 1, 0, 0, 0))
                zi.compress_type = zipfile.ZIP_DEFLATED
                mode = 0o755 if (rel in EXEC or rel.startswith("bin/")) else 0o644
                # create_system=3（Unix）必须显式给：Windows 上打出的包默认 host=0(FAT)，
                # 只按 mode 高 16 位 chmod 的解压器能拿到 0755，按 host 判定的解压器会把
                # 整段当 DOS 属性丢掉 ⇒ 全落成 0644。带上 S_IFREG 才是标准的 Unix 条目。
                zi.create_system = 3
                zi.external_attr = ((S_IFREG | mode) & 0xFFFF) << 16
                with open(full, "rb") as f:
                    z.writestr(zi, f.read())

    size = os.path.getsize(zip_path)
    print("产物: %s" % zip_path)
    print("大小: %.2f MB" % (size / 1048576.0))
    print("ui 文件数: %d" % ui_files)
    print("伴生 APK: %s (versionCode %s, %.2f MB)" % (os.path.basename(widget_apk), widget_ver, os.path.getsize(widget_apk) / 1048576.0))
    with zipfile.ZipFile(zip_path) as z:
        names = z.namelist()
        print("条目数: %d" % len(names))
        tops = sorted({n.split("/")[0] for n in names})
        print("顶层: %s" % ", ".join(tops))


if __name__ == "__main__":
    main()
