package com.coke.nestspace

internal object FrameworkContract {
    const val PERMISSION = "mituran.gglua.tool.permission.USE_FRAMEWORK"
    const val ACTION_OPEN = "mituran.gglua.tool.framework.action.OPEN"
    const val ACTION_IMPORT_APK = "mituran.gglua.tool.framework.action.IMPORT_APK"
    const val API_MIN = "mituran.gglua.tool.framework.api.min"
    const val API_MAX = "mituran.gglua.tool.framework.api.max"
    const val CAPABILITIES = "mituran.gglua.tool.framework.capabilities"
    const val PROTOCOL_VERSION = 1
    const val EXTRA_VERSION = "ggframework.protocol_version"
    const val EXTRA_REQUEST_ID = "ggframework.request_id"
    const val EXTRA_STATUS = "ggframework.status"
    const val EXTRA_MESSAGE = "ggframework.message"
    const val EXTRA_RESULT_URI = "ggframework.result_uri"
    const val CAPABILITY_OPEN = "open"
    const val CAPABILITY_IMPORT = "import-apk"
}
