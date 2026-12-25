package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.AppDatabase
import com.example.data.MediaTaskHistory
import com.example.ui.DocumentViewModel
import com.example.util.SubtitleTranslator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Covers the 1.0.3 feature round:
 *  1. the offline-pack target language can be changed (was stuck on English)
 *  2. auto-adjust speed can be switched off and stays off
 *  3. deleting a history task really removes the row
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class FeatureUpdateTest {

    private fun vm(): DocumentViewModel =
        DocumentViewModel(ApplicationProvider.getApplicationContext<Application>())

    private fun lang(code: String) = SubtitleTranslator.supportedLanguages.first { it.code == code }

    @Test
    fun offlineTargetLanguageCanBeChanged() {
        val viewModel = vm()
        assertEquals("en", viewModel.offlineTargetLang.value.code)

        viewModel.setOfflineTargetLang(lang("bn"))
        assertEquals("bn", viewModel.offlineTargetLang.value.code)

        // survives a ViewModel re-creation (i.e. the choice is persisted)
        val recreated = vm()
        assertEquals("bn", recreated.offlineTargetLang.value.code)

        // swap source <-> target
        viewModel.setOfflineTargetLang(lang("hi"))
        val sourceBeforeSwap = viewModel.offlineSourceLang.value.code
        viewModel.swapOfflineLanguages()
        assertEquals("hi", viewModel.offlineSourceLang.value.code)
        assertEquals(sourceBeforeSwap, viewModel.offlineTargetLang.value.code)
        // and the swap is persisted too
        assertEquals("hi", vm().offlineSourceLang.value.code)
    }

    @Test
    fun autoAdjustSpeedTogglesOffAndPersists() {
        val viewModel = vm()
        assertTrue(viewModel.autoFitDuration.value)          // default: fitting enabled

        viewModel.setAutoFitDuration(false)
        assertFalse(viewModel.autoFitDuration.value)
        assertFalse(vm().autoFitDuration.value)              // persisted in prefs

        viewModel.setAutoFitDuration(true)
        assertTrue(viewModel.autoFitDuration.value)
    }

    @Test
    fun deletingAHistoryTaskRemovesTheRow() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dao = AppDatabase.getDatabase(app).mediaTaskHistoryDao()
        dao.clearAll()

        val first = dao.insertTask(MediaTaskHistory(title = "First", taskType = "TRANSCRIBE"))
        val second = dao.insertTask(MediaTaskHistory(title = "Second", taskType = "TRANSCRIBE"))

        val viewModel = vm()
        assertNotNull(dao.getTaskById(second))

        viewModel.deleteHistoryTask(second)
        Thread.sleep(1_500)                                  // delete runs on Dispatchers.IO

        assertNull(dao.getTaskById(second))
        assertNotNull(dao.getTaskById(first))
        assertEquals(1, dao.deleteTaskById(first))            // row count is reported
        dao.clearAll()
    }
}
