# UFrame Lite

UFrame Lite 是一个面向 Android 的免 Root 虚拟运行框架预览项目。它提供独立任务、多实例、APK 导入及实例数据管理能力，适合开发和兼容性测试。

> **安全与兼容性说明：**虚拟应用与宿主共享 Android UID 和系统权限。实例目录与进程分开不构成安全沙箱；导入的 APK 可能访问宿主权限或其他实例可访问的数据。请只导入你信任的应用，不要在测试版中登录重要账号。框架不提供 Android Root。

## 功能概览

- 通过系统文件选择器导入单 APK 或完整 split APK 组合。
- 为一个应用创建多个虚拟实例，并分别管理实例数据。
- 为运行中的应用实例创建独立 Android 任务，支持最近任务切换。
- 提供应用空间、运行状态、存储清理和设置页面。
- 提供 `runtime` Android Library 与 `demo` 预览宿主工程。

本项目仍处于预览阶段。Android 版本、厂商系统及目标应用都会影响兼容性；不保证所有应用可运行，也不建议直接用于生产分发。

## 获取源码

NestSpace 内核固定依赖上游 v1.0.8（提交 `56558679cdf6e4dfc818b995c1eb1a6836750bef`），通过 Git 子模块提供：

~~~shell
git clone --recurse-submodules https://github.com/mitchell-yr/uframe.git
cd uframe
~~~

若已经克隆主仓库，可初始化依赖：

~~~shell
git submodule update --init --recursive
~~~

## 构建

当前验证环境：Windows、JDK 21、Gradle Wrapper 8.14.3、Android SDK Platform 37.0、Android NDK 27.3.13390308。先安装 Android Studio/SDK 和 NDK，并设置 `JAVA_HOME`、`ANDROID_HOME`。

在仓库根目录运行：

~~~powershell
.\gradlew.bat :demo:assemblePreview
~~~

预览 APK 输出到 `demo/build/outputs/apk/preview/demo-preview.apk`。构建 release AAR：

~~~powershell
.\gradlew.bat :runtime:assembleRelease
~~~

默认 ABI 为 `arm64-v8a` 和 `x86_64`。仅含 32 位原生库的应用需要构建 32 位兼容宿主：

~~~powershell
.\gradlew.bat -PuframeAbi=arm32 :demo:assemblePreview
~~~

debug/preview 宿主使用 `targetSdk 28`、可调试配置和 `extractNativeLibs`，用于当前兼容性测试（例如应用数据目录执行辅助程序）。这些设置会降低生产安全性，不应未经评估照搬到正式发布版本。发布前请更新安全配置、签名并完成目标系统测试。

## 使用

1. 安装预览 APK 并打开 UFrame Lite。
2. 选择“导入 APK”，使用系统文件选择器导入可信应用。
3. 点“启动”运行实例；需要同时运行多个副本时，选择“新建实例”。
4. 通过系统最近任务或框架运行页切换实例。

覆盖安装、清除数据或卸载前，请备份需要保留的虚拟应用数据。系统回收进程后，内存中的页面状态不保证恢复；后台运行也不保证常驻。

## 架构与限制

- `runtime/`：精简的 NestSpace 容器内核及本项目适配。
- `demo/`：用于体验和验证内核 API 的 Android 宿主。
- 上游源码在 `upstream/NestSpace` 子模块中，版本固定为 v1.0.8。
- 内核 API 尚未冻结为独立 SDK；多进程、原生代码、悬浮窗和特殊权限等行为依赖 Android 版本及厂商实现。
- 悬浮窗、可调试宿主及虚拟化本身都不提供应用间的安全隔离。

## 许可

UFrame Lite 项目原创部分按 GNU GPL v3.0-only 发布，详见 [LICENSE](LICENSE)。NestSpace 子模块保持其上游 Apache-2.0 许可；其他依赖仍按各自许可证授权。请勿将上游代码或第三方依赖误认为由本项目重新许可。

反馈问题时请附上设备型号、Android 版本、应用包名、复现步骤和相关日志；分享日志前请删除账号、令牌和个人数据。
