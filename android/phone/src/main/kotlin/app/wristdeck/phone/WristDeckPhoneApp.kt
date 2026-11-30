package app.wristdeck.phone

import android.app.Application
import app.wristdeck.link.LinkController

class WristDeckPhoneApp : Application() {
    lateinit var links: LinkController
        private set

    override fun onCreate() {
        super.onCreate()
        links = LinkController(this)
    }
}
