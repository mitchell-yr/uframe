package com.coke.nestspace.container.engine

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import com.coke.nestspace.container.ContainerProcessPool
import com.coke.nestspace.container.InstanceTasks
import com.coke.nestspace.data.VirtualApp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class WorkspaceStatus(
    val open: Set<Pair<String, String>> = emptySet(),
    val processes: Map<Pair<String, String>, Int> = emptyMap(),
    val limit: Int = ContainerProcessPool.SLOT_COUNT,
    val automatic: Boolean = true
)

class Workspace internal constructor(
    private val context: Context,
    private val engine: MiniContainerEngine
) : ContainerEngine by engine {
    private val reader = ImportReader(context, engine)
    private val storage = WorkspaceStorage(context)
    private val icons = LruCache<String, Bitmap>(64)

    suspend fun deviceApps() = reader.deviceApps()

    suspend fun preview(spaceId: String, source: ImportSource, progress: (Long) -> Unit) =
        reader.prepare(spaceId, source, progress)

    suspend fun confirmImport(review: ImportReview): EngineResult<VirtualApp> {
        try {
            return when (review.kind) {
                ImportKind.DOWNGRADE -> EngineResult.Error("DOWNGRADE", "为保护现有数据，不能覆盖为较低版本。")
                ImportKind.IDENTICAL -> EngineResult.Error("ALREADY_INSTALLED", "已导入相同版本，可直接新建实例。")
                else -> engine.commitImport(review)
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { review.close() }
        }
    }

    @Suppress("DEPRECATION")
    suspend fun icon(app: VirtualApp): Bitmap? {
        val key = "${app.spaceId}/${app.packageName}/${app.updatedAt}"
        icons.get(key)?.let { return it }
        val record = engine.withLibrary { apps ->
            apps.firstOrNull { it.spaceId == app.spaceId && it.packageName == app.packageName && it.updatedAt == app.updatedAt }
        } ?: return null
        return withContext(Dispatchers.IO) {
            val info = context.packageManager.getPackageArchiveInfo(record.baseApkPath, 0)?.applicationInfo
                ?: return@withContext null
            info.sourceDir = record.baseApkPath
            info.publicSourceDir = record.baseApkPath
            info.splitSourceDirs = record.splitApkPaths.toTypedArray()
            info.splitPublicSourceDirs = info.splitSourceDirs
            loadAppIcon(context, info)?.also { icons.put(key, it) }
        }
    }

    suspend fun status(spaceId: String): WorkspaceStatus = engine.withLibrary { apps ->
        val pool = ContainerProcessPool
        val names = apps.filter { it.spaceId == spaceId }.mapTo(hashSetOf()) { it.packageName }
        val counts = mutableMapOf<Pair<String, String>, Int>()
        for (slot in 0 until pool.SLOT_COUNT) {
            val owner = pool.ownerOfSlot(slot) ?: continue
            if (owner.packageName !in names || !pool.isProcessAlive(context, slot)) continue
            val key = owner.packageName to owner.instanceId
            counts[key] = (counts[key] ?: 0) + 1
        }
        WorkspaceStatus(
            InstanceTasks.openInstances(context, spaceId),
            counts,
            pool.slotLimit(context),
            pool.slotLimitMode(context) == pool.AUTO_SLOT_LIMIT
        )
    }

    suspend fun setProcessLimit(limit: Int): EngineResult<Unit> = engine.withLibrary {
        val pool = ContainerProcessPool
        require(limit == pool.AUTO_SLOT_LIMIT || limit in 1..pool.SLOT_COUNT)
        pool.applySlotLimit(context, limit)
        EngineResult.Ok(Unit)
    }

    suspend fun usage(spaceId: String): SpaceUsage {
        val records = engine.withLibrary { apps -> apps.filter { it.spaceId == spaceId } }
        return withContext(Dispatchers.IO) { storage.measure(records) }
    }

    suspend fun rename(app: VirtualApp, id: String, nickname: String) = edit(app, id) {
        val name = nickname.trim().filterNot(Char::isISOControl)
        require(name.length <= 24)
        it.copy(nickname = name)
    }

    suspend fun setPinned(app: VirtualApp, id: String, pinned: Boolean) = edit(app, id) {
        it.copy(pinnedAt = if (pinned) System.currentTimeMillis() else 0L)
    }

    suspend fun stopInstance(app: VirtualApp, id: String) = withInstance(app, id) { record, instance ->
        ContainerProcessPool.closeInstance(context, record.packageName, instance.id)
        EngineResult.Ok(Unit)
    }

    suspend fun clearCache(app: VirtualApp, id: String) = withInstance(app, id) { record, instance ->
        ContainerProcessPool.closeInstance(context, record.packageName, instance.id)
        storage.clearCache(record.packageName, instance.id)
    }

    private suspend fun edit(
        app: VirtualApp,
        id: String,
        update: (StoredInstance) -> StoredInstance
    ) = withInstance(app, id) { record, selected ->
        val changes = record.instances.map { if (it.id == selected.id) update(it) else it }
        try {
            engine.saveInstanceLocked(record.copy(instances = changes))
            EngineResult.Ok(Unit)
        } catch (_: IOException) {
            EngineResult.Error("SAVE_FAILED", "无法保存更改，请检查存储空间。")
        }
    }

    private suspend fun withInstance(
        app: VirtualApp,
        id: String,
        action: (StoredApp, StoredInstance) -> EngineResult<Unit>
    ): EngineResult<Unit> = engine.withLibrary { records ->
        val record = records.firstOrNull { it.spaceId == app.spaceId && it.packageName == app.packageName }
            ?: return@withLibrary EngineResult.Error("APP_NOT_FOUND", "应用已移除。")
        val created = app.instances.firstOrNull { it.id == id }?.createdAt
        val selected = record.instances.firstOrNull { it.id == id && it.createdAt == created }
            ?: return@withLibrary EngineResult.Error("INSTANCE_NOT_FOUND", "实例已变化，请刷新后再试。")
        action(record, selected)
    }
}

internal fun loadAppIcon(context: Context, info: ApplicationInfo): Bitmap? {
    if (info.icon == 0) return null
    return try {
        val icon = info.loadIcon(context.packageManager)
        Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also {
            icon.setBounds(0, 0, it.width, it.height)
            icon.draw(Canvas(it))
        }
    } catch (_: RuntimeException) {
        null
    }
}
