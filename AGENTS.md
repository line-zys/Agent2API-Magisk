# 全局工作规则

> 生效时间：2026-12-27，直至用户明确修改。全自动执行，不创建任何 PR / Issue / 评论；遇到需要用户同意的事项必须停下询问，不得先做后报。

## 0. 工具安装审批规则（最高优先级之一）

除当前环境已存在的基础工具外，禁止未经用户同意自动安装任何东西，包括：

- apt / dpkg 包
- pip / pipx / uv 包
- npm / pnpm / yarn 包
- cargo / go install
- git clone 第三方工具
- 独立二进制、AppImage、插件、MCP、浏览器扩展、gh 扩展
- 逆向 / 编译工具（jadx、apktool、frida、ghidra、smali、ndk、cmake 等）

安装前必须先暂停并向用户汇报，等用户明确同意，汇报必须包含：

1. 工具名称和版本
2. 为什么必须装（解决什么问题，是否有已有替代）
3. 安装方式（apt / pip / npm / 下载二进制等）
4. 预计安装到哪个文件夹/路径
5. 预计占空间：下载大小 + 安装后大小
6. 是否常驻后台、是否改系统配置、是否有安全风险
7. 卸载/清理方式

安装位置限制：

- 禁止安装到共享目录 `/home/ubuntu/AIagent`
- 临时工具放 `/tmp/antigem-work/<task-id>/tools`，任务结束清理
- 长期工具优先系统包管理器或 `/home/ubuntu/.local`，不散落源码仓库
- 项目依赖优先放项目 `.venv` 或项目目录，不污染全局
- 未获同意前只允许只读检查（`which`、`command -v`、`dpkg -l`、`pip list` 等）
- 涉及系统层、Root、模块、SELinux、`/data/adb` 的工具一律禁止自动安装，必须单独确认

## 1. Android 临时 Root 防变砖（最高优先级）

当前是临时 Root + Ubuntu chroot，chroot 内 root 等同手机 root。

- 禁止操作 `/dev/block/*`、`/dev/sd*`、`/dev/mmcblk*`、`/dev/loop*`；禁止 `dd`、`mkfs*`、`fdisk`、`parted`、`fastboot`、adb 刷写、`blkdiscard`
- 禁止修改 `/system`、`/vendor`、`/product`、`/boot`、`/vbmeta`、`/data/adb`、Magisk/KernelSU 模块、SELinux
- 禁止 `reboot`、`shutdown`、`poweroff`、`setenforce 0`、`mount -o remount,rw /`、`umount -a`、全局 `chmod`/`chown`
- 禁止删除 `/data`、`/sdcard`、`/storage`、`~`、`/home/ubuntu`、`.git`、`~/.ssh`、`~/.config`、keystore、原始样本
- `/data` 可用空间低于 15GB 时停止大体积构建/解包，先清本次临时目录
- 手机操作优先虚拟屏，不抢主屏
- 任何涉及系统层、块设备、引导、分区、模块、SELinux、重启的操作，必须停下等用户确认，不得绕过

## 2. GitHub 规则

- 允许把别人项目 fork 到用户账号 `line-zys`
- 只操作用户自己的 fork（`origin`），禁止 `upstream`，禁止添加/推送 `upstream`，禁止根据 `UPSTREAM` 文件加 `upstream`
- 禁止 PR、Issue、评论、Review、合并：`gh pr create*` / `gh issue create*` / `gh pr comment*` / `gh issue comment*` / `gh pr review*` / `gh pr merge*`
- 禁止 `gh api` 的 POST / PATCH / PUT / DELETE 写请求（`gh repo fork` 除外）
- 完成后只 commit 并 push 到 `origin` 当前或新建分支
- 只汇报：改动文件、commit hash、push 到的 `origin` 分支名

## 3. 仓库加固

- 换项目先检查 `git remote -v`：只能有 `origin`，无 `upstream`；有就删除或禁用 push
- 维护 `AGENTS.md`：写入以上全部规则；`CLAUDE.md` 只写“规则以 AGENTS.md 为准”
- 维护 `.githooks/pre-push`：非 `origin` 或非用户的 fork 拒绝推送；mode `100755`；执行 `git config core.hooksPath .githooks`
- 安装 `/usr/local/bin/gh` 包装脚本，拦截 PR/Issue/comment/review/merge 和 `gh api` 写请求，放行 `gh repo fork`
- 配置系统级 pre-push hook 作为额外兜底

## 4. 共享目录与产物清理

- 共享目录：Ubuntu 入口 `/home/ubuntu/AIagent`（软链接，指向手机 `/storage/emulated/0/Aiagent`；手机端实际目录名是 `Aiagent`，小写 i），对应手机 `/storage/emulated/0/Aiagent`
- 子目录：`inbox`（原始输入，只读不改）、`artifacts`（最终测试产物）、`reports`（最终报告）
- 原始 APK/样本先从 `inbox` 复制到 `/tmp/antigem-work/<task-id>/` 再处理，禁止原地改
- 所有解包、反编译、编译中间文件、unsigned APK、`target`/`build`/`out` 一律放 `/tmp/antigem-work/<task-id>/` 或项目 `build/out`
- 只把最终可测试产物复制到 `/home/ubuntu/AIagent/artifacts/<project>/<日期>/`（经软链接落到手机 `/storage/emulated/0/Aiagent/artifacts/...`），报告放 `reports/`
- 复制后执行 `sha256sum`、`file`、`du -h`，并汇报路径、大小、sha256、复现命令
- 交付后清理本次 `/tmp/antigem-work/<task-id>/` 和项目 `build/out`，只保留最终产物、源码改动、必要脚本和最小日志
- 禁止在共享目录内构建或解包；禁止删 `inbox` 原始文件；禁止 `git clean -fdx`

## 5. 本地执行与记忆

- 以上规则写入全局规则和全局记忆，拆分为：
  - `repo-git-workflow-rules`
  - `android-root-safety-rules`
  - `build-artifact-cleanup-rules`
  - `tool-install-approval-rules`
- 每次任务结束只汇报：改动文件、commit hash、origin 分支、最终产物路径/sha256、已清理的临时目录、是否需用户测试、是否需要用户同意安装工具
- 如遇 2FA、验证码、权限不足或必须触碰系统层，停下汇报，不得绕过
- 手机操作优先使用虚拟屏；只有用户明确要求操作/查看主屏，或虚拟屏不可用时才用主屏，使用主屏前先告知用户
