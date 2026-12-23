# QWEN.md — clipguard

## 项目概览

**ClipGuard**:一个基于 Shizuku 的 Android 应用,用「白名单」方式管理各应用的剪贴板读取权限(不拦截写入)。

- 语言/UI:Kotlin + Jetpack Compose(Material3)
- 包名 / namespace:`run.lomoalbert.clipguard`
- minSdk 29(Android 10)· targetSdk 36 · compileSdk 37 + compileSdkMinor 2
- 关键依赖:Shizuku API 13.1.5(`dev.rikka.shizuku:api` / `provider`)

## 核心机制(已对照 AOSP 源码核实)

剪贴板权限控制走 **appops**,不是 hook:

1. `AppOpsManager` 中存在 `OP_READ_CLIPBOARD`(`OPSTR_READ_CLIPBOARD = "android:read_clipboard"`)与 `OP_WRITE_CLIPBOARD`,默认 mode 均为 `MODE_ALLOWED`,Android 9 起各版本均有。
2. `ClipboardService.clipboardAccessAllowed()` 的最后一道门禁(`frameworks/base/services/core/java/com/android/server/clipboard/ClipboardService.java`):
   ```java
   return appOpsResult == AppOpsManager.MODE_ALLOWED;
   ```
   - 设为 `ignore`(或 `deny`/`error`)后:**读**返回 `null`(静默),**写**被静默丢弃(`setPrimaryClip` 直接 return,不抛异常),`hasPrimaryClip` 返回 `false`
   - 门禁位于焦点/IME/自动填充豁免检查**之后**,因此即使 App 在前台也会被拦
   - **本项目只拦截 `READ_CLIPBOARD`,完全不操作写权限**:写被拦会让非白名单应用点「复制」时剪贴板不更新,进而 Gboard 剪贴板建议条不出现、粘贴粘出旧内容
3. shell(uid 2000)可设置 appop(`adb shell appops set` 标准能力),无需 root。Shizuku 以 shell/root 身份运行 → 等价可行。mode 持久化在 `appops.xml`,**重启后仍生效**。
4. **CLI 语法**:`appops set <精确包名> READ_CLIPBOARD ignore|allow`
   - 不支持通配符,也没有 `package:` 前缀(`package:com.xxx` 是 `pm list packages` 的**输出**格式,不能反向用作输入)
   - 只接受精确包名或 `--uid <uid>`
   - **放行/恢复必须写 `allow`,不能写 `default`**:CLI 把 `default` 解析为 `MODE_DEFAULT(3)` 存入 package 覆盖项,而 `noteOp` 只认 `MODE_ALLOWED(0)`,显式 `default` 记录反而会被拒(日志里会记 Reject)。`READ_CLIPBOARD` 默认模式就是 `MODE_ALLOWED`,写 `allow` 时 `setPackageMode` 发现 `mode == opToDefaultMode(op)` 会删掉该记录,回到干净的默认状态
5. **新装应用默认 mode=ALLOWED**,不补规则就会绕过白名单 → `PackageChangeReceiver` 监听 `PACKAGE_ADDED/REMOVED/REPLACED` 重新下发。

## Shizuku 接入要点(踩过的坑)

- **`Shizuku.newProcess` 在 13.1.5 中已是 private**(javap 验证),官方唯一路径是 **UserService + AIDL**。
- AIDL:`app/src/main/aidl/.../shizuku/IShellService.aidl`
  - `void destroy() = 16777114;` 是 Shizuku 服务器保留的事务码,**勿改勿复用**
  - `String exec(String command) = 1;` 在 shell/root 进程中 `sh -c` 执行,返回 `exit=<code>\n<输出>`
- `ShellService`(继承 `IShellService.Stub()`):
  - **不要**在 AndroidManifest 中声明 `<service>`,Shizuku 服务器按类名直接加载(与官方 demo 一致)
  - 必须由 R8 保留:`proguard-rules.pro` 已加 keep 规则
