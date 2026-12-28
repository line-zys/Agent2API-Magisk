# Agent2API Widget（android-widget/）

本机 Agent2API 网关的 Android 桌面 Widget 伴生 APK。**独立 Gradle 工程**，同时作为 Magisk 模块的伴生 App 随模块发布：
`build_module.py` 会把 `gradle assembleRelease` 产出的 release APK 打进模块 `app/Agent2API-Widget.apk`，刷入时由 `customize.sh` 用 `pm install -r` 自动安装（瞬时失败由 `service.sh` 开机补装，签名不一致会提示先卸载旧版）；`android-widget.yml` 仍保留独立构建 debug 开发版 APK 的工作流。

## 技术栈
- Jetpack Glance（`androidx.glance:glance-appwidget` 1.1.0，唯一 UI 框架；不引 Compose UI / 图表库）
  - Glance 的 `@Composable` 需要 **Compose 编译器插件**（`org.jetbrains.kotlin.plugin.compose`，仅编译器插件，非 UI 框架）
- Kotlin，minSdk 26，compileSdk/targetSdk 35
- WorkManager（周期 15min 保底 + 点击/手动 expedited 即时刷新，配额尽自动 fallback 普通）
- OkHttp + org.json；DataStore；Android Keystore AES-GCM
- 视觉（v0.7.1）：iOS「Stocks × Health」玻璃风。小组件支持全局两套外观 **石墨玻璃（默认）/ 液态玻璃（不透明度 60%–100%）**；液态玻璃参考 iOS 26 Clear 透明玻璃与 Cyt-56/liquid-glass-webgl（轻烟灰/浅白透明底让壁纸透出；小组件本体改用原生圆角背景 + 原生 drawable 描边/高光弧，边缘在宿主分辨率下保持锐利，不再经过低分辨率 Bitmap）；渐变环境光底板、统一圆头胶囊圆环图、14 天折线趋势、MINI 3×2 紧凑热力矩阵均由 Android Canvas 生成 Bitmap 后经 Glance `ImageProvider(Bitmap)` 显示（无第三方图表/图片库）；App 界面为极光背景 + 玻璃卡片，仅使用现有 XML Views + Canvas/drawable，不引入 Compose UI

## 构建
需要 JDK 17+ 与 Android SDK（platform 35）。
```bash
cd android-widget
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew assembleDebug      # 开发调试 APK：build/outputs/apk/debug/...
./gradlew assembleRelease    # 模块内置 release APK：build/outputs/apk/release/...
```
> 本仓库未提交 Gradle Wrapper 二进制；CI 使用 Gradle 8.7，本机可用 `gradle wrapper` 生成或直接用 8.7+ 的 `gradle assembleDebug`。
>
> **固定签名**：`build.gradle.kts` 的 `companion` signingConfig 使用仓库内 `keystore/ag2a-widget.jks`（公开调试密钥，alias `androiddebugkey`，密码 `android`），保证每次 CI/本地构建签名一致，模块覆盖安装伴生 APK 时可正常升级并保留数据。

## 安装 / 添加到桌面（适配 6x6 桌面）
1. 安装 APK。
2. 打开「Agent2API Widget」应用，可直接点：
   - **添加看板 4×4（推荐）**：大字号 Token / 预估费用 + 5 段直达区间 + 圆环模型占比 + 模型列表；拉高后追加请求/成功率/活跃/连续统计条与近 14 天折线趋势；6×3 下刷新按钮与底栏完整可见；
   - **添加迷你 2×2**：超大字号 Token / 预估费用；拉成 3×2 加高版自动显示统计摘要、3×2 紧凑热力矩阵与底部 5 段直达区间控件；
   - **添加横向 4×2**：大字号 Token / 费用 + Top 模型占比，拉高自动补近 14 天折线趋势与 5 段区间控件。
   HyperOS / MIUI 等若拦截自动添加，按页内手动步骤：长按桌面 → 添加小部件 →
   在「Agent2API 迷你 / 横向 / 看板」中任选添加到 6x6 桌面。
3. 首页「外观风格」卡可在 **石墨玻璃 / 液态玻璃** 间全局切换（双实时预览），选中液态玻璃后可拖动透明度滑杆（60%–100%，默认 85%）或点「清透 70% / 均衡 85% / 厚实 100%」，立刻刷新所有已添加的小组件并持久化；老用户升级默认仍是石墨玻璃，外观不变。
4. 首次配置：网关端口（首次会**自动探测 3065 / 52018**，均可改）+ 管理员用户名/密码 + 胶囊式统计区间
   （今天 / 昨天 / 近 7 天 / 本月 / 全部）+ 可选网关 API Key。
   登录成功后仅用 Android Keystore（AES-GCM）加密保存 accessToken / refreshToken（含过期时刻），
   不保存明文密码。
