package com.clipvault

import android.app.Application
import com.clipvault.auth.ScreenOffLocker
import com.clipvault.data.repo.PruneScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class ClipVaultApp : Application() {

    @Inject lateinit var pruneScheduler: PruneScheduler
    @Inject lateinit var screenOffLocker: ScreenOffLocker

    override fun onCreate() {
        super.onCreate()
        System.loadLibrary("sqlcipher")
        pruneScheduler.start()
        screenOffLocker.start()
    }
}
