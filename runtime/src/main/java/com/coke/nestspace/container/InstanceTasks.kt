package com.coke.nestspace.container

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.util.Log

internal object InstanceTasks {
    private const val TAG = "UFrameTasks"
    private val hostSlots = buildMap {
        repeat(ContainerProcessPool.SLOT_COUNT) { slot ->
            put(ContainerProcessPool.activityClass(slot).name, slot)
            put(ContainerProcessPool.isolatedActivityClass(slot).name, slot)
        }
    }

    fun identify(intent: Intent, spaceId: String, sessionId: String) {
        intent.identifier = "$spaceId:$sessionId"
        intent.data = Uri.Builder().scheme("uframe").authority("task")
            .appendPath(spaceId).appendPath(sessionId).build()
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                Intent.FLAG_ACTIVITY_MULTIPLE_TASK
        )
    }

    private inline fun forEachHost(
        context: Context,
        action: (ActivityManager.AppTask, ActivityManager.RecentTaskInfo, Int) -> Unit
    ) {
        val tasks = try {
            context.getSystemService(ActivityManager::class.java)?.appTasks.orEmpty()
        } catch (failure: RuntimeException) {
            Log.w(TAG, "Cannot list host tasks", failure)
            return
        }
        for (task in tasks) {
            try {
                val info = task.taskInfo ?: continue
                val root = info.baseIntent.component ?: info.baseActivity ?: continue
                if (root.packageName != context.packageName) continue
                val slot = hostSlots[root.className] ?: continue
                action(task, info, slot)
            } catch (failure: RuntimeException) {
                Log.w(TAG, "Host task unavailable", failure)
            }
        }
    }

    fun openInstances(context: Context, spaceId: String): Set<Pair<String, String>> = buildSet {
        forEachHost(context) { _, info, slot ->
            if (info.numActivities == 0) return@forEachHost
            val owner = ContainerProcessPool.ownerOfSlot(slot) ?: return@forEachHost
            val data = info.baseIntent.data ?: return@forEachHost
            if (data.scheme != "uframe" || data.authority != "task") return@forEachHost
            val path = data.pathSegments
            if (path.size == 2 && path[0] == spaceId &&
                path[1].substringBefore('|') == "${owner.packageName}@${owner.instanceId}"
            ) add(owner.packageName to owner.instanceId)
        }
    }

    fun resume(context: Context, intent: Intent, slot: Int): Boolean {
        forEachHost(context) { task, info, hostSlot ->
            val root = info.baseIntent
            if (slot != hostSlot || root.component != intent.component || root.data != intent.data) return@forEachHost
            if (info.numActivities == 0 || !ContainerProcessPool.isProcessAlive(context, slot)) {
                task.finishAndRemoveTask()
                return false
            }
            task.moveToFront()
            return true
        }
        return false
    }

    fun remove(context: Context, slot: Int) {
        forEachHost(context) { task, _, hostSlot ->
            if (slot == hostSlot) task.finishAndRemoveTask()
        }
    }

    fun removeRetiredTasks(context: Context) {
        forEachHost(context) { task, _, slot ->
            if (ContainerProcessPool.ownerOfSlot(slot) == null) task.finishAndRemoveTask()
        }
    }

    @Suppress("DEPRECATION")
    fun describe(host: StageAActivity) {
        if (host.headless || host.mirrorMode) return
        val session = host.session ?: return
        val spec = session.spec
        val number = spec.instanceId.removePrefix("instance-")
        val title = spec.instanceNickname.ifBlank { "实例 $number" }
        val label = "${spec.label.ifBlank { spec.packageName }} · $title"
        try {
            host.setTaskDescription(ActivityManager.TaskDescription(label, icon(session, number)))
        } catch (failure: RuntimeException) {
            Log.w(TAG, "Cannot label host task", failure)
        }
    }

    private fun icon(session: ContainerSession, number: String): Bitmap {
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val resource = session.spec.applicationInfo.icon
        val hasIcon = resource != 0 && runCatching {
            val drawable = session.resources.getDrawable(resource, null)
            drawable.setBounds(0, 0, 88, 88)
            drawable.draw(canvas)
        }.isSuccess
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        if (!hasIcon) {
            paint.color = 0xff2256bc.toInt()
            canvas.drawCircle(43f, 43f, 43f, paint)
            paint.color = Color.WHITE
            paint.textSize = 48f
            val label = session.spec.label.ifBlank { session.spec.packageName }
            canvas.drawText(label.substring(0, label.offsetByCodePoints(0, 1)), 43f, 59f, paint)
        }
        paint.color = Color.WHITE
        canvas.drawCircle(72f, 72f, 25f, paint)
        paint.color = 0xff172947.toInt()
        canvas.drawCircle(72f, 72f, 22f, paint)
        paint.color = Color.WHITE
        paint.textSize = 30f
        paint.textSize *= (36f / paint.measureText(number)).coerceAtMost(1f)
        canvas.drawText(number, 72f, 72f - (paint.ascent() + paint.descent()) / 2f, paint)
        return bitmap
    }
}
