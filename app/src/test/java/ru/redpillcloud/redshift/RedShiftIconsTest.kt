package ru.redpillcloud.redshift

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.redpillcloud.redshift.ui.icons.AppIcons

class RedShiftIconsTest {
    @Test fun allIconsBuildOnSharedGrid() {
        val icons = listOf(AppIcons.Home, AppIcons.Servers, AppIcons.Public, AppIcons.Settings,
            AppIcons.Person, AppIcons.Add, AppIcons.ArrowForward, AppIcons.ArrowBack, AppIcons.Check,
            AppIcons.ChevronRight, AppIcons.Cloud, AppIcons.ContentPaste, AppIcons.DataUsage,
            AppIcons.Delete, AppIcons.Info, AppIcons.Lock, AppIcons.Logout, AppIcons.NetworkPing,
            AppIcons.Notifications, AppIcons.PowerSettingsNew, AppIcons.Refresh, AppIcons.SdStorage,
            AppIcons.Share, AppIcons.Shield, AppIcons.Sort, AppIcons.Search, AppIcons.VerifiedUser,
            AppIcons.ServerPin, AppIcons.Crown, AppIcons.Zap, AppIcons.Gauge, AppIcons.EyeOff,
            AppIcons.More, AppIcons.ArrowDown, AppIcons.ArrowUp, AppIcons.Route)
        icons.forEach { assertEquals(24f, it.viewportWidth, 0f); assertEquals(24f, it.viewportHeight, 0f) }
    }
}
