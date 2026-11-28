package dev.codacom

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.codacom.data.ProfileStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The workspace (open tabs + selected tab) must survive a process death, which
 * is the common case on aggressive Android builds.
 */
@RunWith(AndroidJUnit4::class)
class TabsPersistenceTest {

    @Test
    fun openTabsRoundTripThroughPreferences() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ProfileStore(context)
        val profileId = "instrumentation-tabs"
        try {
            store.saveTabs(profileId, listOf("ses_a", "ses_b"), "ses_b")
            val restored = store.readTabs(profileId)
            assertEquals(listOf("ses_a", "ses_b"), restored.tabs)
            assertEquals("ses_b", restored.selected)

            store.saveTabs(profileId, listOf("ses_b"), "ses_b")
            assertEquals(listOf("ses_b"), store.readTabs(profileId).tabs)

            store.clearTabs(profileId)
            assertTrue(store.readTabs(profileId).tabs.isEmpty())
            assertEquals(null, store.readTabs(profileId).selected)
        } finally {
            store.clearTabs(profileId)
        }
    }
}
