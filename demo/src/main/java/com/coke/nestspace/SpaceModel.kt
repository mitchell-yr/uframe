package com.coke.nestspace

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.coke.nestspace.container.engine.DeviceApp
import com.coke.nestspace.container.engine.EngineResult
import com.coke.nestspace.container.engine.ImportReview
import com.coke.nestspace.container.engine.ImportSource
import com.coke.nestspace.container.engine.LibraryReadException
import com.coke.nestspace.container.engine.SpaceUsage
import com.coke.nestspace.container.engine.WorkspaceStatus
import com.coke.nestspace.data.VirtualApp
import com.coke.nestspace.data.VirtualInstance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val SPACE = "virtual-1"

internal enum class Page(val title: String) {
    HOME("空间"), RUNNING("运行"), STORAGE("存储"), SETTINGS("设置")
}

internal enum class Order(val title: String) {
    RECENT("最近使用"), CREATED("最新添加"), TITLE("应用名称")
}

internal data class Entry(
    val app: VirtualApp,
    val instance: VirtualInstance,
    val open: Boolean,
    val processes: Int
) {
    val number = instance.id.removePrefix("instance-")
    val title = instance.nickname.ifBlank { app.label.ifBlank { app.packageName } }
    val defaultName = "实例 $number"
    val detail = if (instance.nickname.isBlank()) defaultName else "${app.label} · $defaultName"
    val description = "$title · $detail"
    val pinned = instance.pinnedAt > 0
    val running = open || processes > 0
    val key = app.packageName to instance.id
}

internal data class SpaceState(
    val apps: List<VirtualApp> = emptyList(),
    val status: WorkspaceStatus = WorkspaceStatus(),
    val loading: Boolean = true,
    val unavailable: Boolean = false,
    val busy: String? = null,
    val review: ImportReview? = null,
    val deviceApps: List<DeviceApp>? = null,
    val error: EngineResult.Error? = null,
    val notice: String? = null,
    val usage: SpaceUsage? = null
) {
    val entries by lazy {
        apps.flatMap { app ->
            app.instances.map { instance ->
                val key = app.packageName to instance.id
                Entry(app, instance, key in status.open, status.processes[key] ?: 0)
            }
        }
    }
}

internal class SpaceModel(application: Application) : AndroidViewModel(application) {
    val workspace = AppGraph.workspace(application)
    private val current = MutableStateFlow(SpaceState())
    val state = current.asStateFlow()
    private var task: Job? = null
    private var sampling = false
    private var scan: Job? = null
    private var revision = 0
    val transferred = MutableStateFlow(0L)

    init {
        reload()
    }

    fun reload() = operate("正在读取空间", refresh = true) { EngineResult.Ok(Unit) }

    suspend fun sample() {
        if (sampling || current.value.let { it.loading || it.unavailable || it.busy != null }) return
        val version = revision
        sampling = true
        try {
            val snapshot = workspace.status(SPACE)
            if (revision == version && current.value.status != snapshot) change { copy(status = snapshot) }
        } catch (failure: RuntimeException) {
            if (failure is CancellationException) throw failure
            Log.w("UFrameLite", "Cannot refresh workspace status", failure)
        } finally {
            sampling = false
        }
    }

