package com.coke.nestspace

import android.content.Context
import android.graphics.Color
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.coke.nestspace.container.engine.InstanceUsage
import dev.uframe.lite.R
import java.text.Collator
import java.util.Locale

internal class InstanceList(private val host: MainActivity, private val page: Page) : BaseAdapter() {
    private val colors = host.colors
    private val collator = Collator.getInstance(Locale.CHINA)
    private val header = host.column().apply { pad(18, 0) }
    private val hero = host.row()
    private val heroTitle = host.txt("", 23, Color.WHITE, true)
    private val heroDetail = host.txt("", 13, 0xffedeeff.toInt())
    private val heroAction = host.txt("", 13, Color.WHITE, true)
    private val tools = host.row()
    private val groupTitle = host.txt("", 18, colors.ink, true)
    private val sort = host.txt("", 13, colors.body)
    private val footer = host.column().apply { pad(18, 0) }
    private var rows = emptyList<Entry>()
    private var usageByKey: Map<Pair<String, String>, InstanceUsage> = emptyMap()
    private val welcome = host.column()
    val list = ListView(host).apply {
        divider = null
        dividerHeight = 0
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        setPadding(0, 0, 0, dp(24))
        addHeaderView(header, null, false)
        addFooterView(footer, null, false)
        adapter = this@InstanceList
    }

    init {
        if (page == Page.HOME || page == Page.RUNNING) {
            val panel = header.put(FrameLayout(host), top = 10, bottom = 4)
            panel.background = host.heroSurface()
            panel.clipToOutline = true
            val artWidth = (host.resources.configuration.screenWidthDp * 0.39f).toInt().coerceIn(94, 178)
            panel.addView(SpaceArt(host), FrameLayout.LayoutParams(host.dp(artWidth), host.dp(148), Gravity.END or Gravity.CENTER_VERTICAL))
            val left = host.column().apply {
                setPadding(dp(20), dp(18), dp(artWidth - 8), dp(14))
            }
            left.put(heroTitle.limit(2))
            left.put(heroDetail, top = 7)
            heroAction.pad(12, 8)
            heroAction.gravity = Gravity.CENTER
            left.put(heroAction, WRAP_CONTENT, top = 13)
            panel.addView(left)
        } else {
            header.put(hero, top = 10, bottom = 5)
        }
        header.put(welcome)
        header.put(tools, top = 7, bottom = 4).minimumHeight = host.dp(49)
        tools.put(groupTitle, 0, weight = 1f)
        if (page == Page.HOME) {
            tools.put(host.iconButton(R.drawable.ic_search, colors.body, "搜索实例") { host.search() }, host.dp(46), host.dp(46))
            tools.put(sort).apply {
                layoutParams.width = WRAP_CONTENT
                gravity = Gravity.CENTER
                minHeight = dp(48)
                pad(4, 0)
                val arrow = checkNotNull(context.getDrawable(R.drawable.ic_down)).mutate()
                arrow.setTint(colors.body)
                arrow.setBounds(0, 0, dp(15), dp(15))
                setCompoundDrawablesRelative(null, null, arrow, null)
                compoundDrawablePadding = dp(4)
                press { host.orderDialog() }
            }
        }
    }

