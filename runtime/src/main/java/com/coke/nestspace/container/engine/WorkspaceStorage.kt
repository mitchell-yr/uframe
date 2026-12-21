package com.coke.nestspace.container.engine

import android.content.Context
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import com.coke.nestspace.container.ContainerContextStorage
import com.coke.nestspace.container.runtime.VirtualStorageLayout
import com.coke.nestspace.core.files.safePathSegment
import java.io.File
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

class LibraryReadException(cause: Exception) : IOException("无法完整读取空间记录，已暂停写入。", cause)

internal fun readLibrary(file: File, atomic: AtomicFile): List<StoredApp> {
    if (!file.exists() && !File("${file.path}.bak").exists()) return emptyList()
    try {
        val document = atomic.openRead().bufferedReader().use { JSONObject(it.readText()) }
        require(document.optInt("version", 1) in 1..SPACE_STORE_VERSION)
        val records = document.getJSONArray("apps")
        val keys = mutableSetOf<Pair<String, String>>()
        return List(records.length()) { index ->
            val json = records.getJSONObject(index)
            val app = requireNotNull(StoredApp.fromJson(json))
            val name = app.packageName
            require(name != "." && name != ".." && name == safePathSegment(name))
            require(keys.add(app.spaceId to name))
            require(app.instances.size == json.getJSONArray("instances").length())
            require(app.instances.distinctBy { it.id }.size == app.instances.size)
            require(app.instances.all { it.id.matches(Regex("instance-[0-9]+")) })
            val packageDir = File(file.parentFile, "apps/$name")
            val installDir = requireNotNull(File(app.baseApkPath).parentFile)
            require(installDir.parentFile == packageDir && installDir.name !in setOf(".", ".."))
            require(app.payloadFiles().all { it.parentFile == installDir && it.name.endsWith(".apk") })
            app
        }
    } catch (failure: Exception) {
        throw LibraryReadException(failure)
    }
}

data class InstanceUsage(val packageName: String, val instanceId: String, val dataBytes: Long, val cacheBytes: Long)

data class SpaceUsage(val apkBytes: Long, val instances: List<InstanceUsage>, val partial: Boolean) {
    val cacheBytes = instances.sumOf { it.cacheBytes }
    val dataBytes = instances.sumOf { it.dataBytes }
    val totalBytes = apkBytes + cacheBytes + dataBytes
}

private fun File.mode(): Int? = try {
    Os.lstat(path).st_mode
} catch (failure: ErrnoException) {
    if (failure.errno == OsConstants.ENOENT) null else throw IOException(failure)
}

internal fun File.deleteTree(): Boolean {
    val pending = ArrayDeque<File>()
    val directories = ArrayDeque<File>()
    var removed = true
    pending.add(this)
    while (pending.isNotEmpty()) {
        val file = pending.removeLast()
        try {
            val mode = file.mode() ?: continue
            if (OsConstants.S_ISDIR(mode)) {
                directories.add(file)
                val children = file.listFiles()
                if (children == null) removed = false else pending.addAll(children)
            } else if (!file.delete()) {
                removed = false
            }
        } catch (_: IOException) {
            removed = false
        }
    }
    while (directories.isNotEmpty()) {
        if (!directories.removeLast().delete()) removed = false
    }
    return removed
}

internal class WorkspaceStorage(private val context: Context) {
    private fun dataRoot(name: String, id: String) = File(context.filesDir, "vspace/data/$name/$id")
    private fun externalRoot(name: String, id: String) = ContainerContextStorage.externalRootFor(context, name, id)

    private fun caches(root: File, external: File?) = listOfNotNull(
        File(root, "cache"),
        File(VirtualStorageLayout.deviceProtectedRoot(root), "cache"),
        external?.let { File(it, "cache") }
    )

    fun clearCache(name: String, id: String): EngineResult<Unit> {
        val root = dataRoot(name, id)
        var complete = true
        for (cache in caches(root, externalRoot(name, id))) {
            if (cache.canonicalFile != cache || !cache.deleteTree()) complete = false
        }
        return if (complete) EngineResult.Ok(Unit)
        else EngineResult.Error("CACHE_INCOMPLETE", "部分缓存无法清理，请检查存储状态。")
    }

    suspend fun measure(apps: List<StoredApp>): SpaceUsage {
        var partial = false
        var apks = 0L
        val entries = mutableListOf<InstanceUsage>()
        for (app in apps) {
            val name = app.packageName
            for (apk in app.payloadFiles()) {
                if (apk.isFile) apks += apk.length() else partial = true
            }
            for (instance in app.instances) {
                val id = instance.id
                val root = dataRoot(name, id)
                val external = externalRoot(name, id)
                if (external == null) partial = true
                val cacheDirs = caches(root, external)
                val pending = ArrayDeque<Pair<File, Boolean>>()
                pending.add(root to false)
                external?.let { pending.add(it to false) }
                var data = ContainerContextStorage.instancePrefBytes(context, name, id)
                var cache = 0L
                while (pending.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    val (file, cached) = pending.removeLast()
                    try {
                        val mode = file.mode() ?: continue
                        if (OsConstants.S_ISDIR(mode)) {
                            val children = file.listFiles()
                            if (children == null) partial = true
                            else children.forEach { pending.add(it to (cached || it in cacheDirs)) }
                        } else if (OsConstants.S_ISREG(mode)) {
                            if (cached) cache += file.length() else data += file.length()
                        }
                    } catch (_: IOException) {
                        partial = true
                    }
                }
                entries.add(InstanceUsage(name, id, data, cache))
            }
        }
        return SpaceUsage(apks, entries, partial)
    }
}