- Manifest 必需:`ShizukuProvider` 声明(`authorities="${applicationId}.shizuku"`, `permission=INTERACT_ACROSS_USERS_FULL`)
- 权限流程:`Shizuku.checkSelfPermission() == PERMISSION_GRANTED` → 否则 `Shizuku.requestPermission(code)` + 监听 `OnRequestPermissionResultListener`
- 状态判断顺序:`!Shizuku.pingBinder()` → `Shizuku.isPreV11()` → `checkSelfPermission()` → `Shizuku.getUid()`(0 = root,2000 = adb)
- Shizuku API 13.1.0+ 要求:**minSdk ≥ 23 时必须启用 coreLibraryDesugaring**(已在 `app/build.gradle.kts` 配好)
- **`UserServiceArgs` 必须调 `.processNameSuffix("service")`**,否则 `bindUserService` 抛 `NullPointerException: process name suffix must not be null`
- `.version(...)` 用 APK 的 `lastUpdateTime`:每次重装都能让服务器销毁旧 UserService 并重启,避免加载旧代码(`VERSION_CODE` 开发期不变,服务不会重启)
- Shizuku v13+ 支持 `UserService(Context)` 构造器(`createPackageContextAsUser` 的 Context);`ShellService` 用 `@JvmOverloads constructor(private val context: Context? = null)` 同时保留无参构造。旧版 Shizuku 拿不到 Context → 回读返回空串 → UI 显示 `—`
- AIDL 第二个方法 `String[] getClipboardModes(in String[] packages, in int[] uids)`:服务内用 `AppOpsManager.unsafeCheckOpNoThrow` 一次 binder 调用批量读模式(128 个包约 80ms),元素为 `<readMode>` 单个整数字符串
  - **必须传 OPSTR 全名** `android:read_clipboard`;传短名 `READ_CLIPBOARD` 会抛 `Unknown operation string`(appops CLI 的短名是回退到 `strDebugOpToOp` 才认的)

## 项目结构

```
app/src/main/java/run/lomoalbert/clipguard/
├── MainActivity.kt                  # Compose 入口,enableEdgeToEdge + by viewModels;onResume 时触发刷新
├── ui/
│   ├── MainViewModel.kt             # 状态(应用列表/策略/Shizuku 状态/实际状态回读)+ 监听器生命周期
│   ├── Theme.kt                     # ClipGuardTheme:跟随系统深浅色选 Material3 配色
│   └── MainScreen.kt                # 单页 UI:状态卡片、总开关、正则过滤(预设 Chip)+ 批量允许/取消、应用列表(右侧实际状态+待应用)、购物车角标(待生效数)与待生效清单弹窗、应用规则按钮
├── shizuku/
│   ├── ShellService.kt              # UserService 实现(exec 的 sh -c 执行 + getClipboardModes 批量读 appop 模式)
│   └── ShizukuClient.kt             # 状态/授权/绑定 UserService/执行命令/批量回读模式
├── policy/
│   ├── Policy.kt                    # 策略模型(enabled + whitelist)
│   ├── PolicyStore.kt               # filesDir/policy.json 持久化
│   ├── AppRepository.kt             # 枚举已安装应用 + 系统/受保护标记 + uid
│   ├── ClipboardPolicy.kt           # 由策略生成 READ_CLIPBOARD appops 脚本 + 模式解析辅助(isBlockedMode/parseReadMode/isClipboardBlocked)
│   └── PolicyApplier.kt             # 加载→枚举→回读实际状态→仅对待生效应用生成脚本→执行→汇总(UI 与广播共用)
└── receiver/
    └── PackageChangeReceiver.kt     # 包变更时重新下发白名单
app/src/main/aidl/.../shizuku/IShellService.aidl
```

## 白名单语义与安全边界

