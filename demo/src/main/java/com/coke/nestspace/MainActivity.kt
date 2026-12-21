package com.coke.nestspace

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.coke.nestspace.container.engine.EngineResult
import com.coke.nestspace.container.engine.ImportKind
import com.coke.nestspace.container.engine.ImportSource
import dev.uframe.lite.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    internal val model by lazy { ViewModelProvider(this)[SpaceModel::class.java] }
    internal val colors by lazy { Palette(this) }
    private val preferences by lazy { getSharedPreferences("uframe_home", MODE_PRIVATE) }
    private val toolbar by lazy { row() }
    private val navigation by lazy { row() }
    private val content by lazy { FrameLayout(this) }
    private val blocker by lazy { FrameLayout(this) }
    private val busyText by lazy { txt("", 14, colors.ink, true) }
    private val cancelButton by lazy { button("取消导入", colors.accent, colors.wash) { model.cancelImport() } }
    private var rows: InstanceList? = null
    private var currentPage = Page.HOME
    private var renderedState: SpaceState? = null
    private var shownModal: Any? = null
    private var errorPanel: View? = null
    private var restorePosition = 0
    private var restoreOffset = 0
    internal var query = ""
    internal var searching = false
        private set
    internal var order = Order.RECENT
        private set

    private val documentPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) model.inspect(ImportSource.Documents(uris))
    }

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (searching) {
                closeSearch()
                return
            }
            if (currentPage != Page.HOME && model.state.value.busy == null) navigate(Page.HOME)
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val night = resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
        val screen = FrameLayout(this).apply { setBackgroundColor(colors.canvas) }
        val shell = column().apply { isFocusableInTouchMode = true }
        shell.put(toolbar)
        shell.put(content, height = 0, weight = 1f)
        shell.rule(colors)
        shell.put(navigation)
        val width = minOf(resources.displayMetrics.widthPixels, dp(760))
        screen.addView(shell, FrameLayout.LayoutParams(width, MATCH_PARENT, Gravity.CENTER_HORIZONTAL))
        ViewCompat.setOnApplyWindowInsetsListener(screen) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            shell.setPadding(bars.left, bars.top, bars.right, 0)
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val keyboardVisible = searching && ime.bottom > bars.bottom
            navigation.visibility = if (keyboardVisible) View.GONE else View.VISIBLE
            content.setPadding(0, 0, 0, if (keyboardVisible) ime.bottom else 0)
            navigation.setPadding(dp(7), dp(7), dp(7), bars.bottom + dp(7))
            view.setBackgroundColor(colors.canvas)
            insets
        }
        addProgressOverlay(screen)
        setContentView(screen)
        onBackPressedDispatcher.addCallback(this, back)
        order = Order.entries.firstOrNull { it.name == preferences.getString("sort", null) } ?: Order.RECENT
        currentPage = Page.entries.firstOrNull { it.name == savedInstanceState?.getString("page") } ?: Page.HOME
        query = savedInstanceState?.getString("query").orEmpty()
        searching = savedInstanceState?.getBoolean("searching") == true
        restorePosition = savedInstanceState?.getInt("position") ?: 0
        restoreOffset = savedInstanceState?.getInt("offset") ?: 0
        buildToolbar()
        buildNavigation()
        buildPage()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch { model.state.collect(::render) }
                launch {
                    model.transferred.collect { bytes ->
                        if (bytes > 0 && model.state.value.busy == "正在检查安装包") {
                            busyText.text = "正在检查安装包 · ${sizeOf(bytes)}"
                        }
                    }
                }
                launch {
                    while (isActive) {
                        model.sample()
                        delay(if (currentPage == Page.RUNNING) 4_000 else 12_000)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (currentPage == Page.SETTINGS && !model.state.value.loading) render(model.state.value)
        if (currentPage == Page.STORAGE) model.scanUsage(force = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", currentPage.name)
        outState.putString("query", query)
        outState.putBoolean("searching", searching)
        rows?.list?.let { list ->
            outState.putInt("position", list.firstVisiblePosition)
            outState.putInt("offset", list.getChildAt(0)?.top ?: 0)
        }
        super.onSaveInstanceState(outState)
    }

    private fun addProgressOverlay(parent: FrameLayout) {
        blocker.visibility = View.GONE
        blocker.isClickable = true
        blocker.setBackgroundColor(0x580d1230)
        val sheet = column().apply {
            gravity = Gravity.CENTER
            pad(20)
            background = shape(colors.panel, 22)
            elevation = dp(14).toFloat()
            put(ProgressBar(context), dp(32), dp(32))
            put(busyText.apply { gravity = Gravity.CENTER }, top = 12)
            put(cancelButton, WRAP_CONTENT, top = 14)
        }
        blocker.addView(sheet, FrameLayout.LayoutParams(minOf(dp(290), resources.displayMetrics.widthPixels - dp(40)), WRAP_CONTENT, Gravity.CENTER))
        parent.addView(blocker, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun buildToolbar() {
        toolbar.removeAllViews()
        toolbar.minimumHeight = dp(67)
        toolbar.setPadding(dp(17), dp(9), dp(17), dp(6))
        if (searching) {
            toolbar.put(iconButton(R.drawable.ic_back, colors.ink, "关闭搜索") { closeSearch() }, dp(46), dp(46))
            val field = toolbar.put(input("搜索应用、包名或实例编号", colors), 0, weight = 1f)
            field.imeOptions = EditorInfo.IME_ACTION_SEARCH
            field.setText(query)
            field.setSelection(field.text?.length ?: 0)
            field.doAfterTextChanged {
                query = it?.toString().orEmpty()
                rows?.render(model.state.value)
            }
            field.setOnEditorActionListener { _, _, _ -> hideKeyboard(); true }
            toolbar.put(iconButton(R.drawable.ic_close, colors.muted, "清除搜索") { field.text?.clear() }, dp(43), dp(46))
            field.requestFocus()
            field.post {
                getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
            }
            return
        }
        if (currentPage == Page.HOME) {
            toolbar.put(icon(R.drawable.brand, colors.accent), dp(33), dp(33))
            toolbar.put(txt("UFrame Lite", 20, colors.ink, true).limit(), 0, weight = 1f, start = 10)
            toolbar.put(button(if (resources.configuration.screenWidthDp < 360) "添加" else "添加应用",
                Color.WHITE, colors.primary, R.drawable.ic_plus) { addMenu() }, WRAP_CONTENT)
        } else {
            toolbar.put(txt(currentPage.title, 24, colors.ink, true), 0, weight = 1f)
            toolbar.put(iconButton(R.drawable.ic_refresh, colors.body, "刷新") {
                if (currentPage == Page.STORAGE) model.scanUsage(true) else model.reload()
            }, dp(46), dp(46))
        }
    }

    private fun buildNavigation() {
        navigation.removeAllViews()
        navigation.setBackgroundColor(colors.panel)
        Page.entries.forEach { page ->
            val selected = page == currentPage
            val tint = if (selected) colors.accent else colors.muted
            val res = when (page) {
                Page.HOME -> R.drawable.ic_space
                Page.RUNNING -> R.drawable.ic_run
                Page.STORAGE -> R.drawable.ic_storage
                Page.SETTINGS -> R.drawable.ic_settings
            }
            val button = navigation.put(column(), 0, weight = 1f).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                minimumHeight = dp(50)
                contentDescription = page.title
                press { if (page == currentPage) rows?.list?.smoothScrollToPosition(0) else navigate(page) }
            }
            button.put(icon(res, tint).apply {
                background = shape(if (selected) colors.wash else Color.TRANSPARENT, 15)
                pad(0, 4)
            }, dp(54), dp(30))
            button.put(txt(page.title, 11, tint, selected), WRAP_CONTENT, top = 3)
        }
    }

    private fun buildPage() {
        content.removeAllViews()
        errorPanel = null
        rows = if (currentPage == Page.SETTINGS) null else InstanceList(this, currentPage)
        if (currentPage == Page.SETTINGS) {
            renderSettings(model.state.value)
        } else {
            content.addView(rows!!.list, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        renderedState = null
        rows?.render(model.state.value)
        updateBack()
    }

    internal fun navigate(page: Page) {
        if (page != Page.HOME && searching) {
            searching = false
            query = ""
            hideKeyboard()
        }
        currentPage = page
        buildToolbar()
        buildNavigation()
        buildPage()
        if (page == Page.STORAGE) model.scanUsage()
    }

    internal fun search() {
        if (searching) return
        searching = true
        buildToolbar()
        updateBack()
    }

    private fun closeSearch() {
        hideKeyboard()
        searching = false
        query = ""
        buildToolbar()
        rows?.render(model.state.value)
        rows?.list?.setSelection(0)
        updateBack()
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(toolbar.windowToken, 0)
    }

    private fun updateBack() {
        back.isEnabled = searching || currentPage != Page.HOME
    }

    internal fun changeOrder(value: Order) {
        order = value
        preferences.edit().putString("sort", value.name).apply()
        rows?.render(model.state.value)
        rows?.list?.setSelection(0)
    }

    internal fun addMenu() = sheet("添加到空间") {
        option(R.drawable.ic_phone, "从本机添加", "复制安装包；不复制原应用账号或数据") { model.chooseDeviceApp() }
        body.rule(colors)
        option(R.drawable.ic_folder, "导入 APK 文件", "分包请一次选择同版本的 base 和全部 split") { pickFiles() }
        if (model.state.value.apps.isNotEmpty()) {
            body.rule(colors)
            option(R.drawable.ic_copy, "新建独立实例", "从已导入应用创建空白实例") { newInstanceDialog() }
        }
    }

    private fun newInstanceDialog() = sheet("选择一个应用") {
        model.state.value.apps.forEach { app ->
            option(R.drawable.ic_space, app.label, "已创建 ${app.instances.size} 个独立实例") { model.create(app) }
        }
    }

    internal fun pickFiles() {
        try {
            documentPicker.launch(arrayOf("application/vnd.android.package-archive"))
        } catch (_: android.content.ActivityNotFoundException) {
            message("系统文件选择器当前不可用。")
        } catch (_: SecurityException) {
            message("系统拒绝打开文件选择器，请检查设备权限。")
        }
    }

    private fun render(state: SpaceState) {
        updateBack()
        if (state.busy != null) {
            busyText.text = if (state.busy == "正在检查安装包") "正在安全复制并验证 APK…" else state.busy
            cancelButton.visibility = if (state.busy == "正在检查安装包") View.VISIBLE else View.GONE
            blocker.visibility = View.VISIBLE
            return
        }
        blocker.visibility = View.GONE
        if (state.loading) return

        val previous = renderedState
        if (state.unavailable && currentPage != Page.SETTINGS) {
            if (errorPanel == null) {
                errorPanel = column().apply {
                    gravity = Gravity.CENTER
                    pad(24)
                    put(icon(R.drawable.ic_shield, colors.red).apply {
                        background = shape(colors.redWash, 20)
                        pad(17)
                    }, dp(70), dp(70))
                    put(txt("无法读取应用空间", 20, colors.ink, true), top = 21)
                    put(txt("为了保护数据，已暂停管理操作。请保留 UFrame Lite 和它的应用数据，并检查存储空间后重试。", 14, colors.body), top = 10)
                    put(button("重新读取", Color.WHITE, colors.primary) { model.reload() }, WRAP_CONTENT, top = 22)
                }
                content.removeAllViews()
                content.addView(errorPanel)
            }
        } else {
            errorPanel?.let(content::removeView)
            errorPanel = null
            if (previous == null || previous.apps != state.apps || previous.status != state.status ||
                previous.usage !== state.usage || previous.unavailable != state.unavailable
            ) {
                if (currentPage == Page.SETTINGS) renderSettings(state)
                else rows?.render(state)
                if (restorePosition != 0 || restoreOffset != 0) {
                    rows?.list?.setSelectionFromTop(restorePosition, restoreOffset)
                    restorePosition = 0
                    restoreOffset = 0
                }
            }
            if (currentPage == Page.STORAGE && state.usage == null && state.error == null) model.scanUsage()
        }
        renderedState = state
        val modal = state.error ?: state.review ?: state.deviceApps
        if (modal !== shownModal) {
            shownModal = modal
            when {
                state.error != null -> errorNotice(state.error)
                state.review != null -> reviewDialog(state.review)
                state.deviceApps != null -> deviceDialog(state.deviceApps)
            }
        }
        state.notice?.let { message(it); model.dismissNotice() }
    }

    private fun renderSettings(state: SpaceState) {
        val previous = (content.getChildAt(0) as? android.widget.ScrollView)?.scrollY ?: 0
        content.removeAllViews()
        content.addView(settings(state), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        content.getChildAt(0).post { content.getChildAt(0)?.scrollTo(0, previous) }
    }

    internal fun limitDialog() {
        val state = model.state.value.status
        val options = listOf(-1, 2, 4, 6, 8, 12, 16)
        sheet("并行进程上限") {
            text("同一个应用可能创建多个进程。系统回收策略仍生效；降低上限可能结束正在运行的实例。")
            options.forEach { limit ->
                val selected = if (limit == -1) state.automatic else !state.automatic && state.limit == limit
                option(R.drawable.ic_run, if (limit == -1) "自动（推荐）" else "$limit 个进程",
                    if (limit == -1) "当前上限 ${state.limit}" else null, selected = selected) {
                    if (!selected) sheet("应用并行上限？") {
                        text("调整并发上限不会删除实例文件。被停止的应用可能丢失尚未保存的页面内容。")
                        if (state.processes.isNotEmpty()) hint("当前有实例正在运行；更改可能中断它们。", true)
                        actions("确认调整") { model.setLimit(limit) }
                    }
                }
            }
        }
    }

    private fun reviewDialog(review: com.coke.nestspace.container.engine.ImportReview) {
        var accepted = false
        sheet("导入前核对", onDismiss = { if (!accepted) model.cancelImport() }) {
            val heading = body.put(row(), top = 8, bottom = 8)
            heading.put(icon(if (review.icon == null) R.drawable.ic_layer else R.drawable.ic_space, colors.accent)
                .apply { background = shape(colors.wash, 14); pad(12) }, dp(49), dp(49))
            val labels = heading.put(column(), 0, weight = 1f, start = 12)
            labels.put(txt(review.label, 17, colors.ink, true).limit(2))
            labels.put(txt(review.packageName, 12, colors.body).limit(2), top = 4)
            body.rule(colors)
            fact("版本", version(review.versionName, review.versionCode))
            review.previousCode?.let { fact("当前版本", version(review.previousVersion, it)) }
            fact("安装文件", "${sizeOf(review.bytes)} · ${review.fileCount} 份")
            fact("最低系统", "API ${review.minSdk} · 当前 API ${Build.VERSION.SDK_INT}")
            if (review.nativeAbis.isNotEmpty()) fact("原生架构", review.nativeAbis.joinToString())
            signature(review.signature)
            val caution = when (review.kind) {
                ImportKind.NEW -> "新应用。请只导入来源可信的软件。"
                ImportKind.UPDATE, ImportKind.REPAIR -> "更新会停止该应用的实例进程，但保留磁盘数据。"
                ImportKind.IDENTICAL -> "该版本已导入。可选择新建空白实例，不会重复安装。"
                ImportKind.DOWNGRADE -> "此安装包版本较低，已阻止覆盖。"
            }
            hint(caution, review.kind == ImportKind.DOWNGRADE)
            text("签名摘要只协助比较版本一致性，不构成软件来源或安全认证。")
            when (review.kind) {
                ImportKind.IDENTICAL -> actions("新建实例") {
                    accepted = true
                    model.cancelImport()
                    model.create(review.packageName, review.label)
                }
                ImportKind.DOWNGRADE -> done()
                else -> actions("确认导入") {
                    accepted = true
                    model.confirmImport()
                }
            }
        }
    }

    private fun deviceDialog(available: List<com.coke.nestspace.container.engine.DeviceApp>) {
        var selected = false
        if (available.isEmpty()) {
            sheet("没有可导入的应用", onDismiss = model::cancelImport) {
                text("请改用 APK 文件。导入 APK 不会卸载或替换手机原装的应用。")
                actions("选择 APK") { model.cancelImport(); pickFiles() }
            }
            return
        }
        val installed = model.state.value.apps.map { it.packageName }.toSet()
        sheet("从本机添加", onDismiss = { if (!selected) model.cancelImport() }, scroll = false) {
            val field = body.put(input("搜索应用名称或包名", colors))
            val count = body.put(txt("共 ${available.size} 个可见启动应用", 12, colors.muted), top = 10, start = 4)
            val results = body.put(android.widget.ListView(this@MainActivity).apply {
                divider = null
                isVerticalScrollBarEnabled = true
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            }, height = dp(resources.configuration.screenHeightDp.minus(250).coerceIn(120, 430)), weight = 1f)
            val adapter = object : android.widget.BaseAdapter() {
                private var matches = available
                override fun getCount() = matches.size
                override fun getItem(position: Int) = matches[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
                    val app = getItem(position)
                    val line = row()
                    line.pad(6, 10)
                    val text = line.put(column(), 0, weight = 1f)
                    text.put(txt(app.label, 15, colors.ink, true).limit(2))
                    text.put(txt(app.packageName, 12, colors.muted).limit(), top = 4)
                    if (app.packageName in installed) line.put(txt("已添加", 12, colors.muted), WRAP_CONTENT, start = 7)
                    return line
                }
                fun filter(query: String) {
                    matches = available.filter { it.label.contains(query, true) || it.packageName.contains(query, true) }
                    notifyDataSetChanged()
                }
            }
            results.adapter = adapter
            results.setOnItemClickListener { _, _, position, _ ->
                selected = true
                val app = adapter.getItem(position)
                dialog.dismiss()
                model.inspect(ImportSource.Installed(app.packageName))
            }
            field.doAfterTextChanged {
                adapter.filter(it?.toString().orEmpty().trim())
                count.text = "${adapter.count} 个应用"
                results.setSelection(0)
            }
            body.rule(colors, 4)
            option(R.drawable.ic_folder, "改为选择 APK 文件", "不需要系统安装权限") {
                selected = true
                pickFiles()
            }
        }
    }

    internal fun errorNotice(error: EngineResult.Error) = sheet("操作未完成") {
        text(error.message.take(700))
        hint("错误码  ${error.code}")
        done()
    }

    internal fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