    fun scanUsage(force: Boolean = false) {
        if (scan?.isActive == true || (!force && current.value.usage != null) ||
            current.value.let { it.loading || it.unavailable || it.busy != null }
        ) return
        scan = viewModelScope.launch {
            try {
                val measured = workspace.usage(SPACE)
                change { copy(usage = measured) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                change { copy(error = EngineResult.Error("STORAGE_UNAVAILABLE", "存储统计暂不可用，请稍后刷新。")) }
            }
        }
    }

    fun inspect(source: ImportSource) {
        if (current.value.review != null) return
        transferred.value = 0L
        change { copy(deviceApps = null) }
        operate("正在检查安装包", refresh = false) {
            workspace.preview(SPACE, source) { transferred.value = it }.also { result ->
                if (result is EngineResult.Ok) change { copy(review = result.value) }
            }
        }
    }

    fun chooseDeviceApp() = operate("正在读取本机应用", refresh = false) {
        val available = workspace.deviceApps()
        change { copy(deviceApps = available) }
        EngineResult.Ok(Unit)
    }

    fun cancelImport() {
        if (current.value.busy == "正在检查安装包") task?.cancel()
        val pending = current.value.review
        change { copy(deviceApps = null, review = null) }
        if (pending != null) viewModelScope.launch(Dispatchers.IO) { pending.close() }
    }

    fun confirmImport() {
        val review = current.value.review ?: return
        if (current.value.busy != null) return
        change { copy(review = null) }
        operate("正在安装", "已加入空间：${review.label}") { workspace.confirmImport(review) }
    }

    fun create(app: VirtualApp) = create(app.packageName, app.label)

    fun create(name: String, label: String) = operate("正在创建实例", "已为 $label 新建独立实例") {
        workspace.createInstance(SPACE, name)
    }

    fun launch(entry: Entry) = operate(if (entry.open) "正在切换" else "正在启动") {
        workspace.launch(SPACE, entry.app.packageName, entry.instance.id)
    }

    fun stop(entry: Entry) = operate("正在停止", "已停止 ${entry.title}") {
        workspace.stopInstance(entry.app, entry.instance.id)
    }

    fun stopApp(app: VirtualApp) = operate("正在停止应用", "已停止 ${app.label} 的全部实例") {
        workspace.stop(SPACE, app.packageName)
    }

    fun stopRunning(entries: List<Entry>) = operate("正在结束任务", "已停止所选运行实例") {
        for (item in entries) {
            val stopped = workspace.stopInstance(item.app, item.instance.id)
            if (stopped is EngineResult.Error) return@operate stopped
        }
        EngineResult.Ok(Unit)
    }

    fun name(entry: Entry, nickname: String) = operate("正在保存", "实例名称已保存") {
        workspace.rename(entry.app, entry.instance.id, nickname)
    }

    fun pin(entry: Entry) = operate("正在保存", if (entry.pinned) "已取消置顶" else "已置顶") {
        workspace.setPinned(entry.app, entry.instance.id, !entry.pinned)
    }

    fun clearCache(entry: Entry) = operate("正在清理缓存", "已清理此实例缓存") {
        workspace.clearCache(entry.app, entry.instance.id)
    }

    fun delete(entry: Entry) = operate("正在删除实例", "实例已删除") {
        workspace.deleteInstance(SPACE, entry.app.packageName, entry.instance.id)
    }

    fun uninstall(app: VirtualApp) = operate("正在移除应用", "已从空间移除 ${app.label}") {
        workspace.uninstall(SPACE, app.packageName)
    }

    fun setLimit(limit: Int) = operate("正在调整进程上限", "已保存并行设置") {
        workspace.setProcessLimit(limit)
    }

    fun dismissNotice() = change { copy(notice = null) }
    fun dismissError() = change { copy(error = null) }

    private fun operate(
        action: String,
        success: String? = null,
        refresh: Boolean = true,
        perform: suspend () -> EngineResult<*>
    ) {
        if (current.value.busy != null) return
        revision++
        if (refresh) scan?.cancel()
        change { copy(busy = action, error = null, notice = null) }
        task = viewModelScope.launch {
            try {
                val result = perform()
                if (result is EngineResult.Error) change { copy(error = result) }
                if (refresh) {
                    when (val list = workspace.listInstalled(SPACE)) {
                        is EngineResult.Ok -> change {
                            copy(apps = list.value, loading = false, unavailable = false, usage = null)
                        }
                        is EngineResult.Error -> change { copy(error = list, unavailable = true) }
                    }
                    val snapshot = workspace.status(SPACE)
                    change { copy(status = snapshot) }
                }
                if (result is EngineResult.Ok && success != null) change { copy(notice = success) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: LibraryReadException) {
                change { copy(unavailable = true, error = EngineResult.Error(
                    "LIBRARY_READ_FAILED", "空间记录读取不完整。为保护已有数据，已暂停写入。请勿卸载宿主或清除其数据。"
                )) }
            } catch (failure: Exception) {
                Log.e("UFrameLite", "Operation failed: $action", failure)
                change { copy(unavailable = loading || unavailable, error = EngineResult.Error(
                    "OPERATION_FAILED", "操作未完成（${failure.javaClass.simpleName}），请刷新后重试。"
                )) }
            } finally {
                change { copy(busy = null, loading = false) }
            }
        }
    }

    private inline fun change(transform: SpaceState.() -> SpaceState) {
        current.value = current.value.transform()
    }

    override fun onCleared() {
        current.value.review?.close()
        super.onCleared()
    }
}
