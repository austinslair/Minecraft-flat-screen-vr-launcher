package dev.voxyquest.bridge

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.view.WindowManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import pojlib.util.Logger

/** The JVM stays in its original host. Only the XR presentation activity changes. */
class VrPresentationActivity : Activity() {
    companion object {
        @Volatile private var current: VrPresentationActivity? = null
        @Volatile private var host: MinecraftGameActivity? = null
        private val resumed = CountDownLatch(1)

        @Synchronized fun acquire(source: MinecraftGameActivity): Activity {
            current?.let { return it }
            if (Looper.myLooper() == Looper.getMainLooper()) return source
            host = source
            source.runOnUiThread {
                try {
                    source.startActivity(Intent(source, VrPresentationActivity::class.java))
                } catch (failure: Exception) {
                    Logger.getInstance().appendToLog("VoxyQuest launch: XR activity failed: $failure")
                    resumed.countDown()
                }
            }
            resumed.await(8, TimeUnit.SECONDS)
            return current ?: source
        }

        fun close() {
            host = null
            current?.finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (host == null) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onResume() {
        super.onResume()
        if (!isFinishing) {
            current = this
            pojlib.util.FlatDisplay.detachNative()
            resumed.countDown()
        }
    }

    @Deprecated("Android back callback")
    override fun onBackPressed() {
        host?.confirmExit(this)
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }
}
