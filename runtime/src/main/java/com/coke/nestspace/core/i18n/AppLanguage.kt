package com.coke.nestspace.core.i18n

import java.util.Locale

object AppLanguage {
    fun tr(zh: String, en: String) = if (Locale.getDefault().language == "zh") zh else en
}
