package com.coke.nestspace.container.engine

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import com.coke.nestspace.container.engine.install.ApkInstallException
import com.coke.nestspace.container.engine.install.ApkInstallInspector
import com.coke.nestspace.container.engine.install.StagedApkFiles
import com.coke.nestspace.container.engine.install.ValidatedApkInstall
import com.coke.nestspace.container.loader.ApkInspector
import com.coke.nestspace.container.loader.NativeLibs
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.text.Collator
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class DeviceApp(val packageName: String, val label: String)

sealed interface ImportSource {
    data class Documents(val files: List<Uri>) : ImportSource
    data class Installed(val packageName: String) : ImportSource
}

enum class ImportKind { NEW, IDENTICAL, UPDATE, DOWNGRADE, REPAIR }

class ImportReview internal constructor(
    internal val spaceId: String,
    internal val directory: File,
    internal val staged: StagedApkFiles,
    private val install: ValidatedApkInstall,
    private val before: StoredApp?,
    val icon: Bitmap?
) : Closeable {
    val packageName = install.packageName
    val label = install.base.label.ifBlank { packageName }
    val versionName = install.base.versionName
    val versionCode = install.base.versionCode
    val previousVersion = before?.versionName
    val previousCode = before?.versionCode
    val instanceCount = before?.instances?.size ?: 0
    val fileCount = staged.files.size
    val bytes = staged.files.sumOf { it.length() }
    val signature = install.signatureSha256
    val minSdk = install.base.minSdk
    val nativeAbis = staged.descriptors.flatMap { it.nativeAbis }.toSortedSet()
    val kind = when {
        before == null -> ImportKind.NEW
        !before.hasPayloadFiles() -> ImportKind.REPAIR
        before.versionCode > versionCode -> ImportKind.DOWNGRADE
        before.versionCode == versionCode && before.versionName == versionName &&
            (before.apkIndex?.takeIf { it.isCurrent() }?.matchesPayload(install.pendingDigests)
                ?: ApkPayloadIdentity.same(staged.files, before.payloadFiles())) -> ImportKind.IDENTICAL
        else -> ImportKind.UPDATE
    }

    internal fun verifyCurrent(candidate: ValidatedApkInstall, existing: StoredApp?) {
        if (before != existing || candidate.pendingDigestsByPath != install.pendingDigestsByPath) {
            throw ApkInstallException("REVIEW_EXPIRED", "文件或应用记录已变化，请重新选择并核对。")
        }
    }

    override fun close() {
        directory.deleteTree()
    }
}

internal fun StoredApp.payloadFiles() = listOf(File(baseApkPath)) + splitApkPaths.map(::File)
internal fun StoredApp.hasPayloadFiles() = payloadFiles().all { it.isFile }

internal class ImportReader(private val context: Context, private val engine: MiniContainerEngine) {
    private val root by lazy {
        File(context.cacheDir, "uframe-review").apply {
            listFiles()?.forEach { it.deleteTree() }
        }
    }

    @Suppress("DEPRECATION")
    private fun launchable(): List<ApplicationInfo> {
        val request = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return context.packageManager.queryIntentActivities(request, 0)
            .mapNotNull { it.activityInfo?.applicationInfo }
            .filter { info ->
                info.packageName != context.packageName && info.enabled &&
                    (info.flags and ApplicationInfo.FLAG_SYSTEM == 0 ||
                        info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0)
            }
            .distinctBy { it.packageName }
    }

    suspend fun deviceApps(): List<DeviceApp> = withContext(Dispatchers.IO) {
        val collator = Collator.getInstance(Locale.CHINA)
        launchable().map { info ->
            val label = runCatching { info.loadLabel(context.packageManager).toString() }.getOrNull()
            DeviceApp(info.packageName, label?.takeUnless { it.isBlank() } ?: info.packageName)
        }.sortedWith(compareBy(collator) { it.label })
    }

