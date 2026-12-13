package app.amaan.family

import android.app.Application
import app.amaan.family.core.Prefs

class AmaanApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        app.amaan.family.child.GuardService.start(this)
    }
}
