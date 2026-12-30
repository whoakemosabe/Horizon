package live.forza.horizon

import android.app.Application

class HorizonApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Crash.watch(this)
    }
}
