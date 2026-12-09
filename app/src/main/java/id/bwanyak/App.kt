package id.bwanyak

import android.app.Application
import android.content.ComponentCallbacks2

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        Notifier.createChannels(this)
    }

    @Deprecated("Deprecated in Java")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Sistem kekurangan RAM: tidurkan akun yang tidak sedang dilihat.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            SessionManager.trim(aggressive = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        SessionManager.trim(aggressive = true)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
