package com.coke.nestspace.container

import android.app.Activity
import android.util.Log
import com.coke.nestspace.container.activity.TargetLifecycle
import java.lang.reflect.InvocationTargetException

private fun StageAActivity.foregroundStep(
    target: Activity,
    callback: String,
    action: () -> Unit
): Boolean {
    if (current !== target) return false
    return try {
        withTargetLoader(action)
        current === target
    } catch (failure: Throwable) {
        val cause = (failure as? InvocationTargetException)?.targetException ?: failure
        if (cause is VirtualMachineError || cause is ThreadDeath) throw cause
        Log.e("UFrameLifecycle", "$callback failed: ${target.javaClass.name}", cause)
        if (current === target) {
            stagedNavigationLaunches.clear()
            ContainerLaunchProgress.fail()
            runCatching { session?.recordRuntimeFailure("activity-$callback", cause) }
                .onFailure { Log.w("UFrameLifecycle", "Could not record lifecycle error", it) }
            showError("应用生命周期失败：$callback\n${cause.javaClass.name}\n请返回宿主后重新启动。")
        }
        false
    }
}

internal fun StageAActivity.restartForegroundTarget(target: Activity) {
    val restarted = foregroundStep(target, "onRestart") {
        if (!TargetLifecycle.perform(target, "performRestart", arrayOf<Any?>(false), strict = true)) {
            checkNotNull(session).instrumentation.callActivityOnRestart(target)
        }
    }
    if (restarted) targetStopped = false
}

internal fun StageAActivity.startForegroundTarget(target: Activity): Boolean {
    if (!targetStarted) {
        val started = foregroundStep(target, "onStart") {
            if (!TargetLifecycle.perform(
                    target, "performStart", arrayOf<Any?>("StageAActivity.onStart"), emptyArray(), strict = true
                )
            ) {
                checkNotNull(session).instrumentation.callActivityOnStart(target)
            }
        }
        if (!started) return false
        targetStarted = true
        dispatchTargetApplicationLifecycle("dispatchActivityStarted", target)
    }
    callTargetRestoreState(target)
    callTargetPostCreate(target)
    return current === target
}

internal fun StageAActivity.resumeForegroundTarget(target: Activity): Boolean {
    val resumed = foregroundStep(target, "onResume") {
        if (!TargetLifecycle.perform(
                target, "performResume", arrayOf<Any?>(false, "StageAActivity.onResume"), emptyArray(), strict = true
            )
        ) {
            checkNotNull(session).instrumentation.callActivityOnResume(target)
            TargetLifecycle.postResume(target)
        }
    }
    if (!resumed) return false
    targetResumed = true
    dispatchTargetApplicationLifecycle("dispatchActivityResumed", target)
    if (current === target && !targetAttached) InstanceTasks.describe(this)
    attachTarget(target)
    return current === target
}
