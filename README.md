# ClipGuard · 剪贴板权限白名单

基于 [Shizuku](https://github.com/RikkaApps/Shizuku) 的 Android 小工具：用「白名单」方式管理各应用的剪贴板读取权限。

![界面截图](docs/screenshot.png)

## 下载

到 [Releases](https://github.com/lomoalbert/clipguard/releases/latest) 页面下载最新 `app-release.apk` 安装。

> 如果之前装过 debug 版（签名不同），需要先卸载再安装 release 版。

## 功能

- **白名单管理**：名单外的应用读取剪贴板会被静默拦截，名单内的应用保持系统默认（允许）；写入不拦截，任何应用都能正常复制
- **真实状态回读**：列表右侧显示设备上的实际权限状态（`允许` / `拦截`），与期望不一致时标「待应用」
- **正则过滤**：过滤框支持正则（匹配包名或应用名），内置预设 Chip：`^com\.android\.`、`^com\.google\.`、`^android\.`
- **批量勾选**：过滤后支持「全部允许 / 全部取消」
- **待生效清单**：购物车图标角标显示待生效改动数，点击弹出改动清单（`允许 → 拦截` / `拦截 → 允许`）
- **只下发待生效应用**：应用规则前先回读实际模式，仅对不一致的应用下发命令
- **自动刷新**：应用启动 / 回到前台时重载应用清单并回读状态
- **内置保护**：纯系统应用、输入法、自动填充、内容抓取服务、本应用永不拦截
- **包变更监听**：新装 / 卸载 / 更新应用后自动重新下发规则（需 Shizuku 就绪）
- 跟随系统深浅色主题

## 原理

Android 的 `ClipboardService.clipboardAccessAllowed()` 把 appops 作为剪贴板读写的最终门禁：

```java
return appOpsResult == AppOpsManager.MODE_ALLOWED;
```

所以只要把某应用的 `READ_CLIPBOARD` appop 设为 `ignore`，它读剪贴板就返回 `null`；恢复放行用 `allow`（不用 `default`——显式 `default` 会存入 `MODE_DEFAULT`，而门禁只认 `MODE_ALLOWED`，反而会被拒；写 `allow` 会清掉覆盖记录，回到默认允许）。

本应用只拦截读取，不拦截写入（复制始终可用）：拦截写入会让非白名单应用里点「复制」被静默丢弃，剪贴板不更新，输入法的剪贴板建议条也不会出现。

本应用通过 Shizuku 的 UserService（以 shell / root 身份运行）执行 `appops set` 下发规则，并通过 `AppOpsManager.unsafeCheckOpNoThrow` 批量回读实际模式。

更多实现细节与踩坑记录（Shizuku API 细节、AGP 9 配置等）见 [QWEN.md](QWEN.md)。

## 要求

- Android 10+（minSdk 29）；已在 Pixel 10a / Android 17 实测
- 安装并运行 [Shizuku](https://shizuku.rikka.app/)（v11+；v13+ 才能回读实际状态），并授予本应用权限

## 使用

1. 启动 Shizuku（无线调试或 root）
2. 打开 ClipGuard，点「去授权」允许 Shizuku 权限
3. 勾选允许读取剪贴板的应用（或用正则 / 预设 Chip 过滤后批量勾选）
4. 点「应用规则」；购物车角标表示待生效改动数

## 构建

```bash
./gradlew :app:assembleDebug     # 产物在 app/build/outputs/apk/debug/
./gradlew :app:assembleRelease   # release 产物在 app/build/outputs/apk/release/app-release.apk
```

- 工具链：JDK 17+、Android SDK `platforms;android-37.2`（`compileSdk = 37` + `compileSdkMinor = 2`）
- Gradle 9.9.4 / AGP 9.5.3 / Kotlin 2.5.0 / Compose BOM 2026.12.00
- `gradle/wrapper/gradle-wrapper.properties` 的 `distributionUrl` 指向腾讯镜像（国内网络）；海外可改回 `https://services.gradle.org/distributions/gradle-9.9.4-bin.zip`
- release 构建启用 R8（`isMinifyEnabled` + `isShrinkResources`），`app/proguard-rules.pro` 保留 Shizuku UserService 与 AIDL 类
- release 签名从项目根目录的 `keystore.properties` 读取（`storeFile` / `storePassword` / `keyAlias` / `keyPassword`），该文件与 `keystore/` 目录已 `.gitignore`，不入库；没有 `keystore.properties` 时 release 产物为未签名 APK

## 注意事项

- 拦截是静默的：被拦应用会读到空剪贴板，不会报错
- 不要拦截默认输入法（会导致全机粘贴瘫痪）——已内置保护
- 仅作用于当前用户；多用户 / 分身 / 工作资料暂不支持
- 声明了 `QUERY_ALL_PACKAGES` 权限（枚举应用用于白名单 UI），侧载分发使用
