package com.pofsensor.app

import android.app.Application

/**
 * Application singleton. Currently minimal — future modules (capture service,
 * analysis orchestrator) will wire their long-lived dependencies here.
 */
class POFSensorApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        lateinit var instance: POFSensorApplication
            private set
    }
}
