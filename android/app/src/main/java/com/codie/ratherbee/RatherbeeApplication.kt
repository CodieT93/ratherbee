package com.codie.ratherbee

import android.app.Application
import com.codie.ratherbee.data.AppLog

class RatherbeeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.install(this)
    }
}
