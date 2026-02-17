package com.docnest.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.FirebaseApp

class DocNestApp : Application() {

    override fun onCreate() {
        super.onCreate()

        FirebaseApp.initializeApp(this)
        SecurityCore.init(this)
        RemindersScheduler.scheduleResyncWorker(this)

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {

                override fun onStop(owner: LifecycleOwner) {
                    // ✅ STRICT: lock whenever app goes to background
                    if (SecurityCore.hasPin()) {
                        SecurityCore.lockNow("App backgrounded")
                    }
                }
            }
        )
    }
}
