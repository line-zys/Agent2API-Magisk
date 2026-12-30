# Agent2API-Magisk 变更记录

产物：`publish/Agent2API-Magisk-vX.Y.Z.zip`
上游二进制版本记在 `module.prop` 的 `version=… (ag2a <版本>)`。

---

---

## CI：适配上游 3.7.9——面板补丁改为「上游已原生支持则跳过」

- 上游 3.7.9 自己实现了「在线模型连通测试可选 API Key」：Key 选择器、记忆上次选择、按提供商/模型优先默认、无权提示与发送前校验、发送时显式传 Key、401 不再无条件跳 Key 页，还多了指纹检测与图片/语音等协议。我们的补丁成了多余，且压缩变量名与函数签名全变，`models/test helper` 锚点匹配 0 次 → 每小时轮询构建连续失败。
- `patch_mobile_ui.py` 新增 `upstream_has_native_key_picker()`：**正向证明**上游具备三项能力（helper 透传 apiKey / 401 带 apiKey 判定 / 弹窗显式传所选 Key）才跳过。⛔ 不是「锚点找不到就跳过」——那会静默产出没补丁的坏包；证明不了仍走原来的严格锚点流程，失配照样报错。
- 实测：3.7.9 判定为原生支持、文件零改动；3.7.8 仍正常打补丁并写入标记。3.7.8 及更早的运行体（钉版回退）不受影响。

## 伴生小组件 v0.8.5：第三轮审查全修（互斥锁 / 壁纸回退 / 布局预算 / 低版本圆角）

- **更新锁不再可能两条路径混用**：`command -v flock` 依赖 PATH，daemon 与 `updater.sh now` 的 PATH 不同会各走一套锁，互斥彻底失效；改为只认 `/system/bin/flock`、`/system/xbin/flock`、busybox 三个固定来源。flock 路径不再删除文件锁（删它等于破坏另一条路径的互斥），锁文件不可写时放弃本轮而不是降级。
- **空 pid 不再被当成残留锁**：另一进程刚建好锁、pid 还没落盘时，旧逻辑「空==空」判相等就删。现在空 pid 必须证明文件已超过 10 分钟才允许清理，证明不了就跳过本轮。20 并发 × 5 轮 + 四类残留场景实测通过。
- **壁纸失败不再永久拉黑**：`failed` 改为带 60 秒 TTL 的时间戳表，上限在写入时生效（原来清理写在 `compute()` 里，持续失败根本进不去，是死逻辑）；授权状态翻转时自动清缓存，用户去系统设置里授权也能立刻生效。
- **4×4 面板不再高估内部尺寸**：`panelH` 的兜底值从 76dp 降到 48dp（低于任何真实 FULL 尺寸下的可用高度），不再出现「按 76dp 排版、实际只拿到 70dp」导致环图/模型行被裁。统计条等原有内容一律保留。折线趋势不再与热力图互斥，塞得下就一起显示。2512 组尺寸×数据组合的高度预算核算：无高估、无溢出。
- **API 26–30 的四角直角修掉**：Glance 1.1 在 31 以下对 `cornerRadius` 只打日志不裁切，纯色染色层是直角矩形、颗粒 bitmap 也是直角铺满，删掉光学边缘后就露馅。老设备改用圆角位图染色 + 无颗粒雾面（`liquid_glass_frost.xml`），31+ 仍走原生 outline 裁切保持锐利。
- **透明度下调后的可读性兜底**：深色次要/三级文字提亮到 `#D6D6DE` / `#B2B2BC`，浅色压深到 `#42424A` / `#6A6A74`；内容卡片局部覆盖率上调；雾面层新增底部渐变（深色压暗 / 浅色提亮），底栏文字有稳定的底。注意桌面液态路径不走 `WidgetBackdropRenderer`，只改调色板里的 scrim 到不了桌面，必须落在 drawable 上。整体透明感不变。
- **兜底扫描进同一事务**：`configured` / `active` 改在 `edit` 快照内计算，不再先读后写用过期快照；顺带省掉 2 次 DataStore 读和一次可能的额外写入。
- 杂项：壁纸 id 加 2 秒缓存（composition 不再每次重组发 Binder IPC）；重绘失败打日志不再静默；诊断结果 60 秒保鲜 + 点击 3 秒节流；授权成功后重置「已问过」标志，系统日后撤销权限还能再弹窗；需登录区间点刷新现在会显示转圈；删除死代码 `writeMonthDays` 与 `DistributionPanel` 的 `flex` 死参数。

## 伴生小组件 v0.8.4：透明磨砂玻璃，去掉边框，大组件不再留白

- **整套光学边缘去掉**：外暗线 / 内折射亮线 / 顶部镜面带 / 左侧掠光 / 底部厚度暗边全部移除（`liquid_glass_edge.xml` 与配套颜色一并删除）。在壁纸上那一圈更像贴纸描边而不是玻璃厚度。应用内预览卡同步去掉，保证预览 ≈ 桌面实物。
- **背景改成透明磨砂**：深色玻璃覆盖率由「有模糊 16–36% / 无模糊 40–95%」下调到「10–26% / 34–64%」；乳白雾面日间 18/12/8% → 14/9/6%、夜间 28/20/14% → 16/11/7%。壁纸的颜色能直接透上来，不再是一坨灰板。浅色模式同步下调一档，但保留足够亮度托住近黑文字。
- **4×4 底部大片空白修掉**：分布面板的高度不再用绝对预算写死，改吃 `weight` —— 宿主给多少高度就吃多少，底栏永远在最下面，不会再被挤出去。环图上限 132dp → 150dp。
- **热力图更容易出现**：最小高度 57dp → 44dp，分布面板保底 88dp → 76dp，中等高度的 4×4 也能显示当月热力图；没有月度数据时仍回退近 14 天折线。

## 伴生小组件 v0.8.3：液态玻璃自审修复（两轮）

第一轮（P0–P3）：

- **壁纸磨砂此前完全没生效**：Manifest 只声明了 `INTERNET`，对未声明的权限调 `requestPermissions` 会直接返回拒绝且不弹窗，`WallpaperManager.getDrawable` 永远 `SecurityException`。补 `READ_MEDIA_IMAGES` 与 `READ_EXTERNAL_STORAGE`（maxSdk 32）。
- **底图缓存改存像素而非 Bitmap**：Bitmap 交给 RemoteViews 后宿主可能回收，复用同一实例会 "trying to use a recycled bitmap" 崩溃。现在缓存 `IntArray`，每次新建 Bitmap。
- **composition 不再阻塞**：`render()` 只在缓存命中时同步返回，未命中异步算完再请求重绘；Activity / 诊断改走 `Dispatchers.IO` 的 `probe()`，不再在主线程解码壁纸 + 三趟模糊。
- 更新互斥锁改原子创建，消除「判残留 → 删锁 → 重抢」的 TOCTOU；新增过期加载态兜底扫描（95 秒），Worker 被系统杀掉不再永久转圈。
- 区间数据与月热力图一次 `edit` 落盘，不再出现「新区间数字 + 旧热力图」的中间态；4×4 无月度数据时恢复折线趋势，不因引入热力图静默删掉原有功能。
- 卸载伴生 App 加 60 秒超时并以 `pm path` 核实结果；签名守卫改挂 `packageRelease`，不再先产出未签名 APK 再失败。

