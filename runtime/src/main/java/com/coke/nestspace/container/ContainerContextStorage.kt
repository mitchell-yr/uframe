package com.coke.nestspace.container

import android.content.Context
import com.coke.nestspace.container.runtime.VirtualStorageLayout
import java.io.File

internal object ContainerContextStorage {
    fun clearPackagePrefs(base: Context, packageName: String) = clearPrefs(base, "${packageName}_instance-")

    fun clearInstancePrefs(base: Context, packageName: String, instanceId: String) =
        clearPrefs(base, "${packageName}_${instanceId}_")

    fun hasInstancePrefs(base: Context, packageName: String, instanceId: String): Boolean =
        matchingPrefs(base, "${packageName}_${instanceId}_").any()

    private fun clearPrefs(base: Context, suffix: String) {
        matchingPrefs(base, suffix).forEach { (storage, file) ->
            storage.deleteSharedPreferences(file.removeSuffix(".bak").removeSuffix(".xml"))
        }
    }

    private fun matchingPrefs(base: Context, suffix: String): Sequence<Pair<Context, String>> =
        sequenceOf(base to "ns_", base.createDeviceProtectedStorageContext() to "ns_device_")
            .flatMap { (storage, prefix) ->
                File(storage.dataDir, "shared_prefs").list().orEmpty().asSequence()
                    .filter { it.startsWith(prefix + suffix) && (it.endsWith(".xml") || it.endsWith(".xml.bak")) }
                    .map { storage to it }
            }

    fun instancePrefBytes(base: Context, packageName: String, instanceId: String): Long {
        val suffix = "${packageName}_${instanceId}_"
        var bytes = 0L
        matchingPrefs(base, suffix).forEach { (storage, file) ->
            val entry = File(storage.dataDir, "shared_prefs/$file")
            if (entry.isFile) bytes += entry.length()
        }
        return bytes
    }

    fun prefKey(packageName: String, instanceId: String, name: String, prefix: String): String =
        "$prefix${packageName}_${instanceId}_$name"

    fun externalRootFor(base: Context, packageName: String, instanceId: String): File? {
        val directory = VirtualStorageLayout.externalInstanceRoot(packageName, instanceId)
        val parent = base.getExternalFilesDir(null)?.parentFile ?: return null
        val expected = File(parent, "vspace")
        return directory.takeIf { it.parentFile == expected && it.canonicalFile == File(expected.canonicalFile, it.name) }
    }
}