5. 已配置后再次从桌面添加 Widget 时，配置页会提供「使用已保存登录，直接完成」，无需重输密码。
6. 首页「手动添加」说明默认折叠，点击展开。

## 三个不同小组件与交互（v0.7.1 界面重做、双风格、月度热力图）
| 小组件 | 默认尺寸 | 内容（按实际尺寸自适应，任意拉宽/拉高都不留大片空白） |
|---|---|---|
| Agent2API 迷你 | 2×2（可拉成 3×2） | 2×2：品牌 + 刷新、大号 Token 数、预估费用、区间胶囊（点击循环切换）、请求次数（**不显示热力图**）；**3×2 加高版**：品牌 + 刷新 / Token + 预估费用 / 「请求 · 成功率 · 活跃/连续」统计摘要条 / 3×2 紧凑热力矩阵（无星期标签）/ 底部 5 段直达区间控件 |
| Agent2API 横向 | 4×2（可拉宽到 6×2、拉高到 4×4+） | 矮横条：Token / 费用 + Top 2 模型条；较高时：玻璃面板 Top 模型（最多 5 条，行距自适应拉开 + 底部「共 N 个模型 · 更新时间」摘要）+ 活跃/连续/成功率摘要；高度 ≥232dp 追加近 14 天折线趋势 + 5 段直达区间控件 |
| Agent2API 看板 | 4×4（可拉宽到 6×3、拉高到 4×6） | 大号 Token / 费用 / 成功率 + 5 段直达区间 + 玻璃分布面板（圆环占比 + 模型列表，4×4 可见 Top 2–3）；≥268dp 追加 4 项统计条；≥292dp 追加近 14 天折线趋势；顶栏高度按刷新按钮动态留白、底栏完整可见 |

### v0.7.1 新增
- **App 界面统一玻璃化**：首页（控制中心）与配置页整体重做，极光渐变背景 + 玻璃卡片 + 胶囊控件；修复状态栏遮挡（边缘到边缘 + WindowInsets 顶部/底部留白）；手动添加说明折叠；首页外观卡内嵌两张实时小组件预览。
- **两套全局外观**：
  - **石墨玻璃**（默认）：沿用 v0.6 视觉，老用户升级外观不变；
  - **液态玻璃**：透明磨砂玻璃风格——深色为低覆盖烟灰底（约 30–40%）、浅色为浅白底，叠加乳白磨砂雾面层 + 细颗粒磨砂纹理，壁纸清晰透出但细节被柔化；边缘为 1dp 细灰边 + 顶部内侧微高光（原生 drawable 渲染，边缘锐利不糊）；透明度滑杆直接调节底色覆盖（60% 更清透，100% 更厚实）；模型面板/区间轨道为半透明玻璃，选中胶囊白底深字，强调色为 iOS 系统蓝；
  - 切换后立即刷新所有已添加小组件并持久化（`widget_look` / `liquid_opacity`）；App 自身固定玻璃风格（跟随系统浅色/深色），不跟随小组件风格开关。
- **液态玻璃透明度**：App 内滑杆 60%–100%（默认 85%，标注「清透 ← → 厚实」），另设清透 70% / 均衡 85% / 厚实 100% 三档快捷按钮；仅作用于液态玻璃，选中液态玻璃时才展开透明度控件；拖动时防抖写入并重绘。
- **圆环图口径统一**：所有扇区统一圆头胶囊形状 + 相同角间距（固定 2° 间隙 + 圆帽补偿）；占比 `< 4%` 的模型并入「其他」；仅剩一个扇区时画完整圆环；保留低对比度底轨与中心占比文字。
- **折线趋势 / 月度热力图**：WIDE 与 FULL 保留近 14 天折线趋势（平滑曲线 + 渐变面积 + 柔光描边 + 末点圆点，颜色随外观调色板），不显示热力图；MINI 2×2 不显示图表，MINI 3×2 显示当前自然月紧凑热力矩阵（5 档单色顺序色阶，未来日期极淡占位），固定独立于统计区间。