第二轮（复核第一轮改动时新发现）：

- **兜底扫描会把组件打成一屏 0**：只清 `loading` 会让从未成功过的区间掉进正常面板。现在这类区间落一条「刷新超时，点按组件重试」，并覆盖「已配置但该区间从无缓存」的永久转圈路径。
- **抢锁仍可能误删活锁**：删残留前复核 pid 未变、抢到后回读确认锁里是自己；有 `flock` 时优先用内核锁（进程死了自动释放，压根没有残留锁）。20 并发实测两条路径都只有 1 个持有者、无残留。
- 壁纸主色的 id 与颜色改为一次发布，避免读到新 id 配旧颜色；重绘通知按 key 节流 5 秒，硬性掐断缓存抖动引起的重绘风暴；`invalidate()` 不再清 in-flight，避免误删新一代同名 key。
- 探测结果只报布尔值不回 Bitmap（三个调用方都只判空，原来每次白分配 280KB）；应用入口页诊断加互斥，`onResume` 与授权回调不再并发打两次 `/api/panel/status`。
- 卸载时整包卸载失败才退到 `--user 0`；CI 的 ELF 校验补 `PN_XNUM` 与 section 头边界检查。

## 伴生小组件 v0.8.2：液态玻璃重做（真壁纸模糊 + 光学边缘 + 磨砂）

- 新增 `WallpaperGlass`：取壁纸位图 → 中心裁切降采样 → 三趟盒式模糊 → 提饱和 → 圆角输出，按壁纸 ID 缓存。RemoteViews 没有 backdrop blur，只能自绘；拿不到壁纸时回退。
- 新增 `liquid_glass_edge.xml`：外暗线 / 内折射亮线（左上强右下弱）/ 顶部镜面衰减带 / 左侧掠光 / 底部厚度暗边 + 两层边缘散射光晕，全原生 shape 保证锐利。
- 玻璃底色由壁纸主色在 HSV 里整形推导（保色相、提饱和、压明度），不再写死灰色。
- 无壁纸权限时覆盖率提到 95%（原来拉满 100% 实际只有 76%，锐利壁纸直接穿上来）；重做 96×96 细颗粒磨砂。
- 4×4 用当月热力图取代折线趋势并吸收多余高度，消除大片留白；内容区去嵌套，选中胶囊改半透明白 + 亮边。
- 应用入口页新增设备自诊断（前台直连 / 壁纸模糊状态 / 壁纸主色）与壁纸授权入口。

## 代码审查修复：小组件加载态、自动更新互斥锁与签名迁移