- **白名单 = 允许读取剪贴板的应用名单**:`enabled=true` 时,「范围内」且不在白名单中的应用的 `READ_CLIPBOARD` → `ignore`;白名单内 → `allow`(清除覆盖记录);写权限不管理(复制始终可用)
- **Gboard 等输入法不在列表里是设计如此**(`isProtected` → 不参与拦截),它读剪贴板一直放行;若复制后没出现键盘剪贴板建议,先看复制来源 App 是否在白名单/是否曾被旧版本拦写
- **范围(scope)= 用户安装的应用 + 预装但被更新过的应用**(`SYSTEM` 且带 `UPDATED_SYSTEM_APP`,如 Chrome/GMS/YouTube/Photos 等——Pixel 上大多数常用 Google 应用属于此类);仅**纯系统应用**(`FLAG_SYSTEM` 且未更新,如 Settings/SystemUI)排除
- **受保护应用(永不拦截)**:
  - 本应用自身
  - 默认输入法(`Settings.Secure.DEFAULT_INPUT_METHOD`)——拦截它会导致全机粘贴瘫痪
  - 所有提供 `android.view.InputMethod` / `android.service.autofill.AutofillService` / `android.view.contentcapture.ContentCaptureService` 服务的应用(含用户安装的第三方输入法)
- 策略持久化:`filesDir/policy.json`,格式 `{"version":1,"enabled":true,"whitelist":[...]}`;损坏时回退默认策略
- Manifest 声明 `QUERY_ALL_PACKAGES`(枚举全部应用供白名单 UI 使用;侧载工具可接受,上架 Google Play 需重新评估)

## 主题(踩过的坑)

- Manifest 的 `Theme.ClipGuard` 必须继承 `android:Theme.DeviceDefault.DayNight`(不能是 `DeviceDefault`,后者在原生 Android 上恒为**深色**窗口背景)
- Compose 侧 `ClipGuardTheme` 用 `isSystemInDarkTheme()` 选 `darkColorScheme()`/`lightColorScheme()`,并用 `Surface(color = colorScheme.background)` 铺底——两侧必须保持一致,否则出现"暗底黑字"对比度事故
- `MainActivity` 调 `enableEdgeToEdge()`:targetSdk 35+ 强制 edge-to-edge,状态栏/导航栏图标明暗由系统随深浅色自动匹配
- 验证方法:`adb shell cmd uimode night yes|no` 切换系统深浅色后截图对比(验证完记得恢复 `no`)

## 过滤与预设正则

- `MainScreen.kt` 顶部 `PRESET_FILTERS` 常量存放预设正则 Chip(点选填入过滤框,再点取消);当前预设:`^com\.android\.`、`^com\.google\.`、`^android\.`(改预设直接改这个列表)
- 过滤框按 Java 正则匹配 `packageName` **或** 应用 label;正则写错会显示「无效的正则表达式」
- 有过滤条件时出现「匹配 N 个」+「全部允许/全部取消」按钮,调用 `MainViewModel.setManyInWhitelist()` 批量写白名单

## 实际状态回读 / 待生效

- 列表右侧显示的是**设备实际 appop 状态**(`允许`/`拦截`/`—`),不是勾选状态;期望状态(策略)与实际情况不一致时,该行额外显示「待应用」
- 回读走 `IShellService.getClipboardModes`(UserService 内 `AppOpsManager.unsafeCheckOpNoThrow` 一次 binder 调用查完 128 个包,约 80ms);只有 `MODE_ALLOWED(0)` 算放行,`ignore`/`deny`/显式 `default(3)` 都算拦截(`ClipboardPolicy.isBlockedMode`)
- 回读触发时机:
  - 应用启动/回到前台:`MainActivity.onResume` → `MainViewModel.onScreenResumed()` → `reloadAppsAndStates()`(重载应用清单 + 回读状态)
  - Shizuku 状态变为 Ready(绑定/授权成功)时
  - 点「应用规则」完成后
  - 状态行右侧「刷新状态」按钮手动触发
- **购物车图标**(「应用规则」按钮左侧):角标显示待生效改动数(`pendingApps.size`),点击弹出「待生效改动」清单(显示每个应用 `允许 → 拦截` / `拦截 → 允许` 的方向)
- **`PolicyApplier.apply` 只对待生效应用下发**:先用 `ShizukuClient.clipboardModes` 回读,筛出「期望 ≠ 实际」的包再生成脚本;回读失败或状态未知时回退为全量下发。每个待生效应用只下发 1 条 `READ_CLIPBOARD` 命令

## 构建与运行

```bash
./gradlew :app:assembleDebug        # 已验证构建成功,产物 app/build/outputs/apk/debug/app-debug.apk
```