    fun render(state: SpaceState) {
        val entries = state.entries
        val live = entries.filter { it.running }
        val processCount = state.status.processes.values.sum()
        val term = host.query.trim()
        val searching = page == Page.HOME && host.searching
        val first = entries.isEmpty() && page == Page.HOME && !searching
        val order = when {
            page == Page.STORAGE -> compareByDescending<Entry> {
                val usage = usageByKey[it.key]
                (usage?.cacheBytes ?: 0L) + (usage?.dataBytes ?: 0L)
            }
            page == Page.RUNNING || host.order == Order.RECENT -> compareByDescending<Entry> { it.instance.lastLaunchedAt }
                .thenByDescending { it.instance.createdAt }
            host.order == Order.CREATED -> compareByDescending<Entry> { it.instance.createdAt }
            else -> compareBy<Entry, String>(collator) { it.app.label }.thenBy { it.number.toIntOrNull() }
        }
        usageByKey = state.usage?.instances.orEmpty().associateBy { it.packageName to it.instanceId }
        val orderWithPins = if (page == Page.HOME) compareByDescending<Entry> { it.instance.pinnedAt }.then(order) else order
        rows = (if (page == Page.RUNNING) live else entries).filter { entry ->
            !searching || term.isEmpty() || entry.description.contains(term, true) ||
                entry.app.packageName.contains(term, true) || entry.number == term
        }.sortedWith(orderWithPins)
        header.getChildAt(0).visibility = if (searching) View.GONE else View.VISIBLE
        footer.removeAllViews()
        tools.visibility = if (first || page == Page.RUNNING && rows.isEmpty()) View.GONE else View.VISIBLE
        welcome.visibility = if (first) View.VISIBLE else View.GONE
        if (first && welcome.childCount == 0) welcome.introduction()
        when (page) {
            Page.HOME -> {
                heroTitle.text = if (first) "开启新空间" else "我的空间"
                heroDetail.text = if (first) "添加应用，创建独立实例" else "${state.apps.size} 个应用   ·   ${entries.size} 个实例"
                heroAction.text = if (first) "使用指南  ›" else "${live.size} 个运行中   ›"
                heroAction.press(0x25ffffff, 18) { if (first) host.help() else host.navigate(Page.RUNNING) }
                groupTitle.text = if (searching) "搜索结果  ${rows.size}" else "全部实例"
                sort.text = host.order.title
                tools.getChildAt(1).visibility = if (searching) View.GONE else View.VISIBLE
                if (searching && rows.isEmpty()) footer.placeholder("没有匹配的实例", "试试应用名、包名或实例名", R.drawable.ic_search)
            }
            Page.RUNNING -> {
                heroTitle.text = "${live.size} 个运行中"
                heroDetail.text = "${state.status.open.size} 个任务   ·   $processCount 个进程"
                heroAction.text = if (state.status.automatic) "自动上限  ${state.status.limit}  ›" else "进程上限  ${state.status.limit}  ›"
                heroAction.press(0x25ffffff, 18) { host.limitDialog() }
                groupTitle.text = "运行实例"
                if (rows.isEmpty()) {
                    footer.placeholder("暂无运行中的实例", "启动应用后，可在这里切换任务或单独停止。", R.drawable.ic_run)
                    footer.put(host.button("返回空间", colors.accent, colors.wash) { host.navigate(Page.HOME) })
                } else {
                    footer.put(host.button("停止全部运行实例", colors.red, colors.redWash) { host.stopAll(live) }, top = 12)
                    footer.put(host.txt("任务表示最近任务中可切换的页面。关闭任务后，应用仍可能有后台进程。", 13, colors.muted), top = 15)
                }
            }
            Page.STORAGE -> {
                hero.removeAllViews()
                hero.put(host.storageOverview(state.usage))
                groupTitle.text = "实例占用"
                if (entries.isEmpty()) footer.placeholder("暂无应用数据", "添加应用后可查看每个实例的用量。", R.drawable.ic_storage)
                else footer.put(host.txt("点选实例查看明细或清缓存。按文件长度估算，不含宿主自身、系统和代码编译开销。", 13, colors.muted), top = 12)
            }
            Page.SETTINGS -> Unit
        }
        notifyDataSetChanged()
    }

    private fun LinearLayout.introduction() {
        section("选择添加方式", colors)
        group(colors).apply {
            option(colors, R.drawable.ic_phone, "从本机添加", "只复制安装包，不复制账号和数据") { host.model.chooseDeviceApp() }
            rule(colors, 62)
            option(colors, R.drawable.ic_folder, "导入 APK", "支持单个 APK 或同一应用的多个分包") { host.pickFiles() }
        }
        section("使用前须知", colors)
        group(colors).apply {
            option(colors, R.drawable.ic_layer, "独立任务，多开切换", "每个实例单独打开，返回空间可启动另一个") { host.help() }
            rule(colors, 62)
            option(colors, R.drawable.ic_shield, "只添加可信应用", "实例共享宿主权限，独立目录不是安全沙箱") { host.safety() }
        }
    }

    private fun LinearLayout.placeholder(title: String, detail: String, icon: Int) {
        val block = put(host.column(), top = 20, bottom = 15).apply { gravity = Gravity.CENTER_HORIZONTAL; pad(18, 16) }
        block.put(host.icon(icon, colors.accent).apply {
            background = host.shape(colors.wash, 24)
            pad(17)
        }, dp(70), dp(70))
        block.put(host.txt(title, 18, colors.ink, true).apply { gravity = Gravity.CENTER }, top = 18)
        block.put(host.txt(detail, 14, colors.muted).apply { gravity = Gravity.CENTER }, top = 8)
    }

