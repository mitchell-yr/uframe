package com.coke.nestspace

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import android.app.Activity
import android.widget.Toast
import com.coke.nestspace.container.engine.ImportKind
import com.coke.nestspace.container.engine.ImportReview
import dev.uframe.lite.R
import kotlinx.coroutines.launch

/** The sole exported v1 route. It never changes the regular home-task policy. */
class FrameworkEntryActivity : ComponentActivity() {
    private lateinit var model: FrameworkImportModel
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model = ViewModelProvider(this)[FrameworkImportModel::class.java]
        val action = intent.action
        val protocol = intent.getIntExtra(FrameworkContract.EXTRA_VERSION, -1)
        val requestId = intent.getStringExtra(FrameworkContract.EXTRA_REQUEST_ID)
        if (protocol != FrameworkContract.PROTOCOL_VERSION) {
            finishWith("unsupported_api", "此请求使用了不支持的对接协议。", requestId)
            return
        }
        if (requestId.isNullOrBlank() || requestId.length > 128) {
            finishWith("invalid_input", "请求编号无效，请从助手重新发起。", requestId)
            return
        }
        when (action) {
            FrameworkContract.ACTION_OPEN -> {
                if (intent.data != null) {
                    finishWith("invalid_input", "打开请求不应包含文件 URI。", requestId)
                    return
                }
                try {
                    startActivity(Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    finishWith("ok", "已打开 UFrame Lite。", requestId)
                } catch (failure: Exception) {
                    finishWith("engine_unavailable", "无法打开 UFrame Lite 首页。", requestId)
                }
            }
            FrameworkContract.ACTION_IMPORT_APK -> handleImport(requestId)
            else -> finishWith("unsupported_capability", "不支持此框架操作。", requestId)
        }
    }

    private fun handleImport(requestId: String) {
        val uri: Uri? = intent.data
        if (intent.type != APK_TYPE || uri == null || uri.scheme != "content"
            || uri.authority.isNullOrBlank()) {
            finishWith("invalid_input", "APK 必须通过 content:// 文件 URI 传入。", requestId)
            return
        }
        if (checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            finishWith("permission_denied", "助手没有授予所选 APK 的临时读取权限。", requestId)
            return
        }
        setContentView(createScreen())
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                model.state.collect { state ->
                    when (state) {
                        FrameworkImportState.Loading -> showLoading()
                        FrameworkImportState.Committing -> showCommitting()
                        is FrameworkImportState.Ready -> showReview(state.review)
                        is FrameworkImportState.Failed -> showFailure(state.message, state.status, requestId)
                        is FrameworkImportState.Finished -> if (!handled) {
                            handled = true
                            finishWith(state.status, state.message, requestId)
                        }
                    }
                }
            }
        }
        model.inspect(uri)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!handled) model.cancel()
            }
        })
    }

    private fun createScreen(): View {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.space_canvas))
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        root.put(txt("导入 APK", 22, Palette(this).ink, true), bottom = 10)
        root.put(txt("由 GGLuaTool 请求 · UFrame Lite", 13, Palette(this).muted), bottom = 14)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        body = column()
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun showLoading() {
        body.removeAllViews()
        body.put(txt("正在读取并检查 APK…", 16, Palette(this).ink, true), top = 18, bottom = 8)
        body.put(txt("文件只通过已授权的 content:// URI 读取。", 13, Palette(this).body))
    }

    private fun showCommitting() {
        body.removeAllViews()
        body.put(txt("正在导入 APK…", 16, Palette(this).ink, true), top = 18, bottom = 8)
        body.put(txt("请稍候，安装记录和文件正在写入。", 13, Palette(this).body))
    }

    private fun showReview(review: ImportReview) {
        body.removeAllViews()
        val colors = Palette(this)
        body.put(txt(review.label, 20, colors.ink, true), top = 8, bottom = 4)
        body.put(txt(review.packageName, 13, colors.muted), bottom = 8)
        rootFact("APK 版本", version(review.versionName, review.versionCode))
        rootFact("文件大小", sizeOf(review.bytes))
        rootFact("最低系统", "API ${review.minSdk}")
        if (review.nativeAbis.isNotEmpty()) rootFact("处理器架构", review.nativeAbis.joinToString())
        rootFact("安装操作", when (review.kind) {
            ImportKind.NEW -> "首次添加"
            ImportKind.IDENTICAL -> "已存在相同安装包"
            ImportKind.UPDATE -> "更新现有安装包"
            ImportKind.DOWNGRADE -> "拒绝降级"
            ImportKind.REPAIR -> "修复现有安装包"
        })
        body.put(txt("签名摘要 · SHA-256", 12, colors.muted), top = 14)
        body.put(txt(review.signature.chunked(8).joinToString(" "), 12, colors.body)
            .apply { typeface = android.graphics.Typeface.MONOSPACE }, top = 5)
        body.put(txt("仅导入来源可信的应用。导入后的应用与框架共享宿主 UID 和权限，框架不能隔离恶意代码。", 13, colors.red)
            .apply { setLineSpacing(dp(3).toFloat(), 1f); setPadding(dp(12), dp(12), dp(12), dp(12)); background = shape(colors.redWash, 14) },
            top = 18, bottom = 14)
        val allowed = review.kind != ImportKind.DOWNGRADE && review.kind != ImportKind.IDENTICAL
        if (review.kind == ImportKind.DOWNGRADE) {
            body.put(button("返回助手", Color.WHITE, colors.primary) {
                model.complete("failed", "所选版本低于已导入版本，未替换安装包。")
            })
        } else if (review.kind == ImportKind.IDENTICAL) {
            body.put(txt("安装包完全相同，没有重复导入。", 14, colors.body), top = 3, bottom = 9)
            body.put(button("返回助手", Color.WHITE, colors.primary) {
                model.complete("ok", "该安装包已存在，没有重复导入。")
            })
        } else {
            body.put(button(if (allowed) when (review.kind) {
                ImportKind.UPDATE -> "确认更新"
                ImportKind.REPAIR -> "确认修复"
                else -> "确认导入"
            } else "确认导入", Color.WHITE, colors.primary) { model.confirm() })
            body.put(button("取消", colors.body, colors.faint) { model.cancel() }, top = 7)
        }
    }

    private fun showFailure(message: String, status: String, requestId: String) {
        body.removeAllViews()
        val colors = Palette(this)
        body.put(txt("无法导入 APK", 20, colors.ink, true), top = 14, bottom = 8)
        body.put(txt(message, 14, colors.body), bottom = 18)
        body.put(button("返回助手", Color.WHITE, colors.primary) {
            if (!handled) {
                handled = true
                finishWith(status, message, requestId)
            }
        })
    }

    private fun rootFact(label: String, value: String) {
        val colors = Palette(this)
        val line = body.put(row(), top = 7, bottom = 5)
        line.put(txt(label, 13, colors.muted), dp(94), end = 8)
        line.put(txt(value, 13, colors.ink).apply { gravity = Gravity.END }, 0, weight = 1f)
    }

    private fun finishWith(status: String, message: String, requestId: String?) {
        val result = Intent()
            .putExtra(FrameworkContract.EXTRA_VERSION, FrameworkContract.PROTOCOL_VERSION)
            .putExtra(FrameworkContract.EXTRA_REQUEST_ID, requestId)
            .putExtra(FrameworkContract.EXTRA_STATUS, status)
            .putExtra(FrameworkContract.EXTRA_MESSAGE, message)
        setResult(if (status == "cancelled") Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
        finish()
    }

    companion object {
        private const val APK_TYPE = "application/vnd.android.package-archive"
    }
}
