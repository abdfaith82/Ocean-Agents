package com.abd.oceanagents

import android.app.Application
import java.io.File

class OceanApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val f = File(filesDir, "crash.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { f.writeText(e.stackTraceToString()) }
            prev?.uncaughtException(t, e)
        }
    }
}
