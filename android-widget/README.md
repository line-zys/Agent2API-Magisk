# Agent2API Widget（android-widget/）

本机 Agent2API 网关的 Android 桌面 Widget 伴生 APK。**独立 Gradle 工程**，与 Magisk 模块壳/CI 完全解耦：
`build_module.py` 只打包 `src/` + `rootfs/`，不会触及本目录。

## 技术栈
- Jetpack Glance（`androidx.glance:glance-appwidget`，唯一 UI 框架；不引 Compose UI / 图表库）
  - 注：Glance 的 `@Composable` 需要 **Compose 编译器插件**（`org.jetbrains.kotlin.plugin.compose`，
    仅编译器插件，非 UI 框架），已在 `build.gradle.kts` 应用。
- Kotlin，minSdk 26，compileSdk/targetSdk 35
- WorkManager（周期 15min 保底 + 点击/手动 expedited 即时刷新，配额尽自动 fallback 普通）
- OkHttp + org.json；DataStore；Android Keystore AES-GCM
- 趋势图：纯 Glance `Row`/`Box` 柱状条（无 Bitmap/Canvas/ImageProvider）

## 构建
需要 JDK 17+ 与 Android SDK（platform 35）。
```bash
cd android-widget
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew assembleDebug      # 产物 app/build/outputs/apk/debug/...
```
> 本仓库未提交 Gradle Wrapper 二进制；首次可用本机 Gradle 8.7+ 执行 `gradle wrapper` 生成，
> 或直接用 `gradle assembleDebug`。

## 安装 / 添加到桌面
1. 安装 APK。
2. 打开「Agent2API Widget」应用 → 「尝试自动添加」；
   HyperOS / MIUI 等若拦截自动添加，按页内手动步骤：长按桌面 → 添加小部件 → Agent2API Widget。
3. 首次配置：端口（预填 **3065**，备选 **52018**，支持自定义）+ 管理员用户名/密码。
   登录成功后仅加密保存 **refreshToken**（Keystore），不长期明文存密码。

## 交互
- 点击 Widget 主体 → 打开 `http://127.0.0.1:<port>/` 面板。
- 右上角 ⟳ → ActionCallback 触发即时刷新（expedited，失败 fallback 普通，不静默）。
- 2x2 / 4x2 两套响应式布局；小尺寸隐藏趋势/排行/副标。

## 网络
明文 HTTP 仅经 `res/xml/network_security_config.xml` 对 `127.0.0.1` / `localhost` 放开，
**不使用全局 `usesCleartextTraffic`**。

## 统计字段映射（GET /api/stats/summary?range=…）
鉴权：`x-panel-token` + `Authorization: Bearer`（面板会话）。`x-api-key` 为可选高级项。
envelope 兼容 `{data:{…}}` 与直出。

| 用途 | 字段 |
|---|---|
| 预估费用 | `overview.costUsd`（USD；cny 时 ×`exchangeRate`） |
| 未匹配定价次数 | `overview.unpricedRequests` |
| 总请求 / 成功 / Token | `overview.requests` / `successful` / `tokens` |
| 活跃 / 连续 / 主力模型 | `overview.activeDays` / `streak` / `topModel.model` |
| 币种 / 汇率 | 顶层 `currency` / `exchangeRate` / `fx.rate` |
| 趋势 | `dailyTrend[].{date,tokens,requests}` |
| 模型排行 | `models[].{label/model,totalTokens,requests,costUsd}` |

## 验证码（ALTCHA）
口径：**默认开**（模块 `env CAPTCHA_ENABLED=0` 未被 `service.sh` export 进网关），
可在面板关闭或修 `service.sh` export 解决。Widget 内置 ALTCHA 求解器，但
`PanelAuthManager` 先查 `/api/panel/status`，`captchaEnabled=false` 时跳过求解。

## 待确认（实机/live JSON 核对）
1. 仅 `x-panel-token`（不带 x-api-key）能否访问 summary；不行则启用配置里的网关 Key。
2. 续期是否仅需 `x-panel-refresh`（当前按“只存 refreshToken”约束仅带它；若需 access 再议）。
3. HTTP 顶层是否含 `heatmap/clientIps/buckets` 等桌面桥字段；`overview.successRate` 是否服务端下发。
4. login/refresh 响应 envelope 与 token 有效期/滚动策略。