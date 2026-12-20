package ru.redpillcloud.redshift

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.SettingsStore
import ru.redpillcloud.redshift.ui.RedShiftState

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountLifecycleTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var store: SettingsStore

    @Before fun init() {
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        store = SettingsStore(context)
        runBlocking {
            store.clearSavedServersAndSubscriptions()
            store.setUserId("")
        }
        RedShiftState.init(context)
        advance(200)
    }
    private fun advance(ms: Long) {
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ms)
        do {
            dispatcher.scheduler.runCurrent()
            Thread.sleep(10)
        } while (System.nanoTime() < until)
        dispatcher.scheduler.runCurrent()
    }
    @After fun done() { Dispatchers.resetMain() }

    private fun delayed(reply: Long = 12345L, action: () -> Unit, pending: () -> Unit) {
        ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { socket ->
            socket.soTimeout = 4000
            val hit = CountDownLatch(1)
            val gate = CountDownLatch(1)
            val handler = thread(isDaemon = true) {
                socket.accept().use { peer ->
                    val reader = peer.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) { }
                    hit.countDown()
                    gate.await(5, TimeUnit.SECONDS)
                    val data = """{"user_id":$reply,"username":"unit"}""".toByteArray()
                    peer.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(data)
                    }
                }
            }
            RedShiftState.apiBaseUrl = "http://127.0.0.1:${socket.localPort}"
            try {
                action()
                dispatcher.scheduler.runCurrent()
                assertTrue(hit.await(4, TimeUnit.SECONDS))
                pending()
                advance(100)
            } finally {
                gate.countDown()
                handler.join(5000)
            }
            advance(500)
        }
    }

    private fun signedOut() {
        assertFalse(RedShiftState.isLoggedIn)
        assertFalse(RedShiftState.isLoadingUser)
        assertNull(RedShiftState.userInfo)
        assertTrue(RedShiftState.telegramToken.isEmpty())
        assertTrue(runBlocking { store.userId.first().isEmpty() })
    }

    @Test fun staleAccountCannotOverwriteAnotherPlan() = runBlocking {
        val source = "https://unit.invalid/sub/one"
        store.setSubscriptionUrl(source)
        store.setTariffName("Other")
        assertFalse(store.saveAccountIfSelected("https://unit.invalid/sub/two", 12345L, "Old", "", 0L))
        assertTrue(store.userId.first().isBlank())
        assertEquals("Other",store.tariffName.first())
        assertTrue(store.saveAccountIfSelected(source, 12345L, "Active", "2030-01-01", 100L))
        store.clearAccount()
        assertEquals(0L,store.subscriptionExpiryTs.first())
        assertTrue(store.userId.first().isBlank())
        assertTrue(source in store.subscriptionUrls.first())
    }

    @Test fun ordinarySourcesCannotSelectAnAccount() {
        val api = "https://api.redpillcloud.ru"
        val policy = ru.redpillcloud.redshift.service.SubscriptionRecovery
        assertNull(policy.accountHint("https://unit.invalid/sub/123",api,"123"))
        assertNull(policy.accountHint("http://www.redpillcloud.ru/sub/123",api,"123"))
        assertNull(policy.accountHint("https://www.redpillcloud.ru/sub/-1",api,null))
        assertNull(policy.accountHint("https://www.redpillcloud.ru/sub/0",api,"123"))
        assertEquals(123L,policy.accountHint("https://www.redpillcloud.ru/sub/123",api,null))
        assertEquals(456L,policy.accountHint("https://sub-backup.redpillcloud.ru/sub/opaque",api,"456"))
    }

    @Test fun delayedLoginCannotUndoLogout() {
        delayed(action = { RedShiftState.login(12345) }, pending = { RedShiftState.logout() })
        signedOut()
    }

    @Test fun delayedRefreshCannotUndoLogout() {
        RedShiftState.telegramToken = "12345"
        RedShiftState.isLoggedIn = true
        delayed(action = { RedShiftState.refreshUserData(12345) }, pending = { RedShiftState.logout() })
        signedOut()
    }

    @Test fun otherUserRejected() {
        delayed(67890L, action = { RedShiftState.login(12345) }, pending = {})
        signedOut()
    }

    @Test fun matchingUserStillAccepted() {
        delayed(action = { RedShiftState.login(12345) }, pending = {})
        assertTrue(RedShiftState.isLoggedIn)
        assertEquals(12345L, RedShiftState.userInfo?.userId)
        assertTrue(runBlocking { store.userId.first() == "12345" })
    }
}
