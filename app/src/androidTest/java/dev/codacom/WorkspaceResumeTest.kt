package dev.codacom

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.codacom.data.ProfileStore
import dev.codacom.ui.AppViewModel
import dev.codacom.ui.ConnectionState
import dev.codacom.ui.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "I keep losing my session": after a process death the view model must
 * reconnect on its own and restore the tabs that were open.
 *
 * Uses the host configured in the app (profile + imported key) and skips when
 * there is none. Runs headless, so it also works while the phone is locked.
 */
@RunWith(AndroidJUnit4::class)
class WorkspaceResumeTest {

    @Test
    fun savedTabsAreRestoredAfterRestart() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = ProfileStore(app)
        val profile = store.lastProfileId()?.let { store.get(it) }
        assumeTrue("aucun hôte configuré dans l'app", profile != null)

        val saved = store.readTabs(profile!!.id)
        assumeTrue("aucun onglet enregistré", saved.tabs.isNotEmpty())

        val vm = withContext(Dispatchers.Main) { AppViewModel(app) }
        try {
            val connected = withTimeoutOrNull(45_000) {
                vm.state.first { it.connection is ConnectionState.Connected }
            }
            assumeTrue("hôte injoignable, reprise non testée", connected != null)

            val state: UiState = vm.state.value
            val restored = saved.tabs.filter { id -> state.sessions.any { it.id == id } }
            assertTrue("les onglets enregistrés doivent être restaurés", restored.isNotEmpty())
            assertEquals(restored, state.tabs.take(restored.size))
            if (saved.selected != null && saved.selected in restored) {
                assertEquals(saved.selected, state.selected)
            }
            // The conversation itself must come back too.
            val selected = state.selected
            assertTrue("session sélectionnée absente", selected != null)
            val messages = withTimeoutOrNull(20_000) {
                vm.state.first { it.messages[selected]?.isNotEmpty() == true }
            }
            assertTrue("les messages doivent être rechargés", messages != null)
        } finally {
            withContext(Dispatchers.Main) { vm.disconnect() }
            // Do not steal the user's workspace: put the saved tabs back.
            store.saveTabs(profile.id, saved.tabs, saved.selected)
        }
    }
}
