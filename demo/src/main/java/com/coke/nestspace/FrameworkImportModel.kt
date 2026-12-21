package com.coke.nestspace

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.coke.nestspace.container.engine.EngineResult
import com.coke.nestspace.container.engine.ImportReview
import com.coke.nestspace.container.engine.ImportSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface FrameworkImportState {
    data object Loading : FrameworkImportState
    data object Committing : FrameworkImportState
    data class Ready(val review: ImportReview) : FrameworkImportState
    data class Failed(val message: String, val status: String = "failed") : FrameworkImportState
    data class Finished(val status: String, val message: String) : FrameworkImportState
}

internal class FrameworkImportModel(application: Application) : AndroidViewModel(application) {
    private val workspace = AppGraph.workspace(application)
    private val mutableState = MutableStateFlow<FrameworkImportState>(FrameworkImportState.Loading)
    val state = mutableState.asStateFlow()
    private var inspectedUri: String? = null
    private var task: kotlinx.coroutines.Job? = null

    fun inspect(uri: Uri) {
        if (inspectedUri == uri.toString() || mutableState.value !is FrameworkImportState.Loading) return
        inspectedUri = uri.toString()
        task = viewModelScope.launch {
            try {
                when (val result = workspace.preview(SPACE, ImportSource.Documents(listOf(uri))) {}) {
                    is EngineResult.Ok -> mutableState.value = FrameworkImportState.Ready(result.value)
                    is EngineResult.Error -> mutableState.value =
                        FrameworkImportState.Failed(result.message, resultStatus(result.code))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e("UFrameLite", "Host-requested APK review failed", failure)
                mutableState.value = FrameworkImportState.Failed("检查 APK 时发生错误，请重新选择文件。")
            }
        }
    }

    fun confirm() {
        val ready = mutableState.value as? FrameworkImportState.Ready ?: return
        mutableState.value = FrameworkImportState.Committing
        task = viewModelScope.launch {
            try {
                when (val result = workspace.confirmImport(ready.review)) {
                    is EngineResult.Ok -> mutableState.value =
                        FrameworkImportState.Finished("ok", "已将 ${result.value.label} 导入 UFrame Lite。")
                    is EngineResult.Error -> mutableState.value =
                        FrameworkImportState.Failed(result.message)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e("UFrameLite", "Host-requested APK import failed", failure)
                mutableState.value = FrameworkImportState.Failed("导入未完成，请返回并重新检查 APK。")
            } finally {
                if (mutableState.value is FrameworkImportState.Failed) ready.review.close()
            }
        }
    }

    fun dismissReview() {
        val previous = mutableState.value
        if (previous is FrameworkImportState.Ready) {
            mutableState.value = FrameworkImportState.Loading
            viewModelScope.launch(Dispatchers.IO) {
                withContext(NonCancellable) { previous.review.close() }
            }
        }
    }

    fun cancel(message: String = "用户取消导入。") {
        if (mutableState.value is FrameworkImportState.Committing) return
        complete("cancelled", message)
    }

    fun complete(status: String, message: String) {
        task?.cancel()
        task = null
        val previous = mutableState.value
        mutableState.value = FrameworkImportState.Finished(status, message)
        if (previous is FrameworkImportState.Ready) {
            viewModelScope.launch(Dispatchers.IO) {
                withContext(NonCancellable) { previous.review.close() }
            }
        }
    }

    private fun resultStatus(code: String) = when {
        code.contains("PERMISSION", ignoreCase = true) ||
            code.contains("DENIED", ignoreCase = true) -> "permission_denied"
        code.contains("ENGINE", ignoreCase = true) ||
            code.contains("LIBRARY", ignoreCase = true) -> "engine_unavailable"
        else -> "invalid_input"
    }

    override fun onCleared() {
        (mutableState.value as? FrameworkImportState.Ready)?.review?.close()
        super.onCleared()
    }
}