    override fun getCount() = rows.size
    override fun getItem(position: Int) = rows[position]
    override fun getItemId(position: Int) = position.toLong()
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val item = convertView as? InstanceRow ?: InstanceRow(host)
        val entry = rows[position]
        item.bind(entry, usageByKey[entry.key])
        return item
    }

    private inner class InstanceRow(context: Context) : FrameLayout(context) {
        val line = context.row()
        val mark = AppMark(host)
        val name = context.txt("", 16, colors.ink, true).limit()
        val detail = context.txt("", 12, colors.muted).limit(2)
        val pin = context.icon(R.drawable.ic_pin, colors.accent, "已置顶")
        val more = context.iconButton(R.drawable.ic_more, colors.body, "管理实例") { }
        val action = context.button("", colors.accent, colors.wash) { }
        val indicator = View(context)

        init {
            setPadding(dp(18), dp(1), dp(18), dp(9))
            addView(line)
            line.minimumHeight = dp(88)
            line.setPadding(dp(14), dp(12), dp(3), dp(12))
            line.put(mark, dp(50), dp(50))
            val copy = line.put(context.column(), 0, weight = 1f, start = 12, end = 6)
            val title = copy.put(context.row())
            title.put(pin, dp(14), dp(14), end = 4)
            title.put(name, 0, weight = 1f)
            val sub = copy.put(context.row(), top = 6)
            sub.put(indicator, dp(6), dp(6), end = 5)
            sub.put(detail)
            action.pad(13, 9)
            action.minHeight = dp(42)
            line.put(action, WRAP_CONTENT)
            line.put(more, dp(43), dp(48))
            more.pad(11, 12)
        }

        fun bind(entry: Entry, usage: InstanceUsage?) {
            val storage = page == Page.STORAGE
            val active = entry.running
            mark.bind(entry.app, entry.number)
            name.text = entry.title
            pin.visibility = if (entry.pinned) VISIBLE else GONE
            indicator.visibility = if (active && !storage) VISIBLE else GONE
            indicator.background = context.shape(colors.positive, 8)
            val meta = when {
                storage -> entry.detail
                page == Page.RUNNING -> "${entry.defaultName} · ${entry.processes} 个进程"
                active -> entry.defaultName + if (entry.open) " · 已打开" else " · 后台运行"
                entry.instance.nickname.isNotEmpty() -> entry.detail
                entry.instance.lastLaunchedAt == 0L -> "${entry.detail} · 未启动"
                else -> "${entry.defaultName} · ${recent(entry.instance.lastLaunchedAt)}"
            }
            detail.text = meta
            detail.setTextColor(if (active && !storage) colors.positive else colors.muted)
            line.press(colors.panel, 19) {
                if (storage) host.usageDialog(entry, usage) else host.model.launch(entry)
            }
            val text = when {
                storage -> usage?.let { context.sizeOf(it.cacheBytes + it.dataBytes) } ?: "统计中"
                entry.open -> "切换"
                else -> "启动"
            }
            action.text = text
            action.contentDescription = "$text ${entry.description}"
            action.setTextColor(if (entry.open && !storage) colors.positive else colors.accent)
            action.press(when {
                storage -> colors.faint
                entry.open -> colors.positiveWash
                else -> colors.wash
            }, 13) { line.performClick() }
            more.contentDescription = "管理 ${entry.description}"
            if (storage) more.setImageResource(R.drawable.ic_right)
            more.setOnClickListener {
                when (page) {
                    Page.RUNNING -> host.runningMenu(entry)
                    Page.STORAGE -> host.usageDialog(entry, usage)
                    else -> host.entryMenu(entry)
                }
            }
            line.setOnLongClickListener { host.entryMenu(entry); true }
        }
    }

    private fun recent(time: Long): String {
        val minutes = ((System.currentTimeMillis() - time) / DateUtils.MINUTE_IN_MILLIS).coerceAtLeast(0)
        return when {
            minutes == 0L -> "刚刚"
            minutes < 60L -> "$minutes 分钟前"
            minutes < 1440L -> "${minutes / 60} 小时前"
            else -> "${minutes / 1440} 天前"
        }
    }
}
