package com.coke.nestspace

import android.app.Application
import android.os.Build
import android.widget.Toast
import com.coke.nestspace.container.ContainerProcessPool
import com.coke.nestspace.container.ContainerSessions
import com.coke.nestspace.container.InstanceTasks
import com.coke.nestspace.container.api.RuntimeHostHooks
import com.coke.nestspace.container.api.RuntimeHostIdentity
import com.coke.nestspace.container.identity.HostIdentity
import java.io.File

class NestSpaceApp : Application() {
    private var mainProcess = false

    override fun onCreate() {
        super.onCreate()
        RuntimeHostIdentity.packageName = packageName
        RuntimeHostHooks.openBrowser = { _, _ ->
            mainLooper.queue.addIdleHandler {
                Toast.makeText(this, "精简版未启用外部网页跳转", Toast.LENGTH_SHORT).show()
                false
            }
        }
        HostIdentity.captureProcess(this)
        ContainerSessions.installHostActivityInstrumentation(this)
        val process = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
            else File("/proc/self/cmdline").readText().substringBefore(0.toChar())
        mainProcess = process == packageName
        if (mainProcess) {
            InstanceTasks.removeRetiredTasks(this)
            ContainerProcessPool.retireStaleSlots(this)
            ContainerProcessPool.resetLaunchedFlagsAfterHostRestart(this)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (mainProcess) ContainerProcessPool.onTrimMemory(this, level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (mainProcess) ContainerProcessPool.onLowMemory(this)
    }
}
