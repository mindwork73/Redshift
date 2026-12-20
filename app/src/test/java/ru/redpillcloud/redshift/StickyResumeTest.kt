package ru.redpillcloud.redshift

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.StickyResume

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StickyResumeTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    @After fun reset() { context.getSharedPreferences("vpn_resume", 0).edit().clear().commit() }

    @Test fun neverStartedOrExplicitStopDoesNotResume() {
        assertFalse(StickyResume.consume(context))
        StickyResume.set(context, true)
        StickyResume.set(context, false)
        assertFalse(StickyResume.consume(context))
    }

    @Test fun oldBootTimestampDoesNotBlockANewSession() {
        StickyResume.set(context, true)
        assertTrue(StickyResume.consume(context, 5000000))
        StickyResume.set(context, true)
        assertTrue(StickyResume.consume(context, 1000))
    }

    @Test fun activeSessionResumesOnlyOnceAndDoesNotLoop() {
        StickyResume.set(context, true)
        assertTrue(StickyResume.consume(context, 1000))
        assertFalse(StickyResume.consume(context, 200000))
        StickyResume.set(context, true)
        assertFalse(StickyResume.consume(context, 61000))
        StickyResume.set(context, true)
        assertTrue(StickyResume.consume(context, 121000))
    }
}
