package li.gkd.app.settings

import android.app.LocaleManager
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import li.gkd.app.app
import li.gkd.app.appScope
import li.gkd.app.notif.NotificationChannels
import li.gkd.app.notif.NotificationDispatcher
import priv.kit.ui.PrivilegeUi

/** System settings can change while the application process is stopped. */
fun syncSystemLanguage() {
    if (SettingsRepository.settings.value.languageTag != "en") {
        SettingsRepository.updateSettings { it.copy(languageTag = "en") }
    }
    applyAppLanguage("en")
}

@Suppress("UNUSED_PARAMETER")
actual fun applyAppLanguage(languageTag: String?) {
    appScope.launch(Dispatchers.Main.immediate) {
        val locale = Locale.ENGLISH
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = app.getSystemService(LocaleManager::class.java)
            val current = manager.applicationLocales
            val currentTag = if (current.isEmpty) null else current[0].language
            if (currentTag != "en") {
                manager.applicationLocales = LocaleList.forLanguageTags("en")
            }
        } else {
            val config = Configuration(app.resources.configuration).apply { setLocale(locale) }
            @Suppress("DEPRECATION")
            app.resources.updateConfiguration(config, app.resources.displayMetrics)
        }
        val changed = AppLanguage.locale.value != locale
        AppLanguage.applyLocale(locale)
        PrivilegeUi.setLocale(locale)
        if (changed) {
            NotificationChannels.initialize()
            NotificationDispatcher.refreshForegroundLanguages()
        }
    }
}
