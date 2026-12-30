package com.netpulse.scanner

import android.app.Application
import com.netpulse.scanner.monitor.AlertNotifier

class NetPulseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AlertNotifier.ensureChannel(this)
    }
}
