# Agent2API-Magisk

在 Android（arm64）上把 [Agent2API](https://github.com/aimod-cc/agent2api) 跑成开机自启的 Magisk 模块。
不 chroot、不做 Debian rootfs：二进制只依赖 glibc 的 4 个 .so，用模块自带的 loader 直跑。

- 适用 APatch / Magisk / KernelSU
- 仓库名沿用社区习惯：上游名 + `-Magisk`（同 `OpenList-Magisk`、`box_for_magisk`）

> **上游与致谢**：服务本体、panel UI、官方插件全部来自
> [aimod-cc/agent2api](https://github.com/aimod-cc/agent2api)（**MIT**，镜像 `aimodcc/agent2api`）。
> 本项目只做「把它装进 Android」这层壳——挂载逻辑、启动/看门狗、插件解释器修复、WebUI 入口页、打包与 CI。
> Release 里的运行体由 CI 原样取自上游（优先用上游 Release 资产并校验其 `.sha256`，没有资产才从官方镜像 `aimodcc/agent2api` 抽），未改二进制。详见 [THIRD-PARTY.md](THIRD-PARTY.md)。

## 安装

1. 从 [Releases](../../releases) 下最上面那个 zip（**预发/正式跟随上游**：上游还是 beta 时我们发 Pre-release，上游转正就是正式版；不想分辨就按时间倒序取第一行），在管理器里刷入；
2. 按音量键答（音量下＝下一项，音量上＝确认）——端口（3065 ↔ 52018，首项是当前值）、自动更新（开/关，首次默认开）；
   **5 秒内一个键都不按＝全部取默认值，后面的问题一个都不问**（升级安装就是配置一个字都不动，等于免配置）；
   想改就在这 5 秒内按，之后的每一题都会一直等你按，不会自己跳过；
   已装过的机器会**先多问一题**「是否重新设置」，音量上直接确认＝同样一个字都不动；
3. **首次安装要重启手机**：刷 zip 只解到 `modules_update/`，模块目录要重启才整体替换，安装器会提示「首次安装，重启设备后自动运行」。
   只有升级安装（模块已在）才不用重启：`customize.sh` 会把 `bin/`+`ui/` 同步到 `/data/adb/ag2a/rt/`，再用新脚本停旧起新；
4. 重启后打开 `http://127.0.0.1:<第 2 步选的端口>/`（默认 3065）自己建管理员（密码 ≥8 位，不预设默认账号）。
5. **伴生小组件 App 随模块自动安装**：模块 zip 内含 `app/Agent2API-Widget.apk`，刷入时 `customize.sh` 会执行 `pm install -r`（已是最新 versionCode 则跳过）；若刷入环境没有 `pm` 或安装失败，会写 `.widget_install_pending`，开机后由 `service.sh` 等系统启动完成自动补装。模块内打包 release（不可调试）APK，用**私有密钥**固定签名（密钥不入库，CI 从 GitHub Actions secret 解码到 runner 临时目录），模块升级可覆盖安装并保留 App 配置与桌面小组件绑定；若本机已安装的旧版 App 使用不同签名，会提示先卸载旧版，卸载后 `.widget_install_blocked` 自动失效、下次开机即补装。卸载模块默认**一并卸载**小组件 App（它保存着面板令牌与网关 API Key）；想保留就先 `touch /data/adb/ag2a/keep`，数据目录与 App 会一起留下。

   **液态玻璃的「真壁纸模糊」需要一次授权**：应用入口页 → 外观风格卡底部「启用壁纸模糊」。Android 13+ 授「照片和视频」、12 及以下授「存储」，仅用于读取当前壁纸做模糊，不访问相册内容。未授权时自动回退为「高覆盖磨砂 + 中性底色」，功能不受影响，只是没有壁纸模糊与自适应取色。若系统直接拒掉弹窗，按钮会变成「去系统设置授权」。

   > **从 v0.7.1 及更早版本升级需先卸载旧小组件**：旧版用的是公开提交在仓库里的 debug 签名（口令 `android`），任何人都能构造同签名 APK 覆盖安装并读取其中的凭据，因此 v0.7.2 起换成私有密钥。请在系统设置里卸载「Agent2API Widget」后再刷入本模块，然后在小组件配置页重新登录一次。

   自行构建需要四个环境变量：`AG2A_WIDGET_KEYSTORE_FILE`、`AG2A_WIDGET_KEYSTORE_PASSWORD`、`AG2A_WIDGET_KEY_ALIAS`、`AG2A_WIDGET_KEY_PASSWORD`。缺失时 `assembleDebug` 回退默认调试签名，`assembleRelease` 直接失败（不出签名不可信的分发包）。

## 管理器里的三个按钮

| 按钮 | 来源 | 行为 |
|---|---|---|
| **打开** | `webroot/index.html` | 集成面板：端口、进程状态、模块版本/运行体、有无新版、**run.log 尾部**；按钮＝打开面板 / **重启进程** / **停止进程** / 用浏览器打开 / 打开 GitHub 更新地址 |
| **执行** | `action.sh` | 重启网关进程，并推一条系统通知报结果 |
| **卸载** | 管理器自带 | 走 `uninstall.sh`，只删自己那三个写死路径 |

- 「打开」依赖管理器的模块 WebUI：APatch（≥10568）、KernelSU 及各分支原生支持；Magisk 上游没有 WebView，装 KsuWebUI 或 MMRL 才会出现。没有也不影响，`sh action.sh open` 用系统浏览器打开。
- 面板里的「更新」一栏读的是仓库的 `update.json`（跟管理器自己弹的更新提示同一个数据源）；网络不通就只显示「查不到」，点下面的按钮自己看。
- 起不来先看「打开」页最下面的**日志**块（`/data/adb/ag2a/run.log` 尾部，已滤掉看门狗的「重拉中」）：网关自己的报错都在那儿。
- 这两个按钮的行为由模块目录里的脚本决定，**刷完要重启一次**才换成新版（网关服务本身不受影响）。
- 点「执行」成功后管理器会自己退回模块列表（APatch `ExecuteAPMActionScreen` 的 `popBackStack()`）。结果看通知，或看模块说明行：`运行中 · IP:端口 · 23:25 启动 ｜ 执行=重启进程`。

## 管理器里的更新提示

`module.prop` 里有一行 `updateJson=`，指向仓库根目录的 `update.json`（走 **GitHub Pages** 直链，管理器 1~2 秒能拉到）：

```
updateJson=https://huxc573.github.io/Agent2API-Magisk/update.json
```

```json
{ "version": "26.10.30_5", "versionCode": 26103005,
  "zipUrl": "https://gh-proxy.com/https://github.com/…/releases/download/v26.10.30_5/…zip",
  "changelog": "https://huxc573.github.io/Agent2API-Magisk/changelog.txt" }
```

Magisk / KernelSU / APatch 都会读这行，拿 `update.json` 的 `versionCode` 和本机的比，**大于本机就在模块列表里显示「更新」**，点一下直接下 `zipUrl` 刷入。每次 CI 出包后按打好的 zip 自动重写这个文件并提交，所以它永远指向最新那个包——所以不管发的是 Pre-release 还是正式版，管理器更新都一样能用（它不看 Release 的「Latest」，只看这个 JSON）。

- `zipUrl` 走 `gh-proxy.com` 镜像（国内直连 `github.com/…/releases/download/…` 超时）。镜像不可用时，直接到 [Releases](../../releases) 手动下载刷入。
- 装的是**没有 `updateJson` 的旧版**时，需手动刷一次本版，之后才会出现更新提示。
- 维护相关（`updateJson` / `changelog` 为什么走 Pages、`changelog.txt` 怎么生成）写在与改仓库的人有关的文件里，见 `scripts/ci/notes.sh` 顶部注释与 `.github/workflows/build.yml` 的同段注释。

## 常用命令

```sh
M=/data/adb/modules/ag2a
su -c "sh $M/check.sh"              # 自检：文件 / 依赖 / 端口 / 进程 / 面板探活
su -c "sh $M/action.sh config"      # 改端口、管理员、更新钟点（会重启网关）
su -c "sh $M/action.sh open"        # 系统浏览器打开面板
su -c "sh $M/action.sh reset"       # 清账号库，回到「创建账号」页
su -c "sh $M/action.sh fixplugins"  # 查插件 spawn hook 状态（见下）
su -c "sh $M/service.sh stop|start|restart"
su -c "sh $M/rt.sh status"          # rt/ 与模块目录各是哪个版本
su -c "tail -50 /data/adb/ag2a/run.log"
```

卸载会清干净，但只碰 `/data/adb/modules/ag2a`、`/data/adb/modules_update/ag2a`、`/data/adb/ag2a` 三个逐字写死的路径（`uninstall.sh` 的 `safe_rm` 白名单）；同时按固定包名 `pm uninstall` 伴生小组件 App（带 60 秒超时，并以 `pm path` 核实结果，不会失败也报成功）。存在 `/data/adb/ag2a/keep` 时数据目录与 App 都保留。环境里没有 `pm` 时会提示手动卸载。
想重装保留账号：卸载前 `touch /data/adb/ag2a/keep`。

## 为什么升级不用重启手机

`/data/adb/modules/ag2a` 由管理器管，刷 zip 只解到 `modules_update/`，**重启才整体替换**——运行体放那儿，
跑着的自然还是旧二进制。所以会变的部分搬到数据目录：

| 位置 | 内容 |
|---|---|
| `/data/adb/ag2a/rt/bin/`、`rt/ui/` | 二进制 + 面板前端（权威位置） |
| `模块目录/bin/`、`ui/` | 同份副本：首次安装的来源 + rt 缺失时的回退 |
| `模块目录/lib/`、`etc/`、`zoneinfo/` | glibc 四件套 + 根证书 + 时区，上游从不换 |

`rt.sh sync` 用 `cp → .new → mv` 原子替换，全部到位后**最后**写 `rt/.rtver` 当提交点；断电半份的话，
下次启动发现「rt 比模块旧或缺戳」就整份重同步。代价：多占约 22 MB。

## 插件（提供商增强 / 网页提供商）

插件是上游单独发布的包，面板自己下载、验签、解压到 `/data/adb/ag2a/plugins/<id>/<版本>/bin/` 后 **exec 直接拉起**。
它们同样是 glibc 二进制，ELF 解释器写死 `/lib/ld-linux-aarch64.so.1`——Android 根目录没有 `/lib`，
`execve` 返回 ENOENT，面板日志就是 `启动插件进程失败（…）: No such file or directory (os error 2)`（文件其实在）。

**不改插件，改网关的 spawn。** 网关本来就是我们用 loader 拉起来的，启动时给它多带一个参数：

```
ld-linux-aarch64.so.1 --library-path <模块lib> --preload <模块lib>/libspawnhook.so agent2api-server
```

`libspawnhook.so` 拦下 `posix_spawnp` / `posix_spawn` / `execve` / `execvp`：
发现目标 ELF 的解释器是 `/lib/ld-linux-aarch64.so.1` 且该路径不存在，就改用模块自带的 loader 拉起同一个文件。

好处是**插件文件一个字节都不动**——官方签名完好，面板里「下载并安装」和自动升级照常成功，
装完立刻就能跑，不需要重启、不需要手动修、也没有任何时间窗口要抢。
`/system/bin/*` 这类 bionic 程序（解释器是 `/system/bin/linker64`）不匹配，完全不碰。

排障：`touch /data/adb/ag2a/spawnhook.off` 即完全旁路；启动前会用 `--list` 自检，库加载不了就不带这个参数，
不会因为一个 hook 把网关拖死。`action.sh fixplugins` 可查当前状态。

## 进程模型

```
service.sh start ──setsid──> watchdog.sh ──fork──> service.sh run ──exec──> agent2api-server
                                   └── wait（阻塞，零 CPU） ──────────────┘
```

网关是看门狗的直接子进程，`wait` 等它：活着 0 tick，一死立刻重拉。存活 <60 秒算异常，退避 1/2/5/10/30/60 秒。
⛔ 不用 `sleep+pgrep` 轮询，也不用 `setsid` 起网关（脱离父子关系会让 `wait` 立即返回，变成每秒重启）。

## 自动更新

**默认开启**（首次安装 86400＝每天 04:00 查一次；2026-11-21 在 OP12 上实测 `api.github.com` 直连 200 / 1.2 秒，
`gh-proxy.com` 镜像也通，所以不再默认关着）。开启后：按通道挑 tag → 逐条比版本（防降级）
→ 取官方 `digest` 校 sha256 → 多源下载 → 验 aarch64 → 只写 `rt/bin`、`rt/ui` → 重启网关。

```sh
su -c "sh $M/action.sh auto on|off|status"      # 开关 / 状态（status 会显示定时器 pid）
su -c "sh $M/action.sh auto 03:30"             # 换钟点
su -c "sh $M/action.sh auto channel beta|stable"
su -c "sh $M/updater.sh now"                   # 立刻查一次
```

- 不用 `/releases/latest`：上游正式版最高只到 **v3.0.8**（其后全是 beta），latest 永远返回它 ⇒ 按 tag 列表挑。
- 资产下载走多源：`gh-proxy.com → ghproxy.net → ghfast.top → GitHub 直连`，每个源都用 API 给的 digest 校验。
- 定时器是「睡到点才醒」的进程，不是轮询；关掉时它根本不启动。
- `auto on` 会**当场把定时器拉起来**（关闭状态下它本来不存在），不用等重启手机。

## 已知取舍

- 多占约 22 MB（rt 副本）。
- 仅 arm64；glibc 需求不能超过模块自带的 2.36。
- 面板自带的「软件更新」默认关（`AGENT2API_SELF_UPDATE=0`），避免和模块更新互相覆盖。

## 开发

| 路径 | 说明 |
|---|---|
| `src/` | 脚本壳（`module.prop`、`*.sh`、`webroot/`） |
| `rootfs/` | 运行体，**不入库**，由 `scripts/ci/rootfs.sh` 抽取（先试上游 Release 资产，缺了才走镜像） |
| `build_module.py` | 组装 zip：注入仓库地址、映射目录、校验 ELF 必须 aarch64、统一 LF、脚本 0755 |
| `update.json` | 管理器更新源（CI 每次出包后重写并提交） |
| `.github/workflows/build.yml` | 每小时查上游（cron `30 * * * *`），有新版就出包；发正式版还是 Pre-release 跟随上游那个 release 的 pre 标记 |

上游一发版，下一轮定时就会出包；想立刻出包不用等，在 Actions 里手动跑 `build`（勾 `force` 可强制出）。

版本号是日期制 `YY.MM.DD_序号`，`versionCode = YYMMDD*100 + 序号`：

```bash
cd android-widget && gradle assembleRelease && cd ..
python build_module.py 26.10.26_1     # → publish/Agent2API-Magisk-v26.10.26_1.zip（含伴生 App）
scripts/ci/rootfs.sh 3.3.0-beta.4     # 本地抽运行体（需要 docker + gh 登录）
```

## 许可

本仓库 **MIT**；随包分发的上游二进制（MIT）、glibc/libgcc（LGPL/GPL+异常）、CA 证书（MPL-2.0）、tzdata 见 [THIRD-PARTY.md](THIRD-PARTY.md)。