    private fun inputs(source: ImportSource): List<() -> InputStream> = when (source) {
        is ImportSource.Documents -> source.files.distinct().map { uri ->
            if (uri.scheme != "content") throw ApkInstallException("INVALID_URI", "请从系统文件选择器选择 APK。")
            val open = { context.contentResolver.openInputStream(uri) ?: throw IOException("无法读取文件") }
            open
        }
        is ImportSource.Installed -> {
            val app = launchable().firstOrNull { it.packageName == source.packageName }
                ?: throw ApkInstallException("APP_UNAVAILABLE", "应用已卸载或不可见，请重新选择。")
            val paths = listOf(app.publicSourceDir) + app.splitPublicSourceDirs.orEmpty()
            paths.map { path -> { File(path).inputStream() } }
        }
    }

    suspend fun prepare(
        spaceId: String,
        source: ImportSource,
        progress: (Long) -> Unit
    ): EngineResult<ImportReview> {
        var temporary: File? = null
        try {
            val review = withContext(Dispatchers.IO) {
                val openers = inputs(source)
                if (openers.size !in 1..128) {
                    throw ApkInstallException("INVALID_SELECTION", "请一次选择同一应用的 1 至 128 个 APK。")
                }
                val directory = File(root, UUID.randomUUID().toString())
                if (!directory.mkdirs()) throw IOException("无法准备临时目录")
                temporary = directory
                val budget = directory.usableSpace - 32L * 1024 * 1024
                val buffer = ByteArray(128 * 1024)
                var copied = 0L
                var nextReport = 0L
                val files = openers.mapIndexed { index, open ->
                    currentCoroutineContext().ensureActive()
                    val file = File(directory, "part-$index.apk")
                    open().use { input ->
                        file.outputStream().buffered().use { output ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                copied += count
                                if (copied > budget) throw ApkInstallException("NO_SPACE", "可用空间不足，请清理存储后重试。")
                                output.write(buffer, 0, count)
                                if (copied >= nextReport) {
                                    progress(copied)
                                    nextReport = copied + 1024 * 1024
                                }
                            }
                        }
                    }
                    if (file.length() == 0L) throw ApkInstallException("EMPTY_APK", "所选 APK 是空文件。")
                    if (!file.setReadOnly()) throw IOException("无法保护临时文件")
                    file
                }
                progress(copied)
                val staged = StagedApkFiles(files, files.map { file ->
                    currentCoroutineContext().ensureActive()
                    ApkInspector.inspect(context, file.path, requireLauncher = false)
                })
                val name = staged.descriptors.first().packageName
                if (name == context.packageName || source is ImportSource.Installed && name != source.packageName) {
                    throw ApkInstallException("INVALID_PACKAGE", "不能导入框架自身或与所选应用不符的安装包。")
                }
                val existing = engine.withLibrary { apps ->
                    apps.firstOrNull { it.spaceId == spaceId && it.packageName == name }
                }
                val validated = ApkInstallInspector.validate(staged, existing)
                if (validated.splits.any { it.versionCode != validated.base.versionCode }) {
                    throw ApkInstallException("SPLIT_VERSION", "分包与主包版本不同，请重新选择完整的一组 APK。")
                }
                val abis = staged.descriptors.flatMap { it.nativeAbis }.toSet()
                if (abis.isNotEmpty() && NativeLibs.supportedAbi(abis, NativeLibs.preferredHostAbi(context)) == null) {
                    throw ApkInstallException("ABI_MISMATCH", "设备不支持这个安装包的处理器架构：${abis.joinToString()}。")
                }
                val icon = loadAppIcon(context, validated.base.applicationInfo)
                ImportReview(spaceId, directory, staged, validated, existing, icon)
            }
            temporary = null
            return EngineResult.Ok(review)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: ApkInstallException) {
            return EngineResult.Error(failure.code, failure.message ?: failure.code)
        } catch (failure: SecurityException) {
            return EngineResult.Error("READ_DENIED", "无权读取安装包，请通过系统文件选择器重新选择。")
        } catch (failure: IOException) {
            return EngineResult.Error("READ_FAILED", "无法读写安装包，请检查文件与剩余空间后重试。")
        } catch (failure: IllegalStateException) {
            return EngineResult.Error("INVALID_APK", "无法解析安装包，请检查文件是否完整、是否为原始 APK。")
        } finally {
            temporary?.let { directory -> withContext(NonCancellable + Dispatchers.IO) { directory.deleteTree() } }
        }
    }
}
