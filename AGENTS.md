# tv-controller

WinUI 3 桌面遥控器，控制 TCL 55G60E 电视（192.168.3.126）。主按钮可切换打开 B站 / YouTube / 电视（从「小程序待机」唤醒），另有关机（进入「小程序待机」）、返回、主页、音量、静音。

## 技术栈

- WinUI 3 via `Microsoft.WindowsAppSDK` 2.7.0（开源 UI 仓库：microsoft/microsoft-ui-xaml）
- .NET 10，TFM `net10.0-windows10.0.26100.0`
- 两种发布方式：默认未打包（便于 `dotnet run` 调试），`-p:UseMsix=true` 时产出单项目 MSIX
- MSIX 为依赖框架模式（`WindowsAppSDKSelfContained=false`），包约 28 MB；清单自动注入 WindowsAppRuntime.2 / VCLibs 依赖
- 单窗口，无 MVVM 框架，逻辑集中在 `TvPower.cs`

## 构建与运行

```powershell
dotnet build -c Debug -p:Platform=x64
dotnet run -c Debug -p:Platform=x64
```

输出：`bin\x64\Debug\net10.0-windows10.0.26100.0\win-x64\TvController.exe`

`-p:Platform=x64` 必须带，否则 WinUI 目标会报平台不支持。首次 restore 约 9 分钟（下载 WinAppSDK 包），之后增量构建约 10 秒。

发布单文件 exe（自包含，约 300 MB，启动需解压原生库）：

```powershell
dotnet publish -c Release -p:Platform=x64 -p:EnableMsixTooling=true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o "$env:TEMP\tvc-publish"
```

`EnableMsixTooling=true` 不能省，否则报 "PublishSingleFile requires EnableMsixTooling for embedded resources.pri"。

发布 MSIX（依赖框架，约 28 MB）：

```powershell
dotnet publish -c Release -p:Platform=x64 -p:UseMsix=true -o "$env:TEMP\tvc-msix"
```

