package ru.redpillcloud.redshift

import ru.redpillcloud.redshift.model.ConnectionState
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ru.redpillcloud.redshift.service.ShadeActionReceiver
import ru.redpillcloud.redshift.service.ShadeControls
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Shade controls: the "Disconnected · Connect" notification must appear only after the user
 * disconnected from the shade, disappear as soon as a connect starts, and its button must
 * target [ShadeActionReceiver] when a background connect is possible.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShadeControlsTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm get() = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun disconnectedNotification(): android.app.Notification? =
        shadowOf(nm).getNotification(ShadeControls.DISCONNECTED_NOTIFICATION_ID)

    @Before
    fun setUp() {
        ShadeControls.disconnectedFromShade = false
        nm.cancelAll()
    }

    @After
    fun tearDown() {
        ShadeControls.disconnectedFromShade = false
    }

    @Test
    fun noNotificationWhenDisconnectedFromApp() {
        ShadeControls.onConnectionStateChanged(ctx, ConnectionState.DISCONNECTED, "NL", true, true)
        assertNull(disconnectedNotification())
    }

    @Test
    fun shadeDisconnectPostsConnectButtonForSameServer() {
        ShadeControls.disconnectedFromShade = true
        ShadeControls.onConnectionStateChanged(ctx, ConnectionState.DISCONNECTED, "NL Reality", true, true)
        val n = disconnectedNotification()
        assertNotNull(n)
        val text = n!!.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString()
        assertTrue(text, text.contains("NL Reality"))
        assertEquals(1, n.actions.size)
        val target = shadowOf(n.actions[0].actionIntent).savedIntent
        assertEquals(ShadeControls.ACTION_SHADE_CONNECT, target.action)
        assertEquals(ShadeActionReceiver::class.java.name, target.component?.className)
    }

    @Test
    fun connectFallsBackToAppWhenBackgroundConnectImpossible() {
        ShadeControls.disconnectedFromShade = true
        ShadeControls.onConnectionStateChanged(ctx, ConnectionState.DISCONNECTED, "", true, false)
        val n = disconnectedNotification()!!
        val target = shadowOf(n.actions[0].actionIntent).savedIntent
        assertEquals(MainActivity::class.java.name, target.component?.className)
    }

    @Test
    fun respectsDisabledNotifications() {
        ShadeControls.disconnectedFromShade = true
        ShadeControls.onConnectionStateChanged(ctx, ConnectionState.DISCONNECTED, "NL", false, true)
        assertNull(disconnectedNotification())
    }

    @Test
    fun connectingClearsNotificationAndFlag() {
        ShadeControls.disconnectedFromShade = true
        ShadeControls.onConnectionStateChanged(ctx, ConnectionState.DISCONNECTED, "NL", true, true)
        assertNotNull(disconnectedNotification())
        ShadeControls.onConnectionStateChanged(ctx, ConnectionState.CONNECTING, "NL", true, true)
        assertNull(disconnectedNotification())
        assertFalse(ShadeControls.disconnectedFromShade)
    }

    @Test
    fun disconnectActionTargetsReceiver() {
        val action = ShadeControls.disconnectAction(ctx)
        val target = shadowOf(action.actionIntent).savedIntent
        assertEquals(ShadeControls.ACTION_SHADE_DISCONNECT, target.action)
        assertEquals(ShadeActionReceiver::class.java.name, target.component?.className)
    }
}
