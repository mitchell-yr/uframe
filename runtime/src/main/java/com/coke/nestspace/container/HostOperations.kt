package com.coke.nestspace.container

import android.app.ActivityManager
import android.os.Build
import android.os.Process
import android.os.UserHandle

internal fun ActivityManager.moveOwnTaskToFront(taskId: Int): Boolean {
    val task = appTasks.firstOrNull { task ->
        val info = task.taskInfo ?: return@firstOrNull false
        val current = if (Build.VERSION.SDK_INT >= 29) info.taskId else info.id
        current == taskId
    } ?: return false
    task.moveToFront()
    return true
}

internal fun requireCurrentUser(user: UserHandle) {
    if (user != Process.myUserHandle()) throw SecurityException("Cross-user broadcasts are not supported")
}