### 交互与轻量动效（v0.6.0）
- **即时重绘，不再等会话过期**：`BaseStatsWidget.provideGlance` 现在把 `WidgetStateStore.observeWidgetState()` 的 DataStore Flow 放进 Glance composition 内用 `collectAsState` 观察。点击区间/刷新写入缓存后，仍存活的 Glance session 立刻重组并推送 RemoteViews；`updateAll` 负责唤醒不在线的 session。修复 v0.5 点击后要卡约 45 秒（session 超时）才切换的问题。
- **去掉区间分段胶囊的系统 ripple**：`RangeSegments` 给每个区间胶囊传 `rippleOverride = widget_no_ripple`（透明 drawable），避免 One UI 上快速点击时旧波纹残留成「旧区间仍高亮 + 新区间已选中」的双高亮；改为依赖乐观的选中胶囊高亮即时反馈。刷新按钮与面板主体仍保留系统原生触摸涟漪。
- **每个桌面组件独立统计区间**：
  - DataStore 保存 `appWidgetId -> range` 映射（`widget_ranges_json`），每个桌面组件固定自己的区间；缓存也按区间拆分（`state_<range>`），切换区间时优先直接显示该区间已有缓存，不再全局共用一份数据；
  - 在某个组件上点击 5 段区间或区间胶囊，只修改该组件的区间映射与该区间的乐观 loading，其它组件/区间保持不动；
  - 配置页由桌面添加组件进入时，标题为「统计区间（仅作用于当前小组件）」，只改当前组件；从应用入口进入时，标题为「新组件默认统计区间（不影响已添加的小组件）」，只改以后新增组件的默认值；
  - 从 v0.5 升级时一次性迁移：旧全局区间成为新组件默认值，旧缓存复制到对应区间，已存在的桌面组件全部固定到旧区间；
  - 删除组件时清理该 `appWidgetId` 的区间映射。
- **刷新调度按区间去重并优先当前组件**：即时刷新任务带 `priority_range`，Worker 先拉取用户刚点击组件所在区间，成功即落盘重绘；随后对桌面所有活跃组件的去重区间逐个静默刷新（已有缓存的非优先区间不闪加载态）。周期任务同样只拉取活跃去重区间。结果按区间 key 写入，不会与其它区间互相覆盖；失败按区间写入可读错误。
- **乐观即时反馈**：点击右上角 ↻ 或切换区间时，先把该区间 loading 写入缓存并立即重绘；分段胶囊立刻切到新区间；刷新按钮立刻变成原生 `CircularProgressIndicator` 转圈、底色切为强调色柔和底；看板/横向更新时间文字立刻变为强调色「同步中…」，旧数据保留不闪 0。
- 点击 Widget 主体 → 打开 `http://127.0.0.1:<port>/` 面板；「重新登录」/「去配置」按钮直接打开配置页；登录过期时显示对应引导页而非空白/全 0。
- 刷新失败的旧数据仍保留，并显示可读错误；不会静默清空。

> 说明：Android 桌面小组件运行在宿主进程的 `RemoteViews` 中，Glance 只能提交静态快照，无法在桌面播放 60fps 自定义动画或做数值滚动；
> 因此 v0.6.0 继续采用「跟进 DataStore Flow + 乐观切换 + 原生 ProgressBar 转圈 + 状态文字切换」的轻量交互方案，零额外耗电与稳定性风险。

### 设计要点
- 三个小组件统一使用 `SizeMode.Exact` 拿到宿主真实尺寸：彻底修复此前 `SizeMode.Responsive` 选最近预设导致「拉高后大片空白」的问题。
- 参考 Apple HIG Widgets 与 iOS Stocks / Health：一个组件聚焦一个目的、大号主数字、克制强调色、11sp 最小可读字号、显示更新时间、圆角连续表面。
- 深色：石墨 #161B28→#07090E 渐变 + 午夜蓝/青绿微光 + 顶部玻璃描边；浅色：珍珠白→淡蓝灰 + 淡蓝/暖橙微光。玻璃面板仅用于分布/统计区，避免层层嵌套方块卡片。
- 所有布局按 `LocalSize` 精确分配高度并动态计算行数，超出时只显示 Top N，不裁切不溢出。
- 3×2 迷你布局把固定区域（顶栏/主数字/统计摘要/热力图标题/底部 5 段区间）先扣除，剩余高度全部分配给紧凑热力矩阵并设上限；高度不足时自动压缩或隐藏热力图，保证底部区间控件始终可点。

## 用量分布口径
- 数据来自 `GET /api/stats/summary` 的 `models[]`（按 tokens 降序）与 `overview.tokens`。
- 环形分布最多 5 段：占比 `< 4%` 的模型并入「其他」，头部模型最多 4 个 +「其他」；剩余部分始终归入「其他」，不并入第一名；仅剩一个扇区时画完整圆环；占比按 `tokens / totalTokens`。
- 配色：`w_chart_1..5` + `w_chart_other`（浅/深色各一套），与面板图表色系一致；热力图使用单色系 5 档 `w_heat_0..5`（0 = 无用量，浅/深色各一套）。
- 环图在 `provideGlance` 的 composition 中用 Canvas 生成 200px Bitmap（统一圆头胶囊分段 + 固定角间距 + 低对比度底轨），经 `ImageProvider(bitmap)` 渲染，无第三方图表库。