产物在 `AppPackages\TvController_1.0.0.0_x64_Test\`，包含：
- `TvController_1.0.0.0_x64.msix`（已用 `cert\TvController.pfx` 签名）
- `Dependencies\x64\Microsoft.WindowsAppRuntime.2.msix`（运行库依赖）
- `Add-AppDevPackage.ps1` / `Install.ps1`（VS 自动生成）

发布给他人时用 `install\Install.ps1` 一键安装（信任证书 + 装运行库 + 装应用），随 GitHub Release 的 `TvController-msix.zip` 一起分发。

证书：自签名 `CN=TvController Publisher`，有效期 10 年，密码 `tvcontroller-msix` 写在 csproj 的 MSIX 属性组里。重建证书运行 `cert\create-cert.ps1`，需同步更新 csproj 里的 `PackageCertificateThumbprint`。自签名证书必须让对方信任后才能安装——这是免费分发的固有限制。

注意：publish 输出目录**不要放在项目目录内**（如 `-o publish-single`）。项目默认项会把上一次的产物当内容打进新 bundle，exe 会逐次膨胀。csproj 里已用 `DefaultItemExcludes` 排除 `publish-single\**`、`dist\**`、`dist-msix\**`、`AppPackages\**` 兜底。

产物放在 `dist\TvController.exe`，桌面快捷方式「电视遥控.lnk」指向它。改动代码后重新发布并把 exe 复制过去即可。首次启动会解压原生库到临时目录，比后续启动慢几秒。

## Android 版

`android/` 下是 Kotlin 手机遥控器，用 kadb 直连电视，功能与桌面版对齐。CI（`.github/workflows/android.yml`）每次 push 构建 release APK 发到固定 `latest` Release（prerelease），文件名 `TvController.apk`。

本地编译验证（不要本地 assemble release APK，产物一律由 CI 出）：

```powershell
& "D:\code\tv-controller\android\gradlew.bat" -p "D:\code\tv-controller\android" :app:compileDebugKotlin --no-daemon
```

- 工具链：Gradle 9.9.2 / AGP 9.5.0 / Kotlin 2.4.21 / compileSdk 37；`gradle.properties` 里 `android.builtInKotlin=false`、`android.newDsl=false` 是 AGP 9 的临时 opt-out。
- 版本号：CI 用 `-PversionCodeOverride=$run_number -PversionNameOverride=1.1.$run_number` 注入，`build.gradle.kts` 读这两个属性；本地默认 2 / 1.1。`run_number` 单调递增，保证更新检测能判断新旧。

### Android 17 本地网络权限（关键）

- `targetSdk=37` 的应用在 Android 17 上**默认被禁止访问局域网 TCP/UDP**（socket SYN 被系统静默丢弃，表现为连接超时，`/proc/net/tcp6` 里长期 `SYN_SENT`，电视端收不到包）。必须用 `ACCESS_LOCAL_NETWORK` 运行时权限（属于 `NEARBY_DEVICES` 权限组）。
- `AndroidManifest.xml` 声明 `android.permission.ACCESS_LOCAL_NETWORK`；`MainActivity` 在 `onResume` 首次进入时主动申请，并在点击按钮前兜底检查；未授权时请求权限并在回调里继续执行 `pendingAction`，拒绝则显示中文提示引导去系统设置。低版本 `Build.VERSION.SDK_INT < 37` 直接放行。
- 排查此类"PC 正常、手机 App 连不上电视"时，先核对 `targetSdk` 与本地网络权限，再看密钥/ADB 授权；Android 17 上 `adb shell pm grant` 对 shell 也不可用（缺 `GRANT_RUNTIME_PERMISSIONS`），必须装带该权限声明的新包。

### 更新检测（参考 bdFun）

- `UpdateChecker.kt`：冷启动读 latest Release 附件 `update.json`（CDN 路径 `releases/download/latest/update.json?t=<时间戳>`，绕开缓存），解析 `versionCode` / `versionName` 与本地比较；24 小时节流，仅成功才写 `last_check`，DEBUG 包不自动检查（手动按钮仍可用）。`UpdateInfo.releaseUrl` 固定为本仓库 `releases/latest`，不在 App 内下载。
- **不要用 api.github.com 检查更新**：未认证请求限流 60 次/小时，手机走共享代理出口极易 403（`X-RateLimit-Remaining: 0`）。Release 附件走 CDN 不限流。CI 在 `android.yml` 里生成 `update.json` 并随 APK 一起发布到 `latest` Release，改版本号逻辑时两边要同步。
- `MainActivity.kt`：冷启动自动检查（force=false）。发现新版本弹窗；主界面不再放检查更新按钮。
- `SettingsActivity.kt`：主界面标题栏「设置」按钮进入；显示 `versionName (versionCode)`（从 PackageManager 读），「检测更新」按钮强制检查（force=true，忽略节流），结果在页面内显示。
- `UpdatePrompt.kt`：共用弹窗逻辑（稍后 / 前往下载），点「前往下载」用 `ACTION_VIEW` 打开浏览器到 GitHub `releases/latest`，由用户在网页上下载安装（不用 App 内 `DownloadManager`）。MainActivity 与 SettingsActivity 都调它。
- 布局适配阔折叠/平板（主界面）：`layout/activity_main.xml` 窄屏上按钮下日志；`layout-w720dp/activity_main.xml` 宽屏左按钮右日志。两者共用 `panel_controls.xml` / `panel_log.xml`，按钮和日志只改这两个文件。按钮高度在 `values/dimens.xml`（矮屏，如外屏、横屏）与 `values-h560dp/dimens.xml` 两套。
- `LinearLayout` 不支持 `android:maxWidth`（写了也不生效），别用它限宽。宽屏限宽用 `layout-w720dp` 变体：设置页内容在 `panel_settings.xml`，`layout-w720dp/activity_settings.xml` 把它限宽 `settings_content_width`（480dp）并居中。
- targetSdk 37 强制全面屏：两个 Activity 都用 `enableEdgeToEdge()` + 根布局 `padForSystemBars()`（`Insets.kt`）留出状态栏/导航栏/挖孔。主题无 ActionBar：AppCompat 的 ActionBar 在强制全面屏下会盖住内容（设置页标题曾被挡住），设置页返回走系统返回手势/键。
- 折叠/展开不重建 MainActivity（manifest `configChanges`），在 `onConfigurationChanged` 里重新 `setContentView` 选新布局，日志和执行中的操作都保留。`TvClient` 在 IO 线程写日志，`appendLog` 必须切主线程。
- CI 必须在 `latest` Release 附带 `update.json`，内含 `versionCode` / `versionName` / `notes`，客户端依赖它判断版本；Release body 里的 `VERSION_CODE=` / `VERSION_NAME=` 仅作人可读记录，改动时需同步。
- 发布渠道：固定 tag `latest`（APK）/ `latest-exe` / `latest-msix` 原地覆盖供直接下载和更新检测；每次 push 另发带版本的 Release（`v1.1.<run>-android` / `-windows`），让列表能看出新版本。两个 workflow 的 `run_number` 独立计数，版本号不同是正常的。
- CI 构建 MSIX 前必须执行 `Import-PfxCertificate` 把 `cert/TvController.pfx` 导入 `Cert:\CurrentUser\My`。csproj 指定了 `PackageCertificateThumbprint`，MSBuild 按指纹从证书存储找证书；CI runner 是干净环境，不导入就会静默产出未签名包（警告 APPX0102/0105/0107，构建仍"成功"但装不上）。本机因证书已导入所以验证不出这个问题。

## 图标

- `Assets\app.ico`（多尺寸 16–256，PNG 帧）。由 `Assets\make-icon.ps1` 生成，改设计后重跑即可。绘图函数抽在 `Assets\make-icon-functions.ps1`，供两个脚本共用。
- MSIX 磁贴图标：`Assets\StoreLogo.png` / `Square44x44Logo.png` / `Square150x150Logo.png` / `Wide310x150Logo.png` / `SplashScreen.png`，由 `Assets\make-msix-assets.ps1` 生成。
- exe 图标：csproj 的 `ApplicationIcon`。
- 标题栏图标：运行时把 EmbeddedResource 里的 ico 解压到 `%LOCALAPPDATA%\TvController\app.ico`，再 `AppWindow.SetIcon`。

## 界面 / 窗口尺寸

- 窗口尺寸在代码里按 DIP 设置（`MainWindow.ResizeToDip(440, 600)`），内部用 `GetDpiForWindow` 乘缩放系数。`AppWindow.Resize` 收的是物理像素，若直接传 DIP 值，在 150% 缩放下内容会溢出、按钮被裁掉（曾出现按钮完全不可见）。
- 布局用 `Grid` 行高 `Auto/Auto/Auto/Auto/*`：按钮行必须 Auto，不能给固定高度行留 `*`，否则会被压缩裁剪。

## 电视 / ADB 环境（2026-11-18 实测）

- 电视：TCL 55G60E，Android TV，无 GMS，armv7。
- 开启 ADB（TCL 隐藏入口，不是常规的连点版本号）：电视进入「系统信息」页面，用遥控器依次按 **上 → 下 → 左 → 右**，即可打开 ADB。之后电脑上 `adb connect 192.168.3.126:5555`，电视弹出授权框时允许。Android 端打包的 `android/app/src/main/assets/adbkey` 就是电视已授权的主机密钥，所以手机端不用再授权。
- ADB：`192.168.3.126:5555`；adb 路径 `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`（`TvPower.ResolveAdb()` 会回退到 PATH）。
- 待机模式必须选「小程序待机」（智能音箱模式）：Wi-Fi 和 ADB 保持在线，屏幕约 2 分钟后变黑。判定标志：`dumpsys window` 里出现 `SoundBoxDefaultActivity`（`com.tcl.walleve/...`）。
- 电源键 `input keyevent 26`：
  - 待机画面下按一次 → 回桌面（唤醒），约 8–12 秒生效。
  - 桌面下按一次 → 弹出 `com.tcl.shutdowndialog` 电源菜单，默认高亮「熄屏」，约 13 秒倒计时后自动执行 → 进入小程序待机。
- 绝对不要用 `keyevent 223`（SLEEP，深度休眠），会掉 Wi-Fi/ADB，且本机不支持 WOL，只能红外遥控唤醒。
- 深度待机 / 真关机无法经 Wi-Fi 唤醒，只能用红外遥控。

## 按钮语义

- 打开（主按钮 + 右侧「>」菜单）：菜单有 打开B站 / 打开YouTube / 打开电视，选中即执行并记住，下次启动主按钮就是上次的选项，默认 B站。桌面版存 `%LOCALAPPDATA%\TvController\open-target.txt`，Android 存 SharedPreferences（`OpenTarget.kt`）。YouTube 打开的是 SmartTube；「打开电视」即下面的开机流程。
- 开机：`connect` → `get-state` 校验 → 若在待机画面则发 `26`，等 12 秒复核；仍在待机则重发一次；若电源菜单残留则发 `4` 关闭。
- 关机（两步，必须显式确认）：`connect` → 校验 → 未待机则发 `26` 打开电源菜单 → 轮询等 `com.tcl.shutdowndialog` 窗口出现（最多约 6 秒）→ 发 `19`（左移到最左的「熄屏」，防止焦点在「关机」上）→ 发 `66` 确认 → 轮询 `SoundBoxDefaultActivity` 最多 12 秒确认。菜单未出现就返回失败，不乱按键。
- 电源菜单有四个选项：熄屏 / 关机 / 延时关机 / 艺生活，默认高亮「熄屏」，底部有 13 秒倒计时自动进入智能音箱模式。不要依赖倒计时：焦点可能被改变，且选中「关机」会深度关机、ADB 掉线。
- 关机 = 小程序待机，不是断电。目的是保住 ADB，便于下次远程开机。

## 网络环境（影响电视联网）

- 电视全局 HTTP 代理：`192.168.3.125:17890`，由本机 `node lan-proxy.js` 转发到 Clash Verge 的 `127.0.0.1:7890`。
- 脚本位置：`C:\Users\64170\Documents\Qoder\2026-11-16\f37d96e9\tv-wake\lan-proxy.js`（另见同目录 `wake-tv.bat`、`yt\` 下的 APK 和截图）。
- 代理进程不在时，ADB 仍正常，但 SmartTube 等应用没网。Clash Verge 自身 `allow-lan: false`，所以需要这个转发进程。
- 自启：计划任务 `LanProxyForTV`（登录后延迟 20 秒，隐藏窗口，调用同目录 `start-lan-proxy.vbs`，失败自动重试 3 次）。转发器挂了 B 站也会一起断，因为全局代理对所有 App 生效。
- Clash 必须保持 `rule` 模式，切到全局模式会让 B 站等国内流量也走节点。
- 电视代理里写死 `192.168.3.125`，本机 IP 变动后自启也没用，建议路由器做 DHCP 保留。

## 投屏现状（未完成）

- SmartTube 32.71（`org.smarttube.stable`），已登录 Google 账号，走代理可正常看视频。
- 官方 YouTube TV（`com.google.android.youtube.tv`）已装但无 GMS 无法联网，不可用。
- 「设置 → 遥控 → 添加设备」生成电视配对码失败，弹窗 `fromNullable result is null`（无 GMS 限制）。
- DIAL（同页「在 YouTube 投射列表中显示」）：开关打开后**必须重启应用/服务**才生效（服务启动时才读开关）。重启后已验证：TCP 8090 正常，`http://192.168.3.126:8090/dd.xml` 返回设备名 `TCL 55G60E-9D92 (SmartTube)`。
- 手机 YouTube 投屏列表此前搜不到电视；桌面重启 SmartTube 后尚未复测。下一步：手机重试；仍不行则关手机 Clash 30 秒复测（ClashMetaForAndroid 的 TUN 可能拦局域网；官方不给订阅加规则的 UI，只能自带完整 YAML 导入）。

## 代码约定

- 保持极简，不引入 MVVM / DI / 日志框架。
- 界面文案中文；注释只在非显而易见处写。
- 设备地址、ADB 路径等常量在 `TvPower.cs`。
- 所有 ADB 调用有超时保护，UI 线程不阻塞（按钮在异步执行期间禁用）。
