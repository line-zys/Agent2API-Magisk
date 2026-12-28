# Agent2API Widget（android-widget/）

本机 Agent2API 网关的 Android 桌面 Widget 伴生 APK。**独立 Gradle 工程**，与 Magisk 模块壳/CI 完全解耦：
`build_module.py` 只打包 `src/` + `rootfs/`，不会触及本目录。

## 技术栈
- Jetpack Glance（`androidx.glance:glance-appwidget` 1.1.0，唯一 UI 框架；不引 Compose UI / 图表库）
  - Glance 的 `@Composable` 需要 **Compose 编译器插件**（`org.jetbrains.kotlin.plugin.compose`，仅编译器插件，非 UI 框架）
- Kotlin，minSdk 26，compileSdk/targetSdk 35
- WorkManager（周期 15min 保底 + 点击/手动 expedited 即时刷新，配额尽自动 fallback 普通）
- OkHttp + org.json；DataStore；Android Keystore AES-GCM
- 视觉：iOS「Stocks × Health」石墨玻璃风。渐变环境光底板、平滑面积趋势线、圆头环形占比图均由 Android Canvas 生成 Bitmap 后经 Glance `ImageProvider(Bitmap)` 显示（无第三方图表/图片库）

## 构建
需要 JDK 17+ 与 Android SDK（platform 35）。
```bash
cd android-widget
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew assembleDebug      # 产物 app/build/outputs/apk/debug/...
```
> 本仓库未提交 Gradle Wrapper 二进制；CI 使用 Gradle 8.7，本机可用 `gradle wrapper` 生成或直接用 8.7+ 的 `gradle assembleDebug`。

## 安装 / 添加到桌面（适配 6x6 桌面）
1. 安装 APK。
2. 打开「Agent2API Widget」应用，可直接点：
   - **添加看板 4×4（推荐）**：大字号 Token / 预估费用 + 6 段直达区间 + 圆环模型占比 + 模型列表；拉高后追加请求/成功率/活跃/连续统计条与 14 天趋势线；
   - **添加迷你 2×2**：超大字号 Token / 预估费用 + 区间切换，拉高自动补趋势线；
   - **添加横向 4×2**：大字号 Token / 费用 + Top 模型占比，拉高自动补趋势线与 6 段区间控件。
   HyperOS / MIUI 等若拦截自动添加，按页内手动步骤：长按桌面 → 添加小部件 →
   在「Agent2API 迷你 / 横向 / 看板」中任选添加到 6x6 桌面。
3. 首次配置：网关端口（首次会**自动探测 3065 / 52018**，均可改）+ 管理员用户名/密码 + 统计区间
   （今天 / 昨天 / 近 7 天 / 近 30 天 / 本月 / 全部）+ 可选网关 API Key。
   登录成功后仅用 Android Keystore（AES-GCM）加密保存 accessToken / refreshToken（含过期时刻），
   不保存明文密码。
4. 已配置后再次从桌面添加 Widget 时，配置页会提供「使用已保存登录，直接完成」，无需重输密码。

## 三个不同小组件与交互（v0.5.0 轻量动效与打磨）
| 小组件 | 默认尺寸 | 内容（按实际尺寸自适应，任意拉宽/拉高都不留大片空白） |
|---|---|---|
| Agent2API 迷你 | 2×2 | 品牌 + 刷新、大号 Token 数、预估费用、区间胶囊（点击循环切换）、请求次数；高度 ≥140dp 时追加趋势线 |
| Agent2API 横向 | 4×2（可拉宽到 6×2、拉高到 4×4+） | 矮横条：Token / 费用 + Top 2 模型条；较高时：玻璃面板 Top 模型（最多 5 条，行距自适应拉开 + 底部「共 N 个模型 · 更新时间」摘要）+ 活跃/连续/成功率摘要；高度 ≥232dp 追加趋势线 + 6 段直达区间控件 |
| Agent2API 看板 | 4×4（可拉宽到 6×4、拉高到 4×6） | 大号 Token / 费用 / 成功率 + 6 段直达区间 + 玻璃分布面板（圆环占比 + 模型列表，4×4 可见 Top 3）；≥286dp 追加 4 项统计条；≥345dp 追加 14 天趋势 |

