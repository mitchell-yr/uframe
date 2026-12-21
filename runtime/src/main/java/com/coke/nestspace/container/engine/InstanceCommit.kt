package com.coke.nestspace.container.engine

import android.content.Context
import com.coke.nestspace.container.ContainerContextStorage
import com.coke.nestspace.container.runtime.VirtualStorageLayout
import com.coke.nestspace.container.vpm.ContainerPermissionStore
import java.io.IOException

internal fun SpaceStore.commitApp(apps: MutableMap<String, StoredApp>, key: String, record: StoredApp) {
    save((apps + (key to record)).values)
    apps[key] = record
}

private fun InstanceRuntimeCoordinator.occupied(context: Context, packageName: String, id: String): Boolean =
    dataDirFor(packageName, id).exists() ||
        VirtualStorageLayout.externalInstanceRoot(packageName, id).exists() ||
        ContainerPermissionStore.stateFile(context, packageName, id).exists() ||
        ContainerContextStorage.hasInstancePrefs(context, packageName, id)

internal fun InstanceRuntimeCoordinator.firstUnusedInstanceId(context: Context, packageName: String): String {
    var number = 1
    while (occupied(context, packageName, "instance-$number")) number++
    return "instance-$number"
}

internal fun InstanceRuntimeCoordinator.prepareInstance(
    context: Context,
    app: StoredApp,
    commit: (StoredApp) -> Unit
): StoredApp {
    val packageName = app.packageName
    val instanceId = app.nextInstanceId { candidate -> occupied(context, packageName, candidate) }
    val root = dataDirFor(packageName, instanceId)
    if (!root.mkdirs()) throw IOException("Cannot create instance directory")
    try {
        ensureInstanceDirs(packageName, instanceId, requireNew = true)
        val instance = StoredInstance(instanceId, System.currentTimeMillis(), 0L)
        return app.copy(instances = app.instances + instance).also(commit)
    } catch (failure: Exception) {
        root.listFiles()?.filter { it.isDirectory }?.forEach { it.delete() }
        root.delete()
        throw failure
    }
}