- **本机环境**:JDK 27(仅 java-27-openjdk)、Android SDK 位于 `~/Android/Sdk`(已装 platforms;android-35/36/37.2, build-tools 34/35/36)、Gradle 9.9.4(wrapper)
- **网络**:本网络 GitHub 不可达,`gradle/wrapper/gradle-wrapper.properties` 的 `distributionUrl` 已指向腾讯镜像 `https://mirrors.cloud.tencent.com/gradle/gradle-9.9.4-bin.zip`;`dl.google.com` 与 `repo1.maven.org` 可直连,`settings.gradle.kts` 用 `google()` + `mavenCentral()` 即可
- `local.properties`(已 gitignore)含 `sdk.dir=/home/lomoalbert/Android/Sdk`
- **已真机验证**(Pixel 10a,Android 17 / API 37,Shizuku 13.6.0,ADB shell 模式):UserService 绑定、`appops set` 生效、状态回读与设备一致、仅对 1 个待生效应用下发 2 条命令
- adb 调试小贴士:
  - 锁屏/息屏时 `adb shell input keyevent KEYCODE_WAKEUP` + `adb shell wm dismiss-keyguard` 可解锁
  - 截图用 `adb shell screencap -p /sdcard/shot.png` 再 `adb pull`;直接 `adb exec-out screencap` 在有通知/锁屏时可能拿到黑图
  - `adb shell input tap X Y` 的坐标是设备像素(截图若被缩放需换算)

## 版本与 AGP 9 注意事项

| 组件 | 版本 |
|---|---|
| AGP | 9.5.3 |
| Gradle | 9.9.4 |
| Kotlin (KGP) | 2.5.0 |
| Compose BOM | 2026.12.00 |
| Compose compiler plugin | 2.5.0(`org.jetbrains.kotlin.plugin.compose`) |
| activity-compose | 1.13.1 |
| lifecycle | 2.11.1 |
| coroutines | 1.11.0 |
| desugar_jdk_libs | 2.1.5 |

**AGP 9 退出的两个开关**(`gradle.properties`,每次构建会有 deprecation 警告,属预期):

```properties
android.builtInKotlin=false   # 用经典 KGP,不用 AGP 内置 Kotlin
android.newDsl=false          # 用传统 android {} DSL,不用新 DSL
```

- 这两个开关**将在 AGP 10 移除**,届时必须迁移到内置 Kotlin / 新 DSL(相关文档:developer.android.com AGP 9 release notes)
- 构建时会出现弃用警告(`'fun Project.android(...)' is deprecated` 与 KGP plugin 警告),可用 `android.sync.suppressAgpWarnings=DEPRECATED_DSL` 静默,但保留警告有迁移提示作用
- **compileSdk 需要次版本写法**:Compose BOM 2026.12(ui 1.13.1)要求 compileSdk ≥ 37.1;AGP 9 DSL 写法为:
  ```kotlin
  compileSdk = 37
  compileSdkMinor = 2
  ```
  对应平台包 `platforms;android-37.2`(`sdkmanager` 安装)

## 已知限制 / TODO

- [ ] 真机验证(见上);优先补 `appops get` 回读校验 UI 显示
- [ ] 多用户/工作资料/应用分身的 appops 需按 `--user` 分别处理(当前只作用于当前用户)
- [ ] 未实现 UserService `unbindUserService` 生命周期管理(目前每处 apply 新建 `ShizukuClient` 绑定连接)
- [ ] 应用规则时逐条 appops 命令失败时无逐条结果(只做了输出行启发式匹配)
- [ ] UI 文案中文硬编码在 `MainScreen.kt`(有 TODO 注释),未迁移 strings.xml / i18n
- [ ] 图标用系统默认 `sym_def_app_icon`,release 仍是 `isMinifyEnabled=false`(启用 R8 时确认 proguard keep 规则)
- [ ] `PolicyStore.save` 在调用方线程同步写文件(文件很小,暂可接受)

## 编码约定

- 代码注释用中文;Kotlin 4 空格缩进;Compose 纯函数式 UI,状态集中 `MainViewModel`
- 与用户交流使用简体中文
- 改动后跑 `./gradlew :app:assembleDebug` 验证;APK 产出在 `app/build/outputs/apk/debug/`
