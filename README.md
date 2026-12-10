# Pixel Motion v0.1.5

Pixel Motion 是一个面向 **Pixel Launcher 17（Android 17 / API 37）** 的 LSPosed 模块，专注于桌面动效。项目已从原先的多功能套件重构为独立的 Gradle Android 工程；当前版本只加载桌面动画和桌面图标分层启动页逻辑。

## v0.1.5 更新内容

- 仅更新版本号；本版本不包含功能或动画行为变更。

## 当前功能

- **应用打开动画**：调整从桌面图标启动应用时的窗口、图标及内容过渡。
- **回到桌面动画**：保留应用窗口回桌动效，并让桌面上其他应用图标和小组件执行下落与回弹。
- **桌面页面动画**：提供桌面页面切换及回弹效果。
- **分层启动页图标**：从 Pixel Launcher 获取当前图标的前景和背景层，并在系统启动页中使用；不需要自行扫描目标应用或维护图标缓存。

当前适配目标为 Pixel Launcher 17，启动器版本号（versionCode）为 **907**，运行时要求 Android API 37。其他启动器版本或 Android 版本不会启用这些 Hook。

## 不再包含的功能

本次重构将项目收敛为桌面动效模块。旧版套件中的最近任务/多任务 Dock、AOD 全屏壁纸、息屏亮度控制及相关设置界面不再由当前模块入口加载，也不属于本项目当前版本的功能范围。

## 安装与 LSPosed 作用域

1. 安装由本仓库构建的 APK。
2. 在 LSPosed 中启用 Pixel Motion。
3. 为模块勾选以下作用域：
   - Pixel Launcher：`com.google.android.apps.nexuslauncher`
   - SystemUI：`com.android.systemui`（用于分层启动页图标）
   - Android 系统：`android`（用于传递启动来源信息）
4. 重启设备，使模块在对应进程中加载。

桌面动效由 Pixel Launcher 进程执行；分层启动页功能还需要 SystemUI 和 Android 系统作用域。若只想测试桌面动效，至少应启用 Pixel Launcher 作用域。

## 构建

项目使用标准 Gradle Android 构建流程，不再使用旧版 Python/ECJ/AAPT2 手动打包脚本。

| 项目 | 版本 |
| --- | --- |
| JDK | 17 |
| Gradle | 8.13 |
| Android Gradle Plugin | 8.13.2 |
| compileSdk | 35 |
| minSdk / targetSdk | 37 |
| Android Build Tools | 35.0.0 |

在仓库根目录执行：

```bash
gradle --no-daemon :app:assembleDebug :app:assembleRelease
```

产物位于：

- Debug：`app/build/outputs/apk/debug/`
- Release：`app/build/outputs/apk/release/`

Release APK 使用 Android 签名密钥签名。不要将 keystore、密码或签名文件提交到仓库。

## GitHub Actions 与版本发布

GitHub Actions 在以下场景执行构建：

- 推送到 `main`
- 创建或更新 Pull Request
- 手动运行工作流
- 发布 GitHub Release

发布正式版本时，创建并**发布**一个符合 `vMAJOR.MINOR.PATCH` 格式的 GitHub Release，例如 `v0.1.5`。工作流会：

1. 从 tag 解析版本号；
2. 设置 APK 的 `versionName`；
3. 按 `MAJOR × 1,000,000 + MINOR × 1,000 + PATCH` 计算 Android `versionCode`；
4. 构建 Debug 和签名 Release APK；
5. 验证 Release APK 签名；
6. 将 `app-release.apk` 上传到对应的 GitHub Release，并生成 Release Notes。

因此，`v0.1.5` 对应：

- `versionName = 0.1.5`
- `versionCode = 1005`

仅保存为 Draft 不会触发发布构建；需要正式发布 Release。普通分支构建使用开发版本号，不会覆盖正式版本。

### Actions Secrets

在仓库的 **Settings → Secrets and variables → Actions → Repository secrets** 中配置以下四项。请勿在 Issue、PR 或聊天中公开密钥或密码。

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

构建工作流会使用这些 Secrets 加载签名密钥，并对 Release APK 执行签名验证。

## 项目结构

- `app/`：Android 应用模块、Xposed 入口、模块清单及资源。
- `xposed-stubs/`：仅用于编译期的 Xposed API 声明，不会打包进 APK；其声明文件目前由 `pixel-suite/compile-only/` 提供。
- `pixel-suite/src/`：保留桌面动效与分层启动页仍在使用的底层实现，Gradle 仅选取 `dev/pixelmotion/a11/motion/` 和 `dev/pixelsuite/splash/` 两个包参与构建；旧版多任务、Dock、AOD 和设置 UI 不会被编译进当前 APK。
- `.github/workflows/build.yml`：自动构建、签名验证与 Release 发布流程。

当前入口类为 `dev.pixelsuite.DesktopMotionModule`。模块仅在 Android API 37 上加载，并只对受支持的 Pixel Launcher 17（versionCode 907）启用桌面动效。

## 许可

项目原创代码以 Apache License 2.0 发布。随项目分发的第三方组件沿用各自的许可证。详见 [LICENSE](LICENSE) 和 [NOTICE](NOTICE)。
