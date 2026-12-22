package com.walsoup.gemwallet

import android.app.Application
import androidx.work.Configuration
import com.walsoup.gemwallet.data.GemDatabase
import com.walsoup.gemwallet.data.Ledger
import com.walsoup.gemwallet.data.PrefsStore
import com.walsoup.gemwallet.data.Secrets
import com.walsoup.gemwallet.work.RecurringWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GemApp : Application(), Configuration.Provider {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val ledger by lazy { Ledger(GemDatabase.open(this)) }
    val prefs by lazy { PrefsStore(this) }
    val secrets by lazy { Secrets(this) }

    /** Sets WorkManager up when it's first used instead of through its startup provider. */
    override val workManagerConfiguration = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        // Keep WorkManager SQLite/JobScheduler initialization completely off the main thread.
        appScope.launch { RecurringWorker.schedule(this@GemApp) }
    }
}
