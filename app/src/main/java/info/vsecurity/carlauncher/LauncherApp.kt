package info.vsecurity.carlauncher

import android.app.Application

class LauncherApp : Application() {
    lateinit var apps: AppRepository
        private set
    lateinit var tiles: Tiles
        private set

    override fun onCreate() {
        super.onCreate()
        tiles = Tiles(this)
        apps = AppRepository(this)
        apps.start()
    }
}
