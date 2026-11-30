package app.wristdeck.wear

import android.app.Application
import app.wristdeck.link.LinkController

class WristDeckApp : Application() {
    lateinit var links: LinkController
        private set

    override fun onCreate() {
        super.onCreate()
        links = LinkController(this)
    }
}
