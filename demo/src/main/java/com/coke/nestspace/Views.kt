package com.coke.nestspace

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import com.coke.nestspace.data.VirtualApp
import dev.uframe.lite.R
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
internal fun View.dp(value: Int) = context.dp(value)
internal fun Context.sizeOf(bytes: Long) = if (bytes == 0L) "0 B" else Formatter.formatShortFileSize(this, bytes)
internal fun Context.shape(color: Int, radius: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
}

internal class Palette(context: Context) {
    val canvas = context.getColor(R.color.space_canvas)
    val panel = context.getColor(R.color.space_panel)
    val ink = context.getColor(R.color.space_ink)
    val body = context.getColor(R.color.space_body)
    val muted = context.getColor(R.color.space_muted)
    val accent = context.getColor(R.color.space_accent)
    val wash = context.getColor(R.color.space_wash)
    val line = context.getColor(R.color.space_line)
    val positive = context.getColor(R.color.space_positive)
    val positiveWash = context.getColor(R.color.space_positive_wash)
    val red = context.getColor(R.color.space_red)
    val redWash = context.getColor(R.color.space_red_wash)
    val faint = context.getColor(R.color.space_faint)
    val primary = 0xff5051df.toInt()
}

internal fun View.pad(horizontal: Int, vertical: Int = horizontal) =
    setPadding(dp(horizontal), dp(vertical), dp(horizontal), dp(vertical))

internal fun View.press(fill: Int = Color.TRANSPARENT, radius: Int = 14, action: () -> Unit) {
    val feedback = ColorStateList.valueOf(if (fill == Color.WHITE) 0x174041be else 0x204b5ad0)
    background = RippleDrawable(feedback, context.shape(fill, radius), context.shape(Color.WHITE, radius))
    isFocusable = true
    setOnClickListener { action() }
}

internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
internal fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

internal fun <T : View> LinearLayout.put(
    child: T,
    width: Int = MATCH_PARENT,
    height: Int = WRAP_CONTENT,
    weight: Float = 0f,
    start: Int = 0,
    top: Int = 0,
    end: Int = 0,
    bottom: Int = 0
): T {
    addView(child, LinearLayout.LayoutParams(width, height, weight).apply {
        marginStart = dp(start)
        topMargin = dp(top)
        marginEnd = dp(end)
        bottomMargin = dp(bottom)
    })
    return child
}

internal fun Context.txt(label: CharSequence, size: Int, color: Int, strong: Boolean = false) =
    TextView(this).apply {
        text = label
        textSize = size.toFloat()
        setTextColor(color)
        includeFontPadding = false
        if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        if (strong && size >= 18) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setLineSpacing(dp(2).toFloat(), 1f)
    }

internal fun TextView.limit(lines: Int = 1): TextView = apply {
    maxLines = lines
    ellipsize = TextUtils.TruncateAt.END
}

internal fun Context.icon(resource: Int, color: Int, description: String? = null) = ImageView(this).apply {
    setImageResource(resource)
    imageTintList = ColorStateList.valueOf(color)
    contentDescription = description
    if (description == null) importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

internal fun Context.iconButton(resource: Int, color: Int, label: String, click: () -> Unit) =
    icon(resource, color, label).apply {
        pad(12)
        press(radius = 24, action = click)
        ViewCompat.setTooltipText(this, label)
    }

internal fun Context.button(label: String, color: Int, fill: Int, symbol: Int = 0, click: () -> Unit) =
    txt(label, 15, color, true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        pad(14, 10)
        if (symbol != 0) {
            val drawable = checkNotNull(getDrawable(symbol)).mutate()
            drawable.setTint(color)
            drawable.setBounds(0, 0, dp(18), dp(18))
            setCompoundDrawablesRelative(drawable, null, null, null)
            compoundDrawablePadding = dp(5)
        }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
            }
        }
        press(fill, 14, click)
    }

