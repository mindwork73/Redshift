package ru.redpillcloud.redshift.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.LayoutDirection
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AppLanguage(val code: String, val nativeName: String, val isRtl: Boolean) {
    EN("en", "English", false),
    RU("ru", "Русский", false),
    ZH_CN("zh-CN", "简体中文", false),
    ZH_TW("zh-TW", "繁體中文", false),
    FA("fa", "فارسی", true),
    ES("es", "Español", false),
    FR("fr", "Français", false),
    DE("de", "Deutsch", false),
    JA("ja", "日本語", false),
    KO("ko", "한국어", false),
    AR("ar", "العربية", true),
    TR("tr", "Türkçe", false),
    VI("vi", "Tiếng Việt", false),
    ID("id", "Bahasa Indonesia", false),
    HI("hi", "हिन्दी", false),
    PT_BR("pt-BR", "Português (Brasil)", false),
    IT("it", "Italiano", false),
    UK("uk", "Українська", false),
    KK("kk", "Қазақша", false),
    HE("he", "עברית", true)
}

object LocalizationState {
    var currentLanguage by mutableStateOf(AppLanguage.EN)
    var followSystem by mutableStateOf(true)

    fun getLayoutDirection(): LayoutDirection {
        return if (currentLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    }

    // Locale-aware formatting
    fun formatSpeed(speed: Double): String {
        val pattern = when (currentLanguage) {
            AppLanguage.DE, AppLanguage.FR, AppLanguage.RU, AppLanguage.UK, AppLanguage.KK -> "#,##0.0"
            else -> "#,##0.0"
        }
        // Format with fixed US symbols first and localise below. With the device locale the
        // number already came out as "0,0" on Russian phones, and the replacements below then
        // turned it into "0 0".
        val df = DecimalFormat(pattern, java.text.DecimalFormatSymbols(Locale.US))
        val formatted = df.format(speed)
        return when (currentLanguage) {
            AppLanguage.DE, AppLanguage.FR -> formatted.replace('.', ',')
            AppLanguage.RU, AppLanguage.UK, AppLanguage.KK -> formatted.replace(',', ' ').replace('.', ',')
            else -> formatted
        }
    }

    fun formatDate(timestamp: Long): String {
        val pattern = when (currentLanguage) {
            AppLanguage.RU, AppLanguage.UK, AppLanguage.KK, AppLanguage.DE, AppLanguage.FR, AppLanguage.IT, AppLanguage.ES -> "dd.MM.yyyy"
            AppLanguage.JA, AppLanguage.KO, AppLanguage.ZH_CN, AppLanguage.ZH_TW -> "yyyy/MM/dd"
            else -> "MM/DD/yyyy"
        }
        val sdf = SimpleDateFormat(pattern, Locale.US)
        return sdf.format(Date(timestamp))
    }
}