- **小组件「同步中/转圈」终于会出现**：`WidgetState` 的 JSON 序列化一直漏掉 `loading` 字段，写进 DataStore 的乐观加载态读回来恒为 false，v0.5 起主打的「点一下立刻转圈」实际只在某区间从未缓存过时生效。现在补上 `loading` 并新增 `loadingAt`，超过 90 秒的加载态自动失效，Worker 被系统杀掉也不会永久转圈。
- **修自动更新互斥锁完全失效**：原判据是「锁目录存不存在」而不是「我有没有抢到锁」，锁被别人持有时同样为真；加上退出时用 `rmdir` 删含 `pid` 文件的目录必然失败，锁永久残留。`updater.sh now` 与 daemon 的 tick 会同时读写同一组固定临时文件。现在以 `mkdir` 成功与否为唯一判据，持有者按 pid + cmdline 双重校验，退出先删 pid 再 rmdir；rc=3 不再记 1 小时重试。
- **伴生 App 换成私有签名（v0.7.2 / versionCode 9）**：旧版把 debug keystore（口令 `android`）提交进仓库，任何人都能构造同签名 APK 覆盖安装、读取其中的面板 refreshToken 与网关 API Key。密钥改为只从 GitHub Actions secret 解码到 runner 临时目录，仓库不再内置；release 缺密钥直接构建失败。**升级前请先卸载旧的「Agent2API Widget」**，卸载后阻塞标记自动失效、下次开机补装。
- 修 ALTCHA 求解阻塞主线程：最多 500 万次 SHA-256 的纯 CPU 循环原本跑在 `lifecycleScope`（主线程）上，面板开启验证码时登录必 ANR，现在切到 `Dispatchers.Default`。
- 修切换统计区间会串数据：目标区间无缓存时原本借用当前区间的数字并按**目标**区间落盘，刷新失败就永久留下「本月标签 + 今天数字」。现在只在目标区间自身状态上置加载态。
- 修设了密码却一直停在「创建账号」页：用户名/密码直接拼进 JSON 未转义，含 `"` 或 `\` 的密码会生成非法 JSON 被服务端拒绝；同时 `Content-Length` 改用字节数（原来数字符，中文密码会截断请求体）。
- 修自动更新钟点兜底偏 8 小时：`date -d` 不可用时的纯算术分支按 UTC 零点对齐，实测把 04:00 算成 12:00。现在用 `date +%z` 求本地偏移后对齐本地零点。
- 修 dnsstub 重启后大应答解析失败：TCP 监听没设 `SO_REUSEADDR`，上一轮的 TIME_WAIT 会让 bind 失败并静默降级成 UDP-only，客户端收到 TC=1 改走 TCP 就无人应答。UDP 仍不设（避免两个实例同绑）。
- 会话令牌改为一次落盘（access/refresh/过期时刻），避免进程中途被杀留下半截会话；卸载模块时一并 `pm uninstall` 伴生 App。
- 杂项：`ag2a_resolv_env` 不再恒返回成功（失败分支原本是死代码）；`ag2a_port_listen` 先挑可读的 `/proc/net/*` 表再交给 awk（无 IPv6 内核上原本整体失败误报「没监听」）；说明行未运行时不再显示 `未运行 · :3065`；CI 的 ELF 防呆真正校验 dnsstub 是静态链接；去掉 `dnsstub.c` 的 UTF-8 BOM。

## 伴生小组件 App v0.7.1 与模块自动安装修复

- 模块 zip 内置伴生小组件 release APK（versionCode 8 / v0.7.1），刷入时 `customize.sh` 自动 `pm install -r --user 0`；瞬时失败/超时写标记由 `service.sh` 开机用 `setsid` + 锁文件补装一次；签名不一致时提示先卸载旧版并停止无限重试，不再每次开机刷日志。
- 小组件修复：移除 30 天区间后的 `"30"` 旧配置迁移到「本月」并清理 `state_30`；月度热力图改为全局独立缓存（不随区间不一致）、显式 `Locale.US`、跨月无数据时隐藏；`<4%` 剩余始终归入「其他」不再放大第一名占比；DataStore 读取异常降级；外观保存改用应用级队列避免退出丢设置；预览卡缓存底板与复用 Paint 减少拖动卡顿；配置页区间切换串行化合并。
- CI：`build.yml` 支持 push 到 main 自动出模块包，内容指纹纳入 `android-widget/`，模块构建改为 `assembleRelease`。

## 手机面板连通测试支持选择 API Key

- 修「在线模型连通测试」无法选择 API Key、报「所选 API Key 已失效、停用或不可用，请重新选择一把启用的 Key」：手机面板测试弹窗原本没有 Key 选择器，请求还会自动带上本地缓存的旧 `x-api-key`，Key 一旦更换/停用就会失败并触发全局跳走。现在弹窗内新增「API Key」选择行（读取所有已启用 Key，适配当前提供商/模型的优先默认选中，支持底部弹窗随时换 Key、刷新列表、记忆上次选择，所选 Key 失效自动回退），测试请求显式携带所选 Key 的密钥并通过 `x-api-key` 发送（不覆盖面板登录令牌），测试接口报错只显示在测试结果卡内、不再跳走。

## 26.11.28_5（当前）

- 模块说明行直接显示运行体版本（如 3.6.1-beta.1）：自动更新只换运行体、不改模块版本号，之前列表里看不出已经升到哪个上游版本。

## 26.11.28_4

- 修说明行和日志的时间差 8 小时：shell 里的 date 不认「TZ 直接给文件路径」这种写法，会退回 UTC。现在改成按地区名设置，没有系统 tzdata 就退回 CST-8。

## 26.11.28_3

- 修自动更新下载必然失败：取版本信息时把日志一起当成了返回值，拼出来的下载地址里带着时间戳和中文，curl 每个源都不到一秒就报错——夜里那次「三个源全挂」不是断网。现在日志改走 stderr，返回值只取最后一行。
- 下载期间另外持有唤醒锁、瞬时失败自动重试 3 次（上一版加的），夜里网络真抖一下也不用白等一天。

## 26.11.24_7

- **DNS 那套补齐了两条会「命中率很低但一定复发」的坑**：① `dnsstub` 原来只监听 UDP，而客户端（插件用的就是 glibc）收到 `TC=1` 后一定会改走 **TCP** 重问 127.0.0.1:53 —— 那里没人应答，于是长 TXT / 长 CNAME 链的域名解析直接失败，报错和原来的 `dns error` 一模一样，看着像没修好。现在补了 TCP 监听（TCP 不做 512 字节截断）。② 转发查询原来原样透传，客户端不带 EDNS0 时上游只肯回 512 字节；现在统一给上游注入 EDNS0(bufsize=1232)，再由我们按客户端能力决定「截断让它走 TCP」还是给完整应答。同时把串行阻塞改成每查询一线程（上限 32），上游丢包不再把整个 53 的应答拖到排队丢包；应答必须源地址正确 + 事务 ID 相同 + QR=1 才收（本机任意进程投毒进缓存的洞堵上）；超长报文用 `MSG_TRUNC` 识别后丢弃；缓存改成「原文 memcmp + 单调钟过期 + 命中递减 TTL」，`rcode!=0` 只缓存 1 秒。
- `lib.sh` 的 `ag2a_dns_listen` 以前只读 `/proc/net/tcp{,6}`，而 dnsstub 是 UDP（状态 07 不是 TCP 的 0A）⇒ 永远判「53 没在听」：`dnsd` 的「端口被占就让位」完全失效、会 1/2/5/10/30/60 秒无限重拉刷日志，`check.sh` 也一直误报「网关外连将全部 DNS 失败」。现在 TCP/UDP（含 IPv6）一起判，按 FILENAME 区分而不是数文件序号（没有 IPv6 时 `/proc/net/tcp6` 打不开，序号会错位）。
- `updateJson` 那条链原来是**死的**：`https://line-zys.github.io/Agent2API-Magisk/update.json` 返回 404 —— 仓库 Pages 从来没开过，管理器永远收不到版本信息，模块列表里的「更新」按钮也就永远不出现。已在仓库设置里开启 Pages（源 = `main` 根目录）并验证 `update.json` / `changelog.txt` 可访问；`build_module.py` 另外加了防呆：`AG2A_SELF_REPO` 不含 `/` 时直接报错（以前会打出 `updateJson=https:///update.json` 还照样通过占位符检查）。
- 自动更新不再「静默降级到无校验」：`fetch()` 以前丢掉下载器退出码、只看文件非空，被 `--max-time` 掐断的半截 JSON 也会被当成成功（解析出空 tag / 空 digest）；`fetch_asset()` 拿不到官方 digest 时以前会**直接接受第一个源**，而默认第一个源是第三方公共反代 —— 这两条叠起来就是一条能装进任意二进制的路。现在：下载器非 0 一律删文件报失败；digest 缺失直接拒绝安装（确要强装得显式开 `AG2A_UPDATE_ALLOW_UNVERIFIED=1`）。
- 自动更新的状态机修了三处「说了却做不到」：ui 替换失败时以前会照样写版本戳，于是下次判定「已是最新」再也不会修，只能重刷 zip（现在失败即回滚二进制、不写戳）；`service.sh restart` 的退出码以前被丢弃，端口被占也报「已重启」；`tick` 以前成功失败都记「今天查过了」，04:00 断网一次就停 24 小时，改钟点当天也不跑（现在失败只记一次尝试，1 小时后允许重试）。另外 `date -d` 不被支持时不再退化成 `now+60`（那会让 daemon 变回 60 秒一轮联网），改用纯算术兜底；TZ 指向不存在的 tzfile 时不再导出（否则 04:00 实际变成 12:00）。
- `refresh.sh` 写 `module.prop` 加锁：刷新点有六处会重叠，而临时文件名写死成 `module.prop.tmp`，两路同时截断就能把半截内容 `mv` 成真文件 —— 丢掉 `id=`/`versionCode=` 管理器会判模块无效。现在锁目录 + `$$` 后缀 + 留 `.bak`，并且 `grep` 单独判失败（以前 `{ grep; printf; } > tmp` 的组退出码取 printf，grep 失败也当成功，会把 `module.prop` 写成只剩一行 description）。
- `uninstall.sh` 不再依赖 `pkill` 存在，且清单补上 `watchdog.sh` 与 `bin/dnsstub`：以前 pkill 缺失时一个进程都杀不掉，删完目录还留着孤儿看门狗（每 60 秒去拉已删除的脚本）和 dnsstub（继续占着 127.0.0.1:53，让新装的 dnsd「让位退出」）。`remove`/`disable` 标记也改成「删不掉才写」。
- `spawnhook` 修了 `argc==0` 时的一个堆外写（`calloc(argc+4)` 之后还要写 NULL，正好越界 8 字节，网关是常驻多线程进程，会在之后某次 malloc/free 时 abort）；`execve` 劫持失败不再用原路径的 ENOENT 覆盖 loader 的真实错误（排障时那条 `No such file or directory` 会把人指向插件文件，真因被彻底掩盖）；`execvp` 自己按 PATH 搜索（以前直接转 `execve`，PATH 搜索整段丢失）；real 函数指针改在 constructor 里预先解析（多线程下惰性初始化存在数据竞争）。二进制由 CI 从 `src/spawnhook/spawnhook.c` 现编，不再用仓库里那份手工改过 `.dynstr` 的产物。
- 其它：`customize.sh` 的 ABI 判定改为 abilist / abi / `uname -m` 三路兜底（以前 `getprop` 不可用时直接 `abort "需要 arm64 设备"`，理由完全误导）；`bin/dnsstub` 补进 `set_perm` 列表；`action.sh` 的 `read` 每问前重置并在 EOF 时中止（以前半截 stdin 会把端口号当管理员用户名写进 `admin_user`）；`control.sh` 只转发认识的子命令（`control.sh status` 以前会一路掉进 `service.sh` 的前台 `exec`，把调用方永久阻塞）；`build_module.py` 的 zip 条目补 `create_system=3` + `S_IFREG`、loader 进 `EXEC`；CI 的 `gh release create` 失败会退化为 `upload --clobber`，`git push` 被拒会 unshallow + rebase 重试。

## 26.11.25_1

- 修复「26.11.24_1（上游 3.5.1）在手机上连不上网、全是 dns error」：上游 3.5.1 把域名解析整体换成进程内 hickory resolver，只读系统 `/etc/resolv.conf`，而二进制里既没有硬编码公共 DNS、也没有任何可配的 DNS 环境变量；Android 根分区是 erofs 只读、根本没有这个文件，bind mount 也建不出目标（实测目标路径 ENOENT）。此时 glibc 会回落到 `127.0.0.1:53` 发查询（抓包已证实能收到查询包），但 3.5.1 也不再像旧版那样自动解出 dnsproxy 来应答 —— 于是所有出站请求一律 `dns error → Temporary failure in name resolution`。现在模块自带一个 71KB 的静态 DNS 转发器 `bin/dnsstub`（源码 `src/dnsfix/dnsstub.c`，CI 用 aarch64 gcc 现编，不提交二进制），由 `dnsd.sh` 保活并常驻 `127.0.0.1:53`：并发向上游抢答、带 TTL 缓存、端口被占则体面让位。实测在「空 resolv.conf」环境下 `getaddrinfo` 从 `-3` 恢复为 `0`。上游可配：`/data/adb/ag2a/dnsfix/upstreams` 一行一个 IP，缺省阿里 + DNSPod。
- 顺带修掉 `lib.sh` 里的一段重复代码：本地 DNS 那四个函数（`ag2a_dns_fix_perms` 等）曾被追加两次、各定义两遍，文件里出现两块一模一样的「本地 DNS（dnsfix）」小节。重复定义时后者覆盖前者、行为上侥幸没错，但每次加载多跑一遍、后续改动容易只改到其中一份。现在合并为一处。
- `check.sh` 的「本地 DNS」自检段补齐 dnsstub 状态（此前 3.5.1 上会误报「没在听」却不说明原因）。

## 26.11.24_1

- 修自动更新一直失败：日志报「所有仓库都取不到 release」或「没有符合通道（beta）的版本」，但网络其实是通的。原因是解析 GitHub 返回的版本列表用了只有 GNU sed 支持的写法，而 Android 自带的是 toybox sed，那条正则一个也匹配不上、列表永远是空的。已改成任何 sed 都认的写法；同一份数据在手机上实测能正常列出 v3.5.1 到 v3.4.2 共 12 个版本。（来自上游 huxc573，已合入本 fork）

## 26.11.21_1

- 自动更新现在真能开起来：此前 `auto on` 只写配置、不当场拉起定时器（关闭状态下那个进程根本不存在），要等重启手机才生效 —— 表现就是「开了没效果」。现在开启立刻起，`auto status` 还会显示定时器 pid；首次安装也改成默认开启（实测 GitHub API 直连与镜像都通）。
- 刷入时可以不管了：菜单只在最前面等 5 秒，这 5 秒内一个键都不按就全部取默认值、后面一题都不问（升级安装＝配置一个字不动）；想改就在这 5 秒内按，之后每一题都等你按完，不会自己跳过。
- 管理器里的本模块更新日志只在本模块真有改动的那一版显示。此后自动跟随上游出新包时只显示上游改动，不再把上一版的手写日志重复搬一遍。

## 26.11.13_1

- 修复「DNS 坏一次、断网到重启」：网关的域名解析完全依赖本地 DNS 代理（dnsfix/dnsproxy，监听 127.0.0.1:53），但这个文件解出来之后就没人管——一旦被收成无执行位、或被优雅停掉一次，整个进程组的外连全部变成「无法连接上游 / dns error」，签到、活跃上报、插件更新一起哑火，不重启服务不会自愈（26.11.12 夜间起批量中招的正是这个）。现在新增保活器 dnsd.sh：与看门狗同款的事件驱动（wait 守进程，活着零 CPU，不轮询），每次拉起前自动纠正执行位，dnsproxy 死了按 1/2/5/10/30/60 秒退避重拉；发现 53 端口已被别人监听（网关自己拉的、或 AdGuard 类本地 DNS）就让位退出，绝不抢端口。上游解析器可配：`/data/adb/ag2a/dnsfix/upstreams` 一行一条（udp/tcp/DoH 均可），缺省阿里 + DNSPod 并行。`check.sh` 新增「本地 DNS」自检段（53 端口、保活器、执行位一眼定位）；卸载时一并清扫保活器与 dnsproxy 残留。

## 26.11.10_3

- 修复面板里安装、升级插件失败（报「No such file or directory」）：插件是桌面 Linux 的程序，启动前要找系统的动态链接器，Android 没有这个路径，而面板装完是立刻拉起，于是失败并回滚。现在改为在拉起的那一刻用模块自带的链接器，插件文件本身不再被修改——「下载并安装」和自动升级都能一次成功，装完即用，不用重启，也不会再显示「未签名」。
- 补齐三个旧的库名（`libpthread.so.0`、`libdl.so.2`、`librt.so.1`）：Magpie / OpenCode 这类脚本插件依赖的 Bun 运行时仍按这几个名字找库，而 glibc 2.34 之后它们已并入 libc，发行版只留空壳。模块现在一并提供，装这类插件不再报「cannot open shared object file」。
- 「打开」页原来是一个「打开面板」，现在拆成两个：左边「打开桌面面板」、右边「打开手机面板」（同一个服务下的 `/m` 页面，手机上更好点），两种颜色区分。

## 26.11.07_1

- 修复面板里插件一直启动失败（「No such file or directory」）：插件是电脑 Linux 的程序，Android 没有它要找的那个系统文件。现在改成让它用模块自带的那份，重启后插件即可正常加载。
- 「打开」页去掉临时的日志区。

## 26.11.05_2

- 刷入时音量键选择加 5 秒倒计时：不按键就按默认项继续，不会卡住等输入。
- 管理器里的更新日志现在带上上游这一版的更新内容（有的话），点「更新」时能直接看到上游改了什么。
- 管理器读的更新信息（`update.json`）在打包时会校验版本号字段，格式不对直接中止构建，不会发出管理器读不了的包。

## 26.11.05_1

- 运行体跟进上游 3.4.1。

## 26.11.04_2

- 上游发正式版时，我们同步发正式版；上游是测试版时，我们发测试版。

## 26.10.31_1

- 面板加「重启进程」「停止进程」两个按钮，不用回上一页点「执行」，也不用开终端。
- 恢复自动跟随上游新版本。此前为规避 3.3.0-beta.5 的启动崩溃临时锁了版本，现已解锁。
- 运行体升级到上游 3.3.0-beta.6。

## 26.10.30_6

- 修点「执行」或重启手机后，模块说明行里的 IP:端口 和启动时间不刷新。
- 启动时间改为显示网关进程真实的启动时刻（带日期），一眼能看出是不是旧的。
- 运行体优先取上游 Release 里的正式产物并校验完整性，取不到才回退镜像。

## 26.10.30_5

- **修管理器的「有更新」提示不再出现**：`module.prop` 的 `updateJson` 之前是 `https://gh-proxy.com/https://raw.githubusercontent.com/…/update.json`，多一跳镜像、还可能被管理器判超时；拉不到 update.json 就等于「永远是最新」。现在改成 GitHub Pages 直链 `https://huxc573.github.io/Agent2API-Magisk/update.json`，与 workbuddy2api-panel-magisk 完全一致（占位符 `__AG2A_PAGES__` 由打包时注入）。

## 26.10.30_4

- **运行体改钉 `3.3.0-beta.5.1`**：`3.3.0-beta.5.1` 的官方镜像已经推出来了（Docker Hub 有这个 tag），里面就是修掉启动 panic 的版本；`26.10.30_1` 临时用的 beta.4 作废。
- **修管理器的「更新日志」显示成一坨 HTML**：`update.json` 的 `changelog` 之前指向 `github.com/…/blob/main/CHANGELOG.md`（网页），管理器把整页 HTML 当文本抓下来显示。现在改走 GitHub Pages（源＝main 根目录）`https://huxc573.github.io/Agent2API-Magisk/CHANGELOG.md`，纯文本直连可用，跟 workbuddy2api-panel-magisk 一个写法。

## 26.10.30_1

- **钉回上游 `3.3.0-beta.4`**：beta.5 的 headless 启动是坏的 —— 二进制在 `server/src/server/core/update/mod.rs:518` 里 `tokio::spawn`，而这一段跑在还没有 Tokio 运行时的主线程上，进程启动即 `panic: there is no reactor running`、`rc=134`，看门狗反复重拉也起不来（上游 issue #391；当时 beta.5.1 只有 tag、没 release 包，随后镜像才推出来）。上游 `main` 已把 `init_global` 里的 spawn 删掉，模块侧改不了二进制，只能钉版等它发新包。
- 新增 `UPSTREAM_PIN`：仓库根这个文件非空时，每小时轮询与手动触发的 tag 都只认它，避免自动把坏版本再推上来；上游发了可用的新版就删掉它恢复跟随。
- ⚠`_7` 里那条「证书/时区 env 没 export」是真 bug，但不是这次起不来的原因。

## 26.10.29_7

- **修证书/时区 env 没导出**：`ag2a_cert_env` / `ag2a_tz_env` 只 echo 了 `SSL_CERT_FILE=…`、`TZ=…`，而调用方是 `eval "$(…)"` —— 不加 `export` 就只是给当前 shell 设了个变量，随后 `exec` 出去的网关（和它 spawn 的插件）根本看不到：rustls 拿不到根证书、时间按 UTC 走。现在两个函数都带 `export`；顺手去掉指向不存在目录的 `SSL_CERT_DIR=$MODDIR/etc/certs`。`check.sh` 增加一行「env 交给网关」把子进程真正可见的 env 打出来，漏 export 一眼可见。

## 26.10.29_6

- **起不来时自动留证据**：`service.sh` 等满 15 秒端口还没监听、且确认没有进程在跑时，会自动前台跑一次二进制把真实报错写进 `run.log`（`[diag]` 段）；说明行摘要会跳过 `[diag]`/`[watchdog]` 的框线行，直接取网关自己的报错。
- 新增 `sh action.sh log [行数]`：直接看 `run.log` 尾部。

## 26.10.29_5

- **「打开」页加 run.log 尾部**（最近 10 行，自动滤掉看门狗的重拉日志）＋刷新按钮：网关起不来时不用开终端就能看到原因。
- 修 `module.prop` 括号里的上游版本一直停在 `beta.4`：打包时改读 CI 解析出的 `$UPSTREAM_TAG`（此前是从 `src/module.prop` 里抠，源码那行不动它就永远不动）。
- 未运行时把 run.log 最后一条日志摘要进模块说明行，管理器列表里直接能看到。

## 26.10.29_2

- **「打开」改成集成面板**（原来只读端口就自动跳走）：显示面板地址、进程状态、模块版本与运行体是否同步、有没有新版；三个按钮＝打开面板 / 用浏览器打开 / **打开 GitHub 更新地址**（系统浏览器跳 Releases）。不再自动跳转。
- **管理器内更新**：`module.prop` 加 `updateJson=`，指向仓库根目录的 `update.json`。Magisk / KernelSU / APatch 会比 `versionCode`，有新版就在模块列表显示「更新」并直接刷入。CI 每次出包后按打好的 zip 重写 `update.json` 并提交，保证两者永远一致。
- 仓库地址在打包时注入（`$AG2A_SELF_REPO`），改名只改 CI 一行，不用回来改 HTML/`module.prop`。
- ⭐更新源走 `gh-proxy.com` 镜像：实测国内直连 `raw.githubusercontent.com`、`github.com/releases/download` 全部超时，只有镜像能通。

## 26.10.26_4

- 发布策略：本仓库只出包，**所有 Release 一律 pre-release**，不占 Latest（Latest 恒为空），下载按 Release 页日期取最新。
- CI 版本序号改为「当天已有最大序号 + 1」，删过旧 Release 后不会重号（此前 `_1` 会被重用）。
- README 下载入口从 `releases/latest` 改为 `releases`。
- 定时从「每天 03:30」→「每 3 小时」→ 现为**每小时**（`cron: 30 * * * *`）。GitHub 的 schedule 是尽力而为，实测每 3 小时的配置被排队拖成 4~9 小时一次（3 天只跑 10 次），所以改成每小时轮询。

## 26.10.26_1

**版本号改日期制**：`26.10.26_1` = 2026-10-26 当天第 1 个版本，`versionCode` = `26102600 + 序号`
（`build_module.py` 里 `version_code()`，老式 `1.9.2` 仍能解析成 `10902`，历史包不受影响）。

**修插件起不来。** 面板里两个插件（提供商增强 / 网页提供商）装得上但启动即失败：
`启动插件进程失败（…/bin/agent2api-providers）: No such file or directory (os error 2)`。

原因是插件和主程序一样是 glibc 二进制，ELF 解释器写死 `/lib/ld-linux-aarch64.so.1`，
而 Android 根目录没有 `/lib` ⇒ execve 直接 ENOENT（文件明明在，缺的是解释器）。
主程序能跑是因为 `service.sh` 用模块自带 loader 起的；插件由面板自己 spawn，绕不过去。

- 新增 `pluginfix.sh`：把 `plugins/*/*/bin/*` 下的 ELF 换成 4 行启动壳
  `exec <模块>/lib/ld-linux-aarch64.so.1 --library-path <模块>/lib "${0}.real" "$@"`，
  真身挪到同名 `.real`。只碰 ELF、遇到 `#!` 跳过 ⇒ 幂等；插件升级换回 ELF 后下次启动自动重套。
- `service.sh start` 在拉起网关前先跑它；手动补一次：`sh action.sh fixplugins`。
- 顺手把模块说明行改明白：`运行中 · IP:端口 · 23:25 启动 ｜ 执行=重启进程`。
  APatch 点「执行」成功后**自己退回列表**（`ExecuteAPMActionScreen` 里 `popBackStack()`，
  脚本控制不了），所以结果只能看这一行——启动时刻变了就是这次重启成功了。
- 再加一层反馈：执行完推一条系统通知（`cmd notification post`）——
  「网关已重启 · pid xxxx · 端口 3065」/「网关重启失败 · …」，退回列表后下拉通知栏就知道结果。

## v1.9.1

**按钮语义修正。** 以前「执行」一个按钮既看状态又开浏览器，想只重启网关没有办法。
上游仍是 3.3.0-beta.4，纯行为修正。

- 新增 `webroot/index.html` ⇒ 管理器里多一个「打开」按钮：读 `/data/adb/ag2a/port`
  拿端口（走管理器注入的 `ksu.exec`），直接跳进面板；另带「用浏览器打开」兜底。
  APatch（≥ 10568）/ KernelSU 原生支持；Magisk 上游没有 WebView，需 KsuWebUI 或 MMRL。
- `action.sh` 不带参数（＝点「执行」）由「打开面板」改成**重启网关进程**：
  打印重启前后 pid、端口是否 LISTEN、当前运行体路径与自动更新状态。
  打开面板挪到 `action.sh open`。
- 重启判定直接用 `service.sh restart` 的退出码（它内部已等到端口 LISTEN 才返回 0），
  不再另写一套轮询，避免两处判活漂移。
- ⚠ 按钮行为由模块目录里的脚本决定，所以刷完要重启一次才换成新行为（面板不受影响，走 rt/）。

## v1.9.0

**运行体分离：升级安装刷完 zip 不用重启手机，服务立刻就是新版本**（首次安装仍需重启，见 README 安装第 3 步）。上游仍是 3.3.0-beta.4，模块侧架构改动。

### 要解决的问题

刷入新 zip 后模块列表显示新版本号，但网关跑的仍是旧二进制 —— 只有重启手机才更新。
原因是 `/data/adb/modules/ag2a` 由 Magisk 管理，刷 zip 只解到
`/data/adb/modules_update/ag2a`，**重启时才整体替换**到 `modules/`；
运行体（二进制 + ui）放在那儿，跑着的进程自然是旧的。

### 改法

| 位置 | 内容 |
|---|---|
| `/data/adb/ag2a/rt/bin/`、`rt/ui/` | **运行体权威位置**（v1.9.0 起）。数据目录 Magisk 从不碰 ⇒ 同步完重启网关即生效 |
| 模块目录 `bin/`、`ui/` | 同一份副本：首次安装的源头 + rt 缺失时的回退 |
| 模块目录 `lib/`、`etc/`、`zoneinfo/` | 不变，仍留在模块目录 |

- 新增 `rt.sh`：`sync` / `check` / `status`。同步用 `cp → .new → mv`（同一文件系统上原子替换），
  全部到位后**最后**才写 `rt/.rtver` 作为提交点；中途断电/失败时戳是旧值，下次启动整份重同步自愈。
- `lib.sh` 新增 `ag2a_rt()` / `ag2a_rtver()` / `ag2a_modver()` / `ag2a_rt_need_sync()`；
  `ag2a_bin()` / `ag2a_ui()` 改为 **rt 优先、缺失回退模块目录**。
- `service.sh`：启动前做一次自愈判断（2 次 stat + 1 次 cat，不复制）；`AGENT2API_UI_DIR` 走 `ag2a_ui()`；
  `run.log` 记一行运行体来源与版本戳，排查「升级了还是老服务」先看这行。
- `customize.sh`：刷入末尾先 `rt.sh sync`（源＝`$MODPATH`），再用 **`$MODPATH` 里的新脚本**
  停旧实例、从 rt 拉起 —— 用模块目录里的旧脚本会 exec 旧二进制，等于白干。首次安装（模块目录还没落地）
  和模块被停用时跳过启动。同步失败会明确提示「当前仍是旧版本在跑」。
- `updater.sh`：自动更新写入 `rt/bin` + `rt/ui`，不再覆盖模块目录。
- `ag2a_pids()` 匹配扩到四条路径：`rt/`、`$MODDIR/bin/`、`/data/adb/modules/ag2a/bin/`、
  `modules_update/ag2a/bin/`。第三条是关键：`customize.sh` 里 `$MODDIR=$MODPATH=…/modules_update/ag2a`，
  少了它就认不出正跑着的旧网关，stop 会变成「停不掉 + 再起一个」。
- `uninstall.sh`：`pkill` 覆盖 rt 路径；删数据目录前检查 rt 二进制是否仍被进程占用。
- `check.sh`：改为显示实际生效的 bin/ui 路径与两边版本戳。

### 判据细节

`ag2a_rt_need_sync` 用「**rt 比模块旧**」而不是「版本不相等」。刷完 zip 但没重启时，
rt 已是新版、模块目录还是旧版；用「不相等」会把 rt 降级回旧版。

### 代价与风险

- 多占一份运行体 ≈ 22 MB（`/data/adb/ag2a/rt/`）。
- 全程只写 `/data/adb/ag2a/rt/`，模块目录一个字节不动；Magisk 侧行为不变。
- rt 里的二进制 SELinux 上下文沿用 `/data/adb`（与 `/data/adb/ap/bin/busybox` 同域，可直接 exec）。

---

## v1.8.1

**运行集升到上游 3.3.0-beta.4。模块侧无功能改动，纯跟随上游。**

### 上游 3.3.0-beta.4（发布 2026-10-26）

| 项 | 值 |
|---|---|
| 二进制 | 11 951 592 → 14 049 112 B（+2.1 MB），sha256 `89912b74…` |
| 架构 | ELF64 aarch64（`e_machine=0xb7`） |
| glibc | 最高需求 2.34（模块自带 2.36） |
| 依赖库 | `libc.so.6` / `libgcc_s.so.1` / `libm.so.6`，与上版一致 |
| ui | 213 → 218 文件 |
| 官方 digest | `1430c20870601f9946e73c6eed9f4259a6c17638363251298a217337c640d12c`，下载后逐字对齐 |
| env 新增键 | 无（仍只有 `AGENT2API_PROXY_HOME/HOST/PROXY_PORT/CAPTCHA_ENABLED`） |

上游要点：OpenAI Images 接口（生成 + 参考图编辑，复用网关鉴权/模型绑定/账号重试/记账）、
模型可单独配置路由并支持拖动排序、请求跟踪视图回放选路、会话粘滞管理、
账号逐个/按组导出 JSON、请求指纹脱敏（字面量 + 正则）、
运行日志三档分页与筛选导出、插件中心与签到中心补齐手机端。

⚠ 体积涨 2.1 MB 属上游自身变化（新增图片链路与路由视图），非打包问题。

---

## v1.8.0

**运行集升到上游 3.3.0-beta.3；自动更新新增 pre-release 通道。**

### 1. 上游 3.3.0-beta.3（发布 2026-10-24）

| 项 | 值 |
|---|---|
| 二进制 | 12 611 032 → 11 951 592 B（-659 KB），sha256 `b3355af4…` |
| 架构 | ELF64 aarch64（`e_machine=0xb7`） |
| glibc | 最高需求 2.34（模块自带 2.36） |
| 依赖库 | `libc.so.6` / `libgcc_s.so.1` / `libm.so.6`，与上版一致 |
| ui | 213 文件（数量不变，内容更新） |
| 官方 digest | `13e4ae3c000bff031d95e6da64646aaf8bc2c6f2debde19888cfa4008b4fcd5e`，下载后逐字对齐 |

上游要点：ZCode 令牌池与模型路由修复、账号批量操作（余额查询 / Token/余额限制规则）、
插件模型目录成功刷新后持久化、侧边栏分组顺序入库并纳入云同步、Linux 插件入口执行权限补齐。

### 2. 修掉「永远看不到新版」

`/releases/latest` 只返回**正式版**。上游从 3.2.0 起全部标成 pre-release，latest 至今停在 `v3.0.8`
⇒ 即使开着自动更新也永远判「无新版」，3.2 / 3.3 上不去。

改为：`/releases?per_page=12` 取列表 → 按通道筛 → `vercmp_gt` 挑最大 →
再单独 `GET /releases/tags/<tag>` 取该版本 arm64 资产的官方 digest。

### 3. 新增更新通道 `AG2A_UPDATE_CHANNEL`

| 值 | 行为 |
|---|---|
| `beta`（默认） | 连 pre-release 一起取，能升到 `v3.3.0-beta.3` |
| `stable` | 只留 `prerelease=false`，最高 `v3.0.8` |

改法：`sh action.sh auto channel beta|stable`；`auto status` 会显示当前通道。
升级安装时旧 `update.conf` 若缺这个键，`customize.sh` 自动补一行。

**实测**（真实 API）：beta → `v3.3.0-beta.3`，stable → `v3.0.8`；digest 提取与官方逐字一致。
`vercmp_gt` 7 组：`3.3.0-beta.3 > 3.2.0-beta.2 / > 3.3.0-beta.2 / > 3.0.8` 全 PASS，
反向比较与相等 3 组全 PASS。

---

## v1.7.2

**合并手机端实测修复 + 保留 3.2.0-beta.2 运行集。**
手机侧走的是同一条血脉（1.6.1 → 1.6.2 → … → 1.6.5），但两条线各自改了不同部分：
手机侧修的是真机暴露的执行路径 bug，本地这条线修的是上游版本与更新源。本版把两边的改动合到一起。

### 1. 判活不再全表扫描（手机侧 v1.6.2 的核心发现）

`ag2a_pids()` 原来遍历 `/proc/[0-9]*`，**对每个进程 fork 一次 `tr`** 读 cmdline。
1000 个进程 ⇒ 2000 次 fork ⇒ **单次 14 500 ms CPU**。放进 3 秒一轮的循环里永远追不上自己，
单核 100% ⇒ 19 小时掉电 102%。这就是"一晚上掉电 80%"的根因。

| 实现 | 单次耗时 |
|---|---|
| 遍历 `/proc` + 每进程 `tr` | 14 500 ms |
| `pgrep -f <完整二进制路径>` | **72 ms** |
| `ps -A -o PID,ARGS`（无 pgrep 时兜底） | 75 ms |

⛔ `pgrep -f` 必须用完整路径，并排掉 `$$` / `$PPID`，否则会把调用者自己当网关杀掉（退出码 137）。

### 2. `restart` 永不返回（手机侧 v1.6.5 bug 2）

原写法 `restart) stop_gw ;;` 只停不起：`$1` 仍是 `restart`，后面的
`[ -z "$1" ] || [ "$1" = "start" ]` 不成立 ⇒ 一路掉到文件末尾的**前台 `exec`** ⇒
调用方（Shizuku / 面板 / action.sh）等不到结束而超时，那个网关也随会话结束而死。
修法：`restart) … ; set -- start ;;`。

### 3. 开机无参数启动绕过全部后台逻辑（手机侧 v1.6.5 bug 1）

APatch / Magisk 开机执行的是**无参数**的 `sh service.sh`。原代码只认 `start`，
于是无参路径直接掉到前台 `exec`：网关起来了，但**看门狗、状态刷新、管理员播种全部没执行**。
把 4 条分支（`start` / 无参数 / `stop` / `restart`）当作 4 条独立路径分别测。

### 4. 端口保活：`wait` 而非轮询（手机侧 v1.6.4）

新增 `watchdog.sh`：`service.sh start` 用 `setsid` 拉起它，它 `fork` 出 `service.sh run`
（做完前置后 `exec` 成网关本体），然后 `wait` 那个子进程。

- `wait` 是阻塞系统调用：网关活着时看门狗 **0 tick**、不阻休眠；网关一死**立即**返回。
- 对比「每 30 秒 pgrep 一次」：不仅省电，发现还更及时（立即 vs 最多 30 秒）。
- ⛔ 不能用 `setsid` 起网关本身 —— 脱离父子关系后 `wait` 立刻返回 ⇒ 每秒重启一次的死循环。
- 退避：存活 ≥60 秒算正常（归零），否则 1/2/5/10/30/60 秒递增。
- `stop` 顺序必须是**先停看门狗再停网关**，否则看门狗会把网关立刻拉回来。

### 5. 自动更新改 daemon，放弃 crond（手机侧 v1.6.2）

设备是 APatch：`/system/bin/crond`、magisk / ksu 的 busybox **全都不存在**，
`start_crond()` 必然失败，兜底的"开机补跑一次"等于**自动更新永久静默失效**。
而且探测本身写的 `tr '\0' ' ' < cmdline` 正是第 1 条那个 14.5 秒的全表扫描。

改为 `updater.sh daemon`：先跑一次 `tick`，再算距下一个目标时刻还有多久，`sleep` 过去；
单次睡眠封顶 1800 秒（兜住深睡拉长 sleep 与用户中途改钟点）。关掉自动更新时**根本不起这个进程**。

### 6. 安装期"假成功"（手机侧 v1.6.4）

安装时 `MODPATH` 是临时目录（`/data/adb/modules_update/ag2a`），安装器收尾会清空它。
从那里拉起的网关 cmdline 记的是临时路径，进程活着但二进制已被删 ⇒
提示"已启动"而实际连不上。修法：

- 只在**最终目录**（`/data/adb/modules/ag2a`）已存在时才尝试启动；全新安装直接提示"重启后生效"；
- 启动后**必须验证端口真在 LISTEN**（读 `/proc/net/tcp`，0A 状态），不靠"进程存在"；
- 失败时如实报错并给出 `run.log` 路径，不再说"已启动"。

### 7. 安装期路径错乱

`ag2a_pids` 原来只匹配 `$MODDIR`，认不出从 `modules_update` 拉起的进程 ⇒ 再起一个 ⇒
端口被占、旧进程变孤儿。改为双路径匹配 + awk 去重。

### 8. busybox 三方案探测

写死 `/data/adb/magisk/busybox` 在本机（APatch 只有 `/data/adb/ap/bin/busybox`）不存在
⇒ 播种管理员的 `nc` fallback 直接失败。改为 `ap → magisk → ksu` 顺序探测，只在 source 时做几次 stat。

### 9. 配置项统一判定

`ag2a_update_on()` 收进 `lib.sh`：`update.off` 文件或 `AG2A_UPDATE_INTERVAL=0` 都算关闭。
原来 service / updater / customize 三处各写一份，必然漂移。

### 10. 升级安装先问"保持默认 / 重新设置"

默认项是「保持默认」，音量上直接确认＝端口与更新开关全部不动。原来一刷就把配置问到默认值。

### 11. 保留本地这条线的改进

- 运行集 **3.2.0-beta.2**（离线包导入，sha256 对齐包内 `.sha256`，aarch64 校验，需要 GLIBC ≤ 2.34 / 自带 2.36）；
- 双仓库探测 `Agent2API/agent2api` → `aimod-cc/agent2api`，命中哪个就用哪个下载；
- `vercmp_gt()` 防降级：封库后 API 仍返回陈旧的 `v3.0.9-beta.1`，少了这道闸会被反向覆盖；
- 首次安装**默认关闭自动更新**（两个仓库当前都不可达，面板另有更新入口）；
- `upstream.version` 每次刷入**无条件重写**：刷进去的就是已装版本，否则离线导入新版后会被判成"有新版本"去下旧包；
- `tick` 成败都记「今天查过了」。手机侧写的 `slot-21600`（6 小时后重试）在 daemon 下会让
  `_last < _slot` 恒成立 ⇒ 变成每 30 分钟联网重试，已改掉；
- `check.sh` 的自检不再遍历 `/proc` 全表，且不再把 `updater.sh daemon`（正常的定时器）误报成"常驻循环残留"。

### 验证（未上真机）

- 10 个 `.sh` 全过 `bash -n`；
- 21 项静态断言全过（判活实现 / 双路径 / LISTEN 校验 / 无参数分支 / restart 复写 / daemon / 双仓库 / 防降级 / 首次默认关 / 无条件重写 upstream.version / 无 CRLF …）；
- `vercmp_gt` 9 组自测全过（含 `beta.2 > beta.1`、`3.2.0 > 3.2.0-beta.2`、相等不通过）；
- 包：231 条目 / 9.92 MB，10 个脚本 mode=755、`lib.sh` 与 `module.prop` 644；
- `bin/agent2api-server` 12 611 032 B，sha256 `32d822a8…`，`e_machine=0xb7`；`ui/` 213 文件。

真机刷入后核对：

```sh
su -c 'sh /data/adb/modules/ag2a/check.sh'
```

要看的三行：`常驻循环: 无`、`更新定时器: 未启动`（自动更新关着时就是未启动）、
`pid:` 有值且 `netstat` 显示端口监听。

---

## v1.7.1

上游运行集升到 **3.2.0-beta.2**（群包离线导入）；自动更新改双仓库探测 + 防降级；
首次安装默认关闭自动更新。

## v1.7.0

上游运行集 3.2.0-beta.2 首次导入（二进制 12 611 032 B，ui 208 → 213 文件）。

## v1.6.1

删掉 `control.sh` 的 3 秒轮询与 `updater.sh` 的 60 秒轮询，`service.sh` 改一次性启动。
**当时漏掉了 `ag2a_pids` 本身的 14.5 秒全表扫描** —— 循环没了，但每次判活的代价没变。
