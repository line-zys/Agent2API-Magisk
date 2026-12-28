# Agent2API Widget（android-widget/）

本机 Agent2API 网关的 Android 桌面 Widget 伴生 APK。**独立 Gradle 工程**，与 Magisk 模块壳/CI 完全解耦：
`build_module.py` 只打包 `src/` + `rootfs/`，不会触及本目录。

## 技术栈
- Jetpack Glance（`androidx.glance:glance-appwidget` 1.1.0，唯一 UI 框架；不引 Compose UI / 图表库）
  - Glance 的 `@Composable` 需要 **Compose 编译器插件**（`org.jetbrains.kotlin.plugin.compose`，仅编译器插件，非 UI 框架）
- Kotlin，minSdk 26，compileSdk/targetSdk 35
- WorkManager（周期 15min 保底 + 点击/手动 expedited 即时刷新，配额尽自动 fallback 普通）
- OkHttp + org.json；DataStore；Android Keystore AES-GCM
- 趋势图：纯 Glance `Row`/`Box` 柱状条；用量分布环图用 Android Canvas 生成 Bitmap 后经 Glance `ImageProvider(Bitmap)` 显示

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
   - **添加看板 4×4（推荐）**：完整 KPI + 环形用量分布 + 模型列表 + 趋势；
   - **添加迷你 2×2**：超大字号 Token 与预估费用速览；
   - **添加横向 4×2**：KPI + 模型用量分布条。
   HyperOS / MIUI 等若拦截自动添加，按页内手动步骤：长按桌面 → 添加小部件 →
   在「Agent2API 迷你 / 横向 / 看板」中任选添加到 6x6 桌面。
3. 首次配置：网关端口（首次会**自动探测 3065 / 52018**，均可改）+ 管理员用户名/密码 + 统计区间
   （今天 / 昨天 / 近 7 天 / 近 30 天 / 本月 / 全部）+ 可选网关 API Key。
   登录成功后仅用 Android Keystore（AES-GCM）加密保存 accessToken / refreshToken（含过期时刻），
   不保存明文密码。
4. 已配置后再次从桌面添加 Widget 时，配置页会提供「使用已保存登录，直接完成」，无需重输密码。

## 三个不同小组件与交互
| 小组件 | 默认尺寸 | 内容（字号已按 6x6 桌面放大） |
|---|---|---|
| Agent2API 迷你 | 2×2 | 26–34sp 大号 Token 数、16–18sp 预估费用、请求次数、区间、刷新 |
| Agent2API 横向 | 4×2（可拉宽到 6×2） | 请求/Token/费用 + 用量分布条（模型名称、占比、比例条） |
| Agent2API 看板 | 4×4（可拉宽到 6×4） | 请求 / Token / 费用 / 成功率 KPI 卡片 + 环形用量分布 + 模型占比列表 + Token 趋势柱状条 |

- 内容会随实际 `LocalSize` 自适应：4x4 使用两行 KPI + 环形分布 + 模型列表；
  高度足够时追加 Token 趋势；6x4 自动放大环图、列表与趋势，不再出现原版底部大片空白。
- 点击 Widget 主体 → 打开 `http://127.0.0.1:<port>/` 面板。
- 点击右上角 ↻ → `ActionCallback` 即时刷新（expedited，失败 fallback 普通；刷新期间图标变转圈）。
- 点击区间标签（横向/看板）→ 在 今天 → 昨天 → 近 7 天 → 近 30 天 → 本月 → 全部 间循环切换并刷新。
- 「重新登录」/「去配置」按钮直接打开配置页；登录过期时显示对应引导页而非空白/全 0。
- 刷新失败的旧数据仍保留，并在底部显示可读错误；不会静默清空。

## 用量分布口径
- 数据来自 `GET /api/stats/summary` 的 `models[]`（按 tokens 降序）与 `overview.tokens`。
- 环形分布最多 5 段：头部模型 + 若与总 Token 差额 ≥1% 则补「其他」；占比按 `tokens / totalTokens`。
- 配色：`w_chart_1..5` + `w_chart_other`（浅/深色各一套），与面板图表色系一致。
- 环图在 `provideGlance` 中用 Canvas 生成 256px Bitmap，经 `ImageProvider(bitmap)` 渲染，无第三方图表库。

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
| 模型排行 | `models[].{label/model,totalTokens/requests/costUsd}`，客户端按 tokens 降序取前 5 |

## 刷新与状态
- 周期任务：`WorkManager` unique periodic 15 分钟（KEEP 幂等）；首次登录、应用启动、Widget 启用时确保注册。
- 即时任务：unique one-time `REPLACE`，expedited 配额不足自动 fallback 普通任务。
- 缓存状态：`configured / loading / needLogin / error / lastUpdated / rangeKey / 指标 / trend / topModels`。
- `WidgetStateStore.readState` 仅读 DataStore 缓存；Widget 的 `provideGlance` 不联网，
  所有网络访问只在 `CoroutineWorker`（IO 线程）。
- `StatsWidgetReceiver.onUpdate` 在有 refreshToken 时补发一次即时刷新，保证首次添加到桌面后自动出数。
