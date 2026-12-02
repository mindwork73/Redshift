package ru.redpillcloud.redshift

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.redpillcloud.redshift.ui.AppLanguage
import ru.redpillcloud.redshift.ui.LocalizationState
import java.util.Locale

/** The home screen showed "0 0 КБ/с" on Russian phones: the locale was applied twice. */
class FormatSpeedTest {
    private val savedLocale = Locale.getDefault()
    private val savedLanguage = LocalizationState.currentLanguage

    @After
    fun restore() {
        Locale.setDefault(savedLocale)
        LocalizationState.currentLanguage = savedLanguage
    }

    @Test
    fun russianPhoneRussianApp() {
        Locale.setDefault(Locale("ru", "RU"))
        LocalizationState.currentLanguage = AppLanguage.RU
        assertEquals("0,0", LocalizationState.formatSpeed(0.0))
        assertEquals("12,5", LocalizationState.formatSpeed(12.5))
        assertEquals("1 234,5", LocalizationState.formatSpeed(1234.5))
    }

    @Test
    fun russianPhoneEnglishApp() {
        Locale.setDefault(Locale("ru", "RU"))
        LocalizationState.currentLanguage = AppLanguage.EN
        assertEquals("1,234.5", LocalizationState.formatSpeed(1234.5))
    }

    @Test
    fun germanApp() {
        Locale.setDefault(Locale.US)
        LocalizationState.currentLanguage = AppLanguage.DE
        assertEquals("0,0", LocalizationState.formatSpeed(0.0))
    }
}
