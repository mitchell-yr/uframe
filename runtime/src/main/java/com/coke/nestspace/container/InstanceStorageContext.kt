package com.coke.nestspace.container

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import com.coke.nestspace.container.runtime.VirtualStorageLayout
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

abstract class InstanceStorageContext internal constructor(
    base: Context,
    dataRoot: File,
    private val storagePackage: String,
    private val storageInstance: String,
    private val protectedStorage: Boolean
) : ContextWrapper(base) {
    internal val activeDataRoot = if (protectedStorage) VirtualStorageLayout.deviceProtectedRoot(dataRoot) else dataRoot
    private val visibleDataRoot = File(if (protectedStorage) "/data/user_de/0" else "/data/user/0", storagePackage)
    internal var sharedPreferences = mutableMapOf<String, SharedPreferences>()

    internal fun storageName(name: String): String {
        require(name.isNotEmpty() && name != "." && name != ".." && '/' !in name && 0.toChar() !in name) {
            "Expected a single private storage name"
        }
        return name
    }

    private fun localFile(relative: String): File {
        val root = activeDataRoot.canonicalFile
        val file = File(root, relative)
        require(file.canonicalPath.startsWith(root.path + File.separator)) { "Path outside instance storage" }
        return file
    }

    private fun prepareParent(file: File): File {
        val parent = requireNotNull(file.parentFile)
        check(parent.isDirectory || parent.mkdirs() || parent.isDirectory) { "Cannot create instance directory" }
        return file
    }

    private fun directory(name: String): File = localFile(name).also {
        check(it.isDirectory || it.mkdirs() || it.isDirectory) { "Cannot create instance directory" }
    }

    override fun getFilesDir(): File = directory("files")
    override fun getCacheDir(): File = directory("cache")
    override fun getCodeCacheDir(): File = directory("code_cache")
    override fun getNoBackupFilesDir(): File = directory("no_backup")
    override fun getDir(name: String, mode: Int): File = directory("app_${storageName(name)}")

    private fun external(relative: String): File? {
        val root = VirtualStorageLayout.externalInstanceRoot(storagePackage, storageInstance)
        val directory = File(root, relative)
        if (directory.canonicalFile != File(root.canonicalFile, relative)) return null
        return directory.takeIf { it.isDirectory || it.mkdirs() || it.isDirectory }
    }

    override fun getExternalFilesDir(type: String?): File? =
        external(if (type.isNullOrEmpty()) "files" else "files/${storageName(type)}")

    override fun getExternalCacheDir(): File? = external("cache")
    override fun getObbDir(): File? = external("obb")
    override fun getObbDirs(): Array<File?> = arrayOf(obbDir)
    override fun getExternalFilesDirs(type: String?): Array<File?> = arrayOf(getExternalFilesDir(type))
    override fun getExternalCacheDirs(): Array<File?> = arrayOf(externalCacheDir)
    override fun getExternalMediaDirs(): Array<File?> = arrayOf(external("media"))

    override fun getFileStreamPath(name: String): File = File(filesDir, storageName(name))

    override fun openFileInput(name: String) = FileInputStream(localFile("files/${storageName(name)}"))

    override fun openFileOutput(name: String, mode: Int): FileOutputStream =
        FileOutputStream(prepareParent(localFile("files/${storageName(name)}")), mode and MODE_APPEND != 0)

    override fun deleteFile(name: String) = localFile("files/${storageName(name)}").delete()

    override fun fileList(): Array<String> = localFile("files").list() ?: emptyArray()

    private fun databaseRelativePath(name: String): String {
        if (!File(name).isAbsolute) return "databases/${storageName(name)}"
        val roots = mutableListOf(visibleDataRoot.path, activeDataRoot.path)
        if (!protectedStorage) roots.add("/data/data/$storagePackage")
        val root = requireNotNull(roots.firstOrNull { name.startsWith("$it/") }) { "Database outside instance" }
        val relative = name.removePrefix("$root/")
        relative.split('/').forEach { storageName(it) }
        return relative
    }

    override fun getDatabasePath(name: String): File {
        val relative = databaseRelativePath(name)
        return prepareParent(localFile(relative))
    }

    override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
        openOrCreateDatabase(name, mode, factory, null)

    override fun openOrCreateDatabase(
        name: String,
        mode: Int,
        factory: SQLiteDatabase.CursorFactory?,
        errorHandler: DatabaseErrorHandler?
    ): SQLiteDatabase {
        val path = prepareParent(localFile(databaseRelativePath(name)))
        var flags = SQLiteDatabase.CREATE_IF_NECESSARY
        if (mode and MODE_ENABLE_WRITE_AHEAD_LOGGING != 0) flags = flags or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
        if (mode and MODE_NO_LOCALIZED_COLLATORS != 0) flags = flags or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        return SQLiteDatabase.openDatabase(path.path, factory, flags, errorHandler)
    }

    override fun databaseList(): Array<String> = localFile("databases").list() ?: emptyArray()

    override fun deleteDatabase(name: String): Boolean = SQLiteDatabase.deleteDatabase(localFile(databaseRelativePath(name)))

    override fun deleteSharedPreferences(name: String): Boolean {
        val prefName = storageName(name)
        synchronized(sharedPreferences) {
            sharedPreferences.remove("$protectedStorage:$prefName")
            val prefix = if (protectedStorage) "ns_device_" else "ns_"
            val fallback = ContainerContextStorage.prefKey(storagePackage, storageInstance, prefName, prefix)
            val deleted = super.deleteSharedPreferences(fallback)
            val files = listOf(".xml", ".xml.bak", ".bak").map { localFile("shared_prefs/$prefName$it") }
            files.forEach { it.delete() }
            return deleted && files.none { it.exists() }
        }
    }

    override fun moveDatabaseFrom(sourceContext: Context, name: String): Boolean = false

    override fun moveSharedPreferencesFrom(sourceContext: Context, name: String): Boolean = false
}
