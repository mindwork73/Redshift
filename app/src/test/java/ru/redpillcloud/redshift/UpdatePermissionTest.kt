package ru.redpillcloud.redshift

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSigningInfo
import ru.redpillcloud.redshift.service.UpdateChecker
import ru.redpillcloud.redshift.ui.UpdatePrompt
import ru.redpillcloud.redshift.ui.t

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdatePermissionTest {
    // Other host tests mutate Compose state without starting a recomposer.
    // Deliver pending snapshot notifications before the rule's first idle check.
    @get:Rule(order = 0)
    val pendingSnapshots = object : org.junit.rules.ExternalResource() {
        override fun before() {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
    }

    @get:Rule(order = 1) val ui = createComposeRule()

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test fun batteryHintWrapsAtLargeFontSize() {
        ui.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, 1.4f)) {
                Box(Modifier.width(280.dp)) {
                    ru.redpillcloud.redshift.ui.settings.BackgroundPowerRow()
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(t("background_power_hint"), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val hint = layouts.single()
        assertTrue("Expected wrapped text, got ${hint.lineCount} line(s) at ${hint.size}", hint.lineCount > 1)
        assertFalse(hint.hasVisualOverflow)
        assertFalse(hint.isLineEllipsized(hint.lineCount - 1))
    }

    @Test fun batteryPromptNeedsExplicitTapAndDoesNotReopenOnReturn() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val launches = shadowOf(app)
        val screen = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply {
                currentState = Lifecycle.State.RESUMED
            }
        }
        ui.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides screen) {
                ru.redpillcloud.redshift.ui.settings.BackgroundPowerRow()
            }
        }
        ui.waitForIdle()
        fun requests() = generateSequence { launches.nextStartedActivity }.filter {
            it.action == android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
        }.toList()
        assertTrue(requests().isEmpty())
        ui.onNodeWithText(t("background_power")).performClick()
        ui.waitForIdle()
        assertEquals("package:${app.packageName}", requests().single().dataString)
        ui.runOnIdle {
            screen.lifecycle.currentState = Lifecycle.State.STARTED
            screen.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        ui.waitForIdle()
        assertTrue(requests().isEmpty())
    }

    @Test fun cachedUpdateReturnsFromPermissionAndOpensInstaller() = permissionRoundTrip(false)
    @Test fun resumeWithoutSettingsResultStillOpensInstallerOnce() = permissionRoundTrip(true)
    @Test fun pendingUpdateSurvivesProcessLossAndRejectsChangedFiles() =
        permissionRoundTrip(false, receiptOnly = true)

    private fun permissionRoundTrip(omitResult: Boolean, receiptOnly: Boolean = false) {
        val screen = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply {
                currentState = Lifecycle.State.RESUMED
            }
        }
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val pm = ctx.packageManager
        val shadow = shadowOf(pm)
        val current = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_PROVIDERS or PackageManager.GET_META_DATA or PackageManager.GET_ACTIVITIES)
        val signing = Shadow.newInstanceOf(SigningInfo::class.java)
        Shadow.extract<ShadowSigningInfo>(signing).setSignatures(arrayOf(Signature("aa55")))
        current.signingInfo = signing
        shadow.installPackage(current)
        val apk = File(ctx.cacheDir,"apk/redshift-update.apk")
        apk.parentFile!!.mkdirs()
        apk.writeText("simulated update")
        val digest = MessageDigest.getInstance("SHA-256").digest(apk.readBytes()).joinToString("") { "%02x".format(it) }
        assertNotNull(pm.resolveContentProvider(ctx.packageName + ".fileprovider", 0))
        var installs = 0
        val update = UpdateChecker.UpdateInfo("9.0.0","v9","", "https://www.redpillcloud.ru/app/RedShift-9.0.0.apk", apk.length(), digest)
        shadow.setPackageArchiveInfo(apk.absolutePath, PackageInfo().apply {
            packageName = ctx.packageName
            longVersionCode = current.longVersionCode + 1
            signingInfo = signing
        })
        shadow.setCanRequestPackageInstalls(false)
        if (receiptOnly) {
            val receipt = File(ctx.cacheDir,"pending-install.json")
            try {
                kotlinx.coroutines.runBlocking {
                    assertTrue(UpdateChecker.rememberPermissionRequest(ctx, update))
                    val next = UpdateChecker.takePendingUpdate(ctx)!!
                    assertEquals(update.sha256, next.sha256)
                    assertEquals(update.apkUrl, next.apkUrl)
                    assertEquals(apk, UpdateChecker.cachedApk(ctx, next))
                    assertNull(UpdateChecker.takePendingUpdate(ctx))
                    assertTrue(UpdateChecker.rememberPermissionRequest(ctx, update))
                    receipt.writeText(org.json.JSONObject(receipt.readText()).put("created", 1L).toString())
                    assertNull(UpdateChecker.takePendingUpdate(ctx))
                    assertTrue(UpdateChecker.rememberPermissionRequest(ctx, update))
                    receipt.writeText("{")
                    assertNull(UpdateChecker.takePendingUpdate(ctx))
                    assertTrue(UpdateChecker.rememberPermissionRequest(ctx, update))
                    apk.appendText("corrupt")
                    assertNull(UpdateChecker.takePendingUpdate(ctx))
                    assertFalse(UpdateChecker.rememberPermissionRequest(ctx, update))
                    assertFalse(receipt.exists())
                }
            } finally { apk.delete(); receipt.delete() }
            return
        }
        var permissionLaunches = 0
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I,O> onLaunch(requestCode: Int, contract: ActivityResultContract<I,O>, input: I, options: ActivityOptionsCompat?) {
                    assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, (input as Intent).action)
                    permissionLaunches++
                    shadow.setCanRequestPackageInstalls(permissionLaunches == 2)
                    if (omitResult) {
                        screen.lifecycle.currentState = Lifecycle.State.STARTED
                        screen.lifecycle.currentState = Lifecycle.State.RESUMED
                    } else {
                        screen.lifecycle.currentState = Lifecycle.State.STARTED
                        dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                        screen.lifecycle.currentState = Lifecycle.State.RESUMED
                    }
                }
            }
        }
        try {
            ui.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner, LocalLifecycleOwner provides screen) {
                    // AndroidX FileProvider expects Android path separators. On Windows,
                    // observe the handoff immediately before it builds the content URI.
                    UpdatePrompt(update) { _, file ->
                        assertEquals(apk, file)
                        assertTrue(UpdateChecker.canInstall(ctx))
                        installs++
                        true
                    }
                }
            }
            repeat(2) { attempt ->
                val label = t("update_permission_button")
                ui.waitUntil(5000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithText(label).performClick()
                ui.waitUntil(5000) { permissionLaunches == attempt + 1 }
            }
            ui.waitForIdle()
            assertEquals(2,permissionLaunches)
            assertTrue(UpdateChecker.canInstall(ctx))
            assertNotNull(kotlinx.coroutines.runBlocking { UpdateChecker.cachedApk(ctx,update) })
            ui.waitUntil(5000) { listOf("update_ready","update_install_failed","update_now").any { ui.onAllNodesWithText(t(it)).fetchSemanticsNodes().isNotEmpty() } }
            ui.onNodeWithText(t("update_ready")).assertExists()
            assertEquals(2,permissionLaunches)
            assertEquals(1, installs)
            assertNull(kotlinx.coroutines.runBlocking { UpdateChecker.takePendingUpdate(ctx) })
            assertEquals("simulated update",apk.readText())
        } finally { apk.delete() }
    }
}
