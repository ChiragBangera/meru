package com.chiraglabs.meru.liveapp

import android.app.Application
import com.chiraglabs.meru.live.LiveHost

/** The separate app: reaches Meru through its voice door (LiveHost's default) and updates itself from GitHub. */
class LiveApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LiveHost.selfUpdate = true
    }
}
