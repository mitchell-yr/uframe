package com.coke.nestspace

import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ListView
import androidx.core.widget.doAfterTextChanged
import com.coke.nestspace.container.engine.DeviceApp
import com.coke.nestspace.container.engine.ImportKind
import com.coke.nestspace.container.engine.ImportReview
import com.coke.nestspace.container.engine.ImportSource
import dev.uframe.lite.R

internal fun MainActivity.deviceDialog(available: List<DeviceApp>) {
    var selected = false
    val known = model.state.value.apps.associateBy { it.packageName }
    sheet("从本机添加", { if (!selected) model.cancelImport() }, scroll = false) {
        if (available.isEmpty()) {
            text("未找到可见的第三方启动器应用。也可以从文件选择器导入可信的 APK。")
            actions("导入 APK") { pickFiles() }
            return@sheet
        }
        val search = body.put(input("搜索应用名或包名", colors))
        val count = body.put(txt("", 12, colors.muted), top = 10, bottom = 7, start = 4)
        val list = body.put(ListView(host).apply {
            divider = null
            isVerticalScrollBarEnabled = true
            isFocusable = true
        }, height = dp((resources.configuration.screenHeightDp - 260).coerceIn(112, 425)), weight = 1f)
        val adapter = object : BaseAdapter() {
            var matches = available
            override fun getCount() = matches.size
            override fun getItem(position: Int) = matches[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, reuse: View?, parent: ViewGroup): View {
                val app = matches[position]
                val line = row().apply { pad(7, 11) }
                val copy = line.put(column(), 0, weight = 1f)
                copy.put(txt(app.label, 15, colors.ink, true).limit(2))
                copy.put(txt(app.packageName, 12, colors.muted).limit(), top = 4)
                val label = if (app.packageName in known) "已添加" else "选择"
                line.put(txt(label, 13, colors.accent), ViewGroup.LayoutParams.WRAP_CONTENT, start = 10)
                return line
            }
        }
        count.text = "可见的第三方应用 · ${available.size}"
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val item = adapter.getItem(position)
            selected = true
            dialog.dismiss()
            model.inspect(ImportSource.Installed(item.packageName))
        }
        search.doAfterTextChanged { input ->
            val term = input.toString().trim()
            adapter.matches = available.filter { it.label.contains(term, true) || it.packageName.contains(term, true) }
            adapter.notifyDataSetChanged()
            list.setSelection(0)
            count.text = if (adapter.count == 0) "未找到匹配的第三方应用" else "匹配应用 · ${adapter.count}"
        }
        text("仅复制所选安装包，不会读取原应用的账号或数据。")
    }
}

internal fun MainActivity.reviewDialog(review: ImportReview) {
    var submitted = false
    val title = when (review.kind) {
        ImportKind.NEW -> "确认添加应用"
        ImportKind.IDENTICAL -> "已添加相同应用"
        ImportKind.REPAIR -> "修复应用"
        ImportKind.UPDATE -> "确认更新应用"
        ImportKind.DOWNGRADE -> "不能降级安装"
    }
    sheet(title, { if (!submitted) model.cancelImport() }) {
        val heading = body.put(row(), top = 6, bottom = 8)
        val image = ImageView(host).apply {
            if (review.icon == null) {
                setImageResource(R.drawable.ic_layer)
                setColorFilter(colors.accent)
                background = shape(colors.wash, 15)
                pad(12)
            } else setImageBitmap(review.icon)
        }
        heading.put(image, dp(52), dp(52))
        val copy = heading.put(column(), 0, weight = 1f, start = 12)
        copy.put(txt(review.label, 17, colors.ink, true).limit(2))
        copy.put(txt(review.packageName, 12, colors.muted).limit(2), top = 4)
        body.rule(colors)
        fact("所选版本", version(review.versionName, review.versionCode))
        review.previousCode?.let { fact("现有版本", version(review.previousVersion, it)) }
        fact("文件大小", "${sizeOf(review.bytes)}  ·  ${review.fileCount} 个 APK")
        fact("最低系统", "API ${review.minSdk}")
        if (review.nativeAbis.isNotEmpty()) fact("原生架构", review.nativeAbis.joinToString())
        signature(review.signature)
        when (review.kind) {
            ImportKind.NEW -> hint("仅添加来源可信的应用。签名一致不等于安全，所有实例共享宿主的 UID 和权限。")
            ImportKind.UPDATE, ImportKind.REPAIR -> hint(
                "将停止该应用的全部 ${review.instanceCount} 个实例，替换共用安装包。保留实例目录，请先保存未完成的工作。", true
            )
            ImportKind.IDENTICAL -> hint("安装包内容完全相同，不会重复安装。需要多开时，可直接再建一个空白实例。")
            ImportKind.DOWNGRADE -> hint("所选版本低于当前版本。为避免旧版本损坏现有数据，未进行替换。", true)
        }
        when (review.kind) {
            ImportKind.IDENTICAL -> actions("新建实例") {
                submitted = true
                model.cancelImport()
                model.create(review.packageName, review.label)
            }
            ImportKind.DOWNGRADE -> done()
            else -> actions(when (review.kind) {
                ImportKind.REPAIR -> "确认修复"
                ImportKind.UPDATE -> "确认更新"
                else -> "确认添加"
            }) {
                submitted = true
                model.confirmImport()
            }
        }
    }
}
