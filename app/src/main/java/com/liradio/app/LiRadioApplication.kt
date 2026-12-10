package com.liradio.app

import android.app.Application
import com.liradio.app.radio.RadioEngine

class LiRadioApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        RadioEngine.init(this)
    }
}
