package com.detoxlock.app

import android.app.Application
import com.detoxlock.app.data.DetoxDatabase
import com.detoxlock.app.data.LockPreferences

class DetoxLockApplication : Application() {
    val database: DetoxDatabase by lazy { DetoxDatabase.getInstance(this) }
    val preferences: LockPreferences by lazy { LockPreferences(this) }
}