## 网络
明文 HTTP 仅经 `res/xml/network_security_config.xml` 对 `127.0.0.1` / `localhost` 放开，
**不使用全局 `usesCleartextTraffic`**。

## 鉴权（对照上游 `aimod-cc/agent2api` 3.7.x 源码与实机接口）
- `GET /api/panel/status`：`{data:{captchaEnabled, captchaProvider, registered, version, ...}}`（envelope 解包）。
- `GET /api/panel/captcha`：ALTCHA challenge 直出 JSON（`algorithm/challenge/maxnumber/salt/signature`）。
- `POST /api/panel/login?auth-mode=body` + `x-panel-auth-mode: body`：
  body `{username,password[,captcha]}` → `{data:{accessToken, refreshToken, expiresIn}}`。
- `POST /api/panel/refresh?auth-mode=body` + `x-panel-auth-mode: body` + `x-panel-refresh: <refreshToken>`：
  换取新双令牌并滚动保存；服务端 access TTL 2 小时、refresh TTL 30 天。
- 客户端缓存 access 到过期前 60 秒；到期或收到 `401 panel_login_required` 才续期重试一次；
  续期被拒则清除会话并显示「登录已过期」。所有续期用互斥锁串行，避免并发轮换触发重放检测。
- 错误解析兼容上游两种形状：`{"error":{"message","type"}}` 与
  `{"success":false,"error":"文本"}`（例如登录失败文案）。

## 统计字段映射（GET /api/stats/summary?range=…）
鉴权：`x-panel-token` + `Authorization: Bearer`；可选 `x-api-key`。
envelope 兼容 `{success:true,data:{…}}` 与直出对象。

| 用途 | 字段（上游 3.7.x 实际输出） |
|---|---|
| 预估费用 | `overview.costUsd`（USD；currency=cny 时 × 汇率） |
| 未匹配定价次数 | `overview.unpricedRequests` |
| 总请求 / 成功 | `overview.requests` / `overview.successful`（兼容 `overview.success`） |
| Token | `overview.tokens`（兼容 `overview.totalTokens`） |
| 活跃 / 连续 / 主力模型 | `overview.activeDays` / `overview.streak` / `overview.topModel.{model,tokens,percentage}` |
| 币种 / 汇率 | 顶层 `currency` / `exchangeRate` / `fx.rate` |
| 趋势（兼容保留） | `dailyTrend[].{date,tokens}`（仅 1 天时改用 `heatmap[].{date,tokens}` 最近 14 天） |
| 月度热力图 | `heatmap[].{date,tokens}`（固定 365 天、与 range 无关）截取当前自然月 `yyyy-MM` 写入 `monthDays[]`；无 `heatmap` 时退回 `dailyTrend[]`；UI 层补齐 1 号至月末，未来日期极淡占位 |
| 模型排行 | `models[].{label/model,totalTokens/requests/costUsd}`，客户端按 tokens 降序取前 5（另存 `modelCount` 用于「共 N 个模型」摘要） |

## 刷新与状态
- 周期任务：`WorkManager` unique periodic 15 分钟（KEEP 幂等）；首次登录、应用启动、Widget 启用时确保注册。
- 即时任务：unique one-time `REPLACE`，expedited 配额不足自动 fallback 普通任务；可携带 `priority_range` 作为优先拉取区间。
- 缓存状态：`configured / loading / needLogin / error / lastUpdated / rangeKey / 指标 / trend / monthDays / topModels`。
- DataStore 存储：旧配置 `base_url/port/username/configured`、新组件默认区间 `range`、每组件映射 `widget_ranges_json`、按区间缓存 `state_<range>`、全局外观 `widget_look`（graphite / liquid）与 `liquid_opacity`（60–100，默认 85）；`migrated_v6` 标记完成 v0.5→v0.6 迁移。
- `WidgetStateStore.readWidgetState` 仅读 DataStore 缓存；Widget 的 `provideGlance` 不联网，
  所有网络访问只在 `CoroutineWorker`（IO 线程）。
- `StatsWidgetReceiver.onUpdate` 在有 refreshToken 时补发一次即时刷新，保证首次添加到桌面后自动出数。
