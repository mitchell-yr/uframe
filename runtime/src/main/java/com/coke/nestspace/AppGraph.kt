package com.coke.nestspace

import android.content.Context
import com.coke.nestspace.container.InstanceTasks
import com.coke.nestspace.container.engine.ContainerEngine
import com.coke.nestspace.container.engine.MiniContainerEngine
import com.coke.nestspace.container.engine.Workspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AppGraph {
    private var current: Workspace? = null

    @Synchronized
    fun workspace(context: Context): Workspace = current ?: context.applicationContext.let {
        Workspace(it, MiniContainerEngine(it)).also { workspace -> current = workspace }
    }

    fun engine(context: Context): ContainerEngine = workspace(context)

    suspend fun openInstances(context: Context, spaceId: String): Set<Pair<String, String>> =
        withContext(Dispatchers.IO) { InstanceTasks.openInstances(context.applicationContext, spaceId) }
}
