package com.jarvis.autonomous.agent

import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.PageState1980
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 2.0.9 startup crash — asal launch test.
 * Report: "khulte hi band ho jata hai". Saved tab Brain Test
 * (30) ho tab bhi app khule aur zinda rahe, crash loop na ho.
 */
@RunWith(AndroidJUnit4::class)
class StartupLaunch2090Test {

    @Test fun savedBrainTestTabParLaunchZindaRahe() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val prefs = JarvisPreferences(ctx)
        // Crash-loop haalat banao: pichli baar Brain Test khula tha.
        prefs.pageState1980 = PageState1980.encode(
            PageState1980.Snapshot(
                tab = 30,
                updatedAtMs = System.currentTimeMillis()))
        val start = System.currentTimeMillis()
        val intent = Intent(ctx,
            com.jarvis.autonomous.ui.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = inst.startActivitySync(intent)
        Thread.sleep(6000)
        val sec = (System.currentTimeMillis() - start) / 1000.0
        Log.i("STARTUP_TEST",
            "launch samay=${sec}s finishing=${activity.isFinishing} " +
                "destroyed=${activity.isDestroyed}")
        println("STARTUP_TEST launch samay=${sec}s zinda=" +
            "${!activity.isFinishing && !activity.isDestroyed}")
        assertFalse("MainActivity band ho gayi — startup crash",
            activity.isFinishing)
        assertFalse(activity.isDestroyed)
        // Brain SDK haalat bhi bina crash mile.
        assertTrue(JarvisBrain.version().isNotBlank())
        Log.i("STARTUP_TEST",
            "brain version=${JarvisBrain.version()} " +
                "loggedIn=${JarvisBrain.loggedIn()} state=${JarvisBrain.state().keys}")
        activity.finish()
    }
}
