package com.tvlyric.stage

import android.app.Application
import android.util.Log
import org.conscrypt.Conscrypt
import java.security.Security

class KtvApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            if (Conscrypt.isAvailable()) {
                Security.insertProviderAt(Conscrypt.newProvider(), 1)
                Log.i("KTV-App", "Conscrypt security provider installed")
            } else {
                Log.w("KTV-App", "Conscrypt is not available")
            }
        } catch (t: Throwable) {
            Log.e("KTV-App", "Failed to install Conscrypt provider", t)
        }
    }
}
