package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.ui.DocumentViewModel
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Startup smoke tests: these are the two things that run before the user sees
 * anything, so a failure here is exactly the "crash on open" the user reports.
 *
 *  1. DocumentViewModel construction (prefs, Room database, TTS engine, api.xml)
 *  2. MainActivity launch through Compose setContent + first frame
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class StartupDiagnosticsTest {

    @Test
    fun documentViewModelConstructs() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DocumentViewModel(app)
        assertNotNull(vm)
        assertNotNull(vm.ttsManager)
    }

    @Test
    fun mainActivityLaunches() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        val activity = controller.get()
        assertNotNull(activity)
        controller.pause().stop().destroy()
    }
}
