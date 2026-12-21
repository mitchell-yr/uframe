package com.coke.nestspace

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.widget.ScrollView
import com.coke.nestspace.container.engine.InstanceUsage
import com.coke.nestspace.data.VirtualApp
import dev.uframe.lite.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class Sheet(
    val host: MainActivity,
    title: String,
    onDismiss: () -> Unit,
    scroll: Boolean
) {
    val colors = host.colors
    val dialog = Dialog(host)
    val body = host.column()
    private val footer = host.column()
    private val shell = host.column()
    private val canScroll = scroll

    init {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnDismissListener { if (!host.isChangingConfigurations) onDismiss() }
        shell.background = host.shape(colors.panel, 26)
        shell.clipToOutline = true
        shell.setPadding(host.dp(5), host.dp(5), host.dp(5), host.dp(10))
        val bar = shell.put(host.row(), start = 16, end = 3, top = 5)
        bar.put(host.txt(title, 20, colors.ink, true).limit(2), 0, weight = 1f)
        bar.put(host.iconButton(R.drawable.ic_close, colors.muted, "关闭") { dialog.dismiss() }, host.dp(46), host.dp(46))
        shell.rule(colors, 12)
        body.pad(15, 10)
        if (canScroll) {
            val viewport = ScrollView(host).apply {
                addView(body)
                isVerticalScrollBarEnabled = true
            }
            shell.put(viewport, height = WRAP_CONTENT, weight = 1f)
        } else {
            shell.put(body, height = WRAP_CONTENT, weight = 1f)
        }
        shell.put(footer, start = 14, end = 14)
        dialog.setContentView(shell)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setDimAmount(0.38f)
            attributes = attributes.apply {
                y = host.dp(10)
                windowAnimations = android.R.style.Animation_Dialog
            }
        }
    }

    fun show() {
        if (host.isFinishing || host.isDestroyed) return
        dialog.show()
        val width = minOf(host.dp(host.resources.configuration.screenWidthDp - 20), host.dp(520))
        dialog.window?.setLayout(width, WRAP_CONTENT)
    }

    fun text(copy: CharSequence, danger: Boolean = false) =
        body.put(host.txt(copy, 14, if (danger) colors.red else colors.body).apply {
            setLineSpacing(host.dp(4).toFloat(), 1f)
        }, top = 7, bottom = 6)

    fun hint(message: String, caution: Boolean = false) {
        body.put(host.txt(message, 13, if (caution) colors.red else colors.body).apply {
            setLineSpacing(host.dp(3).toFloat(), 1f)
            pad(13)
            background = host.shape(if (caution) colors.redWash else colors.faint, 14)
        }, top = 9, bottom = 4)
    }

    fun fact(key: String, value: String) {
        val line = body.put(host.row(), top = 7, bottom = 5)
        line.gravity = Gravity.TOP
        line.put(host.txt(key, 13, colors.muted), host.dp(82), end = 7)
        line.put(host.txt(value, 13, colors.ink).apply { gravity = Gravity.END }, 0, weight = 1f)
    }

    fun option(
        icon: Int, title: String, subtitle: String? = null, danger: Boolean = false,
        selected: Boolean = false, click: () -> Unit
    ) {
        body.option(colors, icon, title, subtitle, danger, selected) {
            dialog.dismiss()
            click()
        }
    }

    fun actions(
        label: String,
        danger: Boolean = false,
        cancelLabel: String = "取消",
        click: () -> Unit
    ) {
        val row = footer.put(host.row(), bottom = 5, top = 4)
        row.put(host.button(cancelLabel, colors.body, colors.faint) { dialog.dismiss() }, 0, weight = 0.8f)
        row.put(host.button(label, Color.WHITE, if (danger) 0xffba3146.toInt() else colors.primary) {
            dialog.dismiss()
            click()
        }, 0, weight = 1.4f, start = 11)
    }

    fun done(label: String = "知道了") {
        footer.put(host.button(label, colors.accent, colors.wash) { dialog.dismiss() }, bottom = 4)
    }

    fun identity(entry: Entry) {
        val row = body.put(host.row(), bottom = 8, top = 7)
        row.put(AppMark(host).apply { bind(entry.app, entry.number) }, host.dp(52), host.dp(52))
        val details = row.put(host.column(), 0, weight = 1f, start = 12)
        details.put(host.txt(entry.title, 17, colors.ink, true).limit(2))
        details.put(host.txt(entry.detail, 13, colors.body).limit(2), top = 3)
        details.put(host.txt(entry.app.packageName, 12, colors.muted).limit(2), top = 3)
    }
}

internal fun MainActivity.sheet(title: String, onDismiss: () -> Unit = {}, scroll: Boolean = true, block: Sheet.() -> Unit) =
    Sheet(this, title, onDismiss, scroll).apply(block).also { it.show() }

internal fun MainActivity.orderDialog() = sheet("实例排序") {
    Order.entries.forEach { value ->
        val icon = when (value) {
            Order.RECENT -> R.drawable.ic_clock
            Order.CREATED -> R.drawable.ic_plus
            Order.TITLE -> R.drawable.ic_space
        }
        option(icon, value.title, selected = order == value) { changeOrder(value) }
    }
    hint("置顶的实例始终排在前面。")
}

