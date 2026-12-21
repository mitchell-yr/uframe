package com.coke.nestspace

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.ScrollView
import androidx.lifecycle.lifecycleScope
import com.coke.nestspace.container.engine.SpaceUsage
import dev.uframe.lite.BuildConfig
import dev.uframe.lite.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun MainActivity.settings(state: SpaceState): ScrollView {
    val screen = ScrollView(this)
    val page = column().apply { setPadding(dp(18), 0, dp(18), dp(28)) }
    screen.addView(page)
    val brand = page.put(row(), top = 8)
    brand.pad(17)
    brand.background = shape(colors.panel, 20)
    brand.put(ImageView(this).apply { setImageResource(R.drawable.brand) }, dp(56), dp(56))
    val identity = brand.put(column(), 0, weight = 1f, start = 14)
    identity.put(txt("UFrame Lite", 19, colors.ink, true))
    identity.put(txt("版本 ${BuildConfig.VERSION_NAME}   ·   ${BuildConfig.BUILD_TYPE}", 13, colors.muted), top = 4)
    page.section("运行与权限", colors, top = 18)
    page.group(colors).apply {
        val limit = if (state.status.automatic) "自动 · 当前上限 ${state.status.limit} 个进程" else "手动 · 最多 ${state.status.limit} 个进程"
        option(colors, R.drawable.ic_run, "并行进程上限", limit) { limitDialog() }
        rule(colors, 64)
        option(colors, R.drawable.ic_layer, "悬浮窗设置", if (Settings.canDrawOverlays(this@settings)) "已允许 · 所有应用共享" else "未允许 · 普通启动无需开启") {
            overlayDialog()
        }
    }
    page.section("帮助与关于", colors)
    page.group(colors).apply {
        option(colors, R.drawable.ic_help, "使用指南") { help() }
        rule(colors, 64)
        option(colors, R.drawable.ic_shield, "权限与数据边界") { safety() }
        rule(colors, 64)
        option(colors, R.drawable.ic_info, "运行环境") { environment() }
        rule(colors, 64)
        option(colors, R.drawable.ic_book, "开源许可") { licenses() }
    }
    page.put(txt("本地预览版，仅用于验证可信应用。", 12, colors.muted).apply { gravity = Gravity.CENTER }, top = 21)
    return screen
}

internal fun MainActivity.storageOverview(usage: SpaceUsage?) = column().apply {
    background = shape(colors.panel, 22)
    pad(18)
    put(txt("空间文件占用", 13, colors.muted))
    if (usage == null) {
        put(txt("正在统计…", 20, colors.ink, true), top = 7)
    } else {
        put(txt(sizeOf(usage.totalBytes), 28, colors.ink, true), top = 5)
        val bar = put(row(), height = dp(10), top = 15)
        bar.background = shape(colors.faint, 7)
        bar.clipToOutline = true
        val values = listOf(
            Triple("安装包", usage.apkBytes, colors.primary),
            Triple("实例数据", usage.dataBytes, 0xff22b79e.toInt()),
            Triple("缓存", usage.cacheBytes, 0xfff2af46.toInt())
        )
        val breakdown = put(row(), top = 16)
        values.forEach { (name, bytes, color) ->
            if (bytes > 0) bar.put(View(context).apply { setBackgroundColor(color) }, 0, dp(10), bytes.toFloat())
            val column = breakdown.put(column(), 0, weight = 1f)
            val line = column.put(row())
            line.put(View(context).apply { background = shape(color, 7) }, dp(8), dp(8), end = 5)
            line.put(txt(name, 12, colors.body))
            column.put(txt(sizeOf(bytes), 14, colors.ink, true), top = 6)
        }
        if (usage.partial) put(txt("部分目录暂不可读，统计可能不完整。", 12, colors.red), top = 13)
    }
}

internal fun MainActivity.help() = sheet("使用指南") {
    body.section("添加应用", colors, 8)
    text("从本机添加只复制第三方应用的安装包。文件导入时，单包直接选择 APK，分包要一次选中同一版本的 base 和全部 split。确认前可核对签名、版本和大小。")
    body.section("创建多个实例", colors)
    text("在空间点实例右侧的更多按钮，选择「新建实例」。它不复制账号、文件或设置。重命名并置顶常用实例，可更快找到它们。")
    body.section("切换任务", colors)
    text("每个实例有独立的最近任务。应用根页按返回通常会回到空间，详情页按返回仍回到上一页。打开「运行」页，可切换或停止单个实例。")
    body.section("更新与移除", colors)
    text("更新会替换同一应用的共用安装包，影响它的全部实例。最后一个实例需从「应用详情」卸载。卸载宿主会同时移除空间数据。")
    done()
}

internal fun MainActivity.safety() = sheet("权限与数据边界") {
    hint("独立目录、独立任务和多进程不等于 Android 系统级安全隔离。", true)
    text("所有导入应用共享宿主 UID 和已经获准的系统权限。请只运行你有权使用且来源可信的 APK，不要用它存放敏感资料或登录重要账号。")
    text("导入预览只读本机安装包或主动选择的文件，不复制原应用账号。核对签名只能辅助判断更新来源，不证明应用安全。")
    text("宿主未申请联网和危险运行时权限，相关功能可能无法使用。系统或厂商仍可暂停、回收后台进程。")
    done()
}

private fun MainActivity.environment() = sheet("运行环境") {
    fact("宿主", packageName)
    fact("应用版本", version(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toLong()))
    fact("系统", "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}")
    fact("设备架构", Build.SUPPORTED_ABIS.joinToString())
    fact("宿主架构", if (android.os.Process.is64Bit()) "64 位" else "32 位")
    fact("目标 SDK", applicationInfo.targetSdkVersion.toString())
    fact("可调试", if (BuildConfig.DEBUG) "是" else "否")
    fact("悬浮窗", if (Settings.canDrawOverlays(this@environment)) "已允许" else "未允许")
    hint("当前为兼容性验证配置，不提供系统 Root，也不适合直接作为生产版本分发。")
    done()
}

private fun MainActivity.overlayDialog() = sheet("显示在其他应用上层") {
    text("普通启动不需要此权限。系统授权会作用于整个 UFrame Lite，所有导入的应用都可能借此遮挡其他应用。")
    hint("打开系统设置后选择 UFrame Lite 查看或撤销授权。不使用时请保持关闭。")
    actions("打开系统设置") {
        val settings = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        if (!openSettings(settings) && !openSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))) {
            message("请在系统设置中手动搜索“悬浮窗”。")
        }
    }
}

private fun Activity.openSettings(intent: Intent) = try {
    startActivity(intent)
    true
} catch (_: android.content.ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

private fun MainActivity.licenses() = sheet("开源许可") {
    text("UFrame Lite 使用 NestSpace v1.0.8 的部分代码，依据 Apache License 2.0 分发。")
    option(R.drawable.ic_book, "Apache License 2.0") { licenseText("NestSpace-LICENSE.txt") }
    option(R.drawable.ic_edit, "NestSpace 变更说明") { licenseText("NestSpace-CHANGES.txt") }
}

private fun MainActivity.licenseText(name: String) {
    lifecycleScope.launch {
        val notice = withContext(Dispatchers.IO) {
            runCatching { assets.open("licenses/$name").bufferedReader().use { it.readText() } }.getOrNull()
        }
        sheet(name.substringBefore('.')) {
            text(notice ?: "无法加载本地许可文本。").setTextIsSelectable(true)
            done()
        }
    }
}
