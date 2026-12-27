package dev.linuxbox.android

import android.app.Application
import dev.linuxbox.android.debug.AppCrashMonitor

class LinuxBoxApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            AppCrashMonitor.install(this)
        }
    }
}