internal fun MainActivity.entryMenu(entry: Entry) = sheet("实例管理") {
    identity(entry)
    body.rule(colors)
    option(R.drawable.ic_copy, "新建实例", "共享安装包，数据从空白开始") { model.create(entry.app) }
    option(R.drawable.ic_edit, "重命名") { renameDialog(entry) }
    option(R.drawable.ic_pin, if (entry.pinned) "取消置顶" else "置顶") { model.pin(entry) }
    if (entry.running) option(R.drawable.ic_stop, "停止此实例") { stopDialog(entry) }
    option(R.drawable.ic_brush, "清理缓存") { cacheDialog(entry, null) }
    option(R.drawable.ic_info, "应用详情", "版本、签名、停止全部与卸载") { appDialog(entry.app) }
    if (entry.app.instances.size > 1) {
        option(R.drawable.ic_trash, "删除此实例", danger = true) {
            sheet("删除此实例？") {
                identity(entry)
                hint("将停止并永久删除此实例的本地数据。其他实例和手机上的原应用不受影响，操作无法撤销。", true)
                actions("删除实例", true) { model.delete(entry) }
            }
        }
    }
}

private fun MainActivity.renameDialog(entry: Entry) {
    val field = input("如：工作、个人", colors).apply {
        filters = arrayOf(android.text.InputFilter.LengthFilter(24))
        setText(entry.instance.nickname)
        setSelection(text.length)
    }
    val sheet = sheet("重命名实例") {
        text("${entry.app.label} · ${entry.defaultName}")
        body.put(field, top = 6)
        text("最多 24 个字符，留空恢复默认名称。最近任务标题在实例重新启动后生效。")
        actions("保存名称") { model.name(entry, field.text.toString()) }
    }
    field.requestFocus()
    sheet.dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
}

internal fun MainActivity.runningMenu(entry: Entry) = sheet("运行详情") {
    identity(entry)
    fact("最近任务", if (entry.open) "可切换" else "未打开")
    fact("运行进程", "${entry.processes} 个")
    fact("上次启动", date(entry.instance.lastLaunchedAt))
    option(R.drawable.ic_stop, "停止此实例") { stopDialog(entry) }
    option(R.drawable.ic_layer, "更多实例操作") { entryMenu(entry) }
}

private fun MainActivity.stopDialog(entry: Entry) = sheet("停止此实例？") {
    identity(entry)
    text("将关闭此实例的任务和进程。已保存的数据保留，未保存的内容可能丢失。")
    actions("停止实例", true) { model.stop(entry) }
}

internal fun MainActivity.stopAll(entries: List<Entry>) = sheet("停止全部运行实例？") {
    text("将停止 ${entries.size} 个运行中的实例并关闭对应任务。磁盘数据会保留，未保存的内容可能丢失。")
    actions("全部停止", true) { model.stopRunning(entries) }
}

internal fun MainActivity.usageDialog(entry: Entry, usage: InstanceUsage?) = sheet("实例存储") {
    identity(entry)
    if (usage != null) {
        fact("实例数据", sizeOf(usage.dataBytes))
        fact("可清缓存", sizeOf(usage.cacheBytes))
    }
    fact("创建时间", date(entry.instance.createdAt))
    fact("上次启动", date(entry.instance.lastLaunchedAt))
    hint("安装包由同一应用的所有实例共用，不重复计入每个实例。")
    if (usage?.cacheBytes != 0L) {
        option(R.drawable.ic_brush, "清理缓存") { cacheDialog(entry, usage?.cacheBytes) }
    } else {
        done("当前无可清理的缓存")
    }
}

private fun MainActivity.cacheDialog(entry: Entry, bytes: Long?) = sheet("清理缓存？") {
    identity(entry)
    text("会先停止此实例，只清理普通、设备保护和外部目录中的 cache，保留文件、数据库和偏好设置。缓存可能在下次启动时重新生成。")
    if (bytes != null) fact("预计清理", sizeOf(bytes))
    actions("清理缓存") { model.clearCache(entry) }
}

private fun MainActivity.appDialog(app: VirtualApp) = sheet("应用详情") {
    body.put(txt(app.label, 18, colors.ink, true).limit(2), top = 6)
    body.put(txt(app.packageName, 13, colors.body).apply { setTextIsSelectable(true) }, top = 4, bottom = 5)
    fact("版本", version(app.versionName, app.versionCode))
    fact("实例数量", "${app.instances.size} 个")
    fact("导入时间", date(app.installedAt))
    fact("上次更新", date(app.updatedAt))
    fact("原生库", if (app.hasNativeLibs) "包含" else "无")
    signature(app.signatureSha256)
    option(R.drawable.ic_copy, "新建实例") { model.create(app) }
    option(R.drawable.ic_stop, "停止此应用的全部实例") {
        sheet("停止此应用？") {
            text("关闭 ${app.label} 的全部实例和进程，不删除磁盘数据。未保存的内容可能丢失。")
            actions("全部停止", true) { model.stopApp(app) }
        }
    }
    option(R.drawable.ic_trash, "从空间卸载", danger = true) {
        sheet("卸载 ${app.label}？") {
            text(app.packageName)
            hint("将永久删除空间内这个应用的安装包和全部 ${app.instances.size} 个实例的数据。手机上的原应用不受影响。此操作无法撤销。", true)
            actions("卸载应用", true) { model.uninstall(app) }
        }
    }
}

internal fun Sheet.signature(value: String) {
    body.put(host.txt("签名摘要 · SHA-256", 12, colors.muted), top = 10)
    body.put(host.txt(value.chunked(8).joinToString(" "), 12, colors.body).apply {
        typeface = android.graphics.Typeface.MONOSPACE
        setTextIsSelectable(true)
    }, top = 6, bottom = 8)
}

internal fun version(name: String?, code: Long) = if (name.isNullOrBlank()) code.toString() else "$name ($code)"
private fun date(time: Long): String = if (time <= 0) "从未启动"
    else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))
