package com.coke.nestspace.container

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

internal class LaunchLoadingView(context: Context, label: String?) : LinearLayout(context) {
    private val progress = ProgressBar(context)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Color.WHITE)
        addView(progress)
        addView(TextView(context).apply {
            text = "正在启动 " + label.orEmpty()
            setTextColor(0xff21354c.toInt())
            textSize = 17f
        })
    }

    fun stopAndAwait() {
        progress.visibility = GONE
    }
}