internal fun Context.input(hintText: String, colors: Palette) = EditText(this).apply {
    hint = hintText
    setTextColor(colors.ink)
    setHintTextColor(colors.muted)
    setSingleLine()
    textSize = 15f
    background = shape(colors.faint, 14)
    minHeight = dp(50)
    pad(15, 10)
    isSaveEnabled = false
}

internal fun LinearLayout.rule(colors: Palette, inset: Int = 0) =
    put(View(context).apply { setBackgroundColor(colors.line) }, height = 1, start = inset)

internal fun LinearLayout.section(title: String, colors: Palette, top: Int = 22) =
    put(context.txt(title, 14, colors.body, true), top = top, bottom = 10, start = 3)

internal fun LinearLayout.group(colors: Palette, margin: Int = 0) =
    put(context.column().apply {
        background = context.shape(colors.panel, 20)
        clipToOutline = true
    }, top = margin)

internal fun LinearLayout.option(
    colors: Palette,
    icon: Int,
    title: String,
    description: String? = null,
    danger: Boolean = false,
    selected: Boolean = false,
    click: () -> Unit
) {
    val line = put(context.row())
    line.pad(15, 11)
    line.minimumHeight = dp(if (description == null) 55 else 69)
    val accent = if (danger) colors.red else colors.accent
    line.put(context.icon(icon, accent).apply {
        background = context.shape(if (danger) colors.redWash else colors.wash, 11)
        pad(8)
    }, dp(36), dp(36))
    val copy = line.put(context.column(), 0, weight = 1f, start = 13, end = 8)
    copy.put(context.txt(title, 15, if (danger) colors.red else colors.ink, true))
    if (!description.isNullOrBlank()) copy.put(context.txt(description, 12, colors.muted), top = 4)
    line.put(context.icon(if (selected) R.drawable.ic_check else R.drawable.ic_right,
        if (selected) colors.accent else colors.muted), dp(17), dp(17))
    line.press(action = click)
}

internal class AppMark(private val host: MainActivity, size: Int = 52) : FrameLayout(host) {
    private val colors = host.colors
    private val image = ImageView(host)
    private val fallback = context.txt("", size * 43 / 100, Color.WHITE, true)
    private val badge = context.txt("", 10, colors.ink, true)
    private var request: kotlinx.coroutines.Job? = null
    private var lastKey: Pair<String, Long>? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val side = dp(size - 4)
        fallback.gravity = Gravity.CENTER
        addView(fallback, LayoutParams(side, side, Gravity.START or Gravity.TOP))
        addView(image, LayoutParams(side, side, Gravity.START or Gravity.TOP))
        badge.gravity = Gravity.CENTER
        badge.minWidth = dp(21)
        badge.pad(5, 2)
        addView(badge, LayoutParams(WRAP_CONTENT, dp(21), Gravity.END or Gravity.BOTTOM))
    }

    fun bind(app: VirtualApp, number: String? = null) {
        badge.text = number
        badge.visibility = if (number == null) GONE else VISIBLE
        badge.background = context.shape(colors.wash, 12).apply { setStroke(dp(2), host.colors.panel) }
        val key = app.packageName to app.updatedAt
        if (key == lastKey) return
        request?.cancel()
        lastKey = key
        val label = app.label.trim().ifBlank { app.packageName }
        fallback.text = label.substring(0, label.offsetByCodePoints(0, 1)).uppercase()
        val shades = listOf(0xff5a55db, 0xff107b9e, 0xffb55638, 0xff14826b, 0xff8b50c3, 0xff2f6ecc)
        fallback.background = context.shape(shades[app.packageName.hashCode().ushr(1) % shades.size].toInt(), 14)
        fallback.visibility = VISIBLE
        image.setImageDrawable(null)
        request = host.lifecycleScope.launch {
            val bitmap = try {
                host.model.workspace.icon(app)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (bitmap != null && key == lastKey) {
                image.setImageBitmap(bitmap)
                fallback.visibility = GONE
            }
        }
    }
}