### 交互与轻量动效（v0.5.0）
- 点击 Widget 主体 → 打开 `http://127.0.0.1:<port>/` 面板；所有可点区域带系统原生触摸涟漪。
- **乐观即时反馈**：点击右上角 ↻ 或切换区间时，先把加载态写入缓存并并行刷新三款组件，再入队网络任务。
  - 分段胶囊**立刻**切到新区间，不会再出现「旧区间仍高亮 + 新点击高亮」的双高亮；
  - 刷新按钮**立刻**变成原生 `CircularProgressIndicator` 转圈，底色切为强调色柔和底；
  - 看板/横向的更新状态文字立刻变为强调色「同步中…」，旧数据保留不闪 0；横向右侧面板底部摘要同步变为「同步中…」。
- 点击分段控件任一区间（今天 / 昨天 / 7天 / 30天 / 本月 / 全部）→ 直接选中并即时切换（`SetRangeCallback`）；迷你 / 矮横条上的区间胶囊点击循环切换（`CycleRangeCallback`）。
- **防旧结果覆盖**：Worker 落盘前校验当前区间，切走后的迟到旧结果直接丢弃；`REPLACE` 取消旧任务时不会误写失败态。
- 「重新登录」/「去配置」按钮直接打开配置页；登录过期时显示对应引导页而非空白/全 0。
- 刷新失败的旧数据仍保留，并在底部显示可读错误；不会静默清空。

> 说明：Android 桌面小组件运行在宿主进程的 `RemoteViews` 中，Glance 只能提交静态快照，无法在桌面播放 60fps 自定义动画或做数值滚动；
> 因此 v0.5.0 采用「乐观切换 + 原生 ProgressBar 转圈 + 系统涟漪 + 状态文字切换」的轻量交互方案，零额外耗电与稳定性风险。

### 设计要点
- 三个小组件统一使用 `SizeMode.Exact` 拿到宿主真实尺寸：彻底修复此前 `SizeMode.Responsive` 选最近预设导致「拉高后大片空白」的问题。
- 参考 Apple HIG Widgets 与 iOS Stocks / Health：一个组件聚焦一个目的、大号主数字、克制强调色、11sp 最小可读字号、显示更新时间、圆角连续表面。
- 深色：石墨 #161B28→#07090E 渐变 + 午夜蓝/青绿微光 + 顶部玻璃描边；浅色：珍珠白→淡蓝灰 + 淡蓝/暖橙微光。玻璃面板仅用于分布/统计区，避免层层嵌套方块卡片。
- 所有布局按 `LocalSize` 精确分配高度并动态计算行数，超出时只显示 Top N，不裁切不溢出。

## 用量分布口径
- 数据来自 `GET /api/stats/summary` 的 `models[]`（按 tokens 降序）与 `overview.tokens`。
- 环形分布最多 5 段：头部模型 + 若与总 Token 差额 ≥1% 则补「其他」；占比按 `tokens / totalTokens`。
- 配色：`w_chart_1..5` + `w_chart_other`（浅/深色各一套），与面板图表色系一致。
- 环图在 `provideGlance` 中用 Canvas 生成 320px Bitmap（圆头分段 + 底轨），经 `ImageProvider(bitmap)` 渲染，无第三方图表库。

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
| 趋势 | `dailyTrend[].{date,tokens}`（仅 1 天时改用 `heatmap[].{date,tokens}` 最近 14 天） |
| 模型排行 | `models[].{label/model,totalTokens/requests/costUsd}`，客户端按 tokens 降序取前 5（另存 `modelCount` 用于「共 N 个模型」摘要） |

## 刷新与状态
- 周期任务：`WorkManager` unique periodic 15 分钟（KEEP 幂等）；首次登录、应用启动、Widget 启用时确保注册。
- 即时任务：unique one-time `REPLACE`，expedited 配额不足自动 fallback 普通任务。
- 缓存状态：`configured / loading / needLogin / error / lastUpdated / rangeKey / 指标 / trend / topModels`。
- `WidgetStateStore.readState` 仅读 DataStore 缓存；Widget 的 `provideGlance` 不联网，
  所有网络访问只在 `CoroutineWorker`（IO 线程）。
- `StatsWidgetReceiver.onUpdate` 在有 refreshToken 时补发一次即时刷新，保证首次添加到桌面后自动出数。
