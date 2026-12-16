package com.kayanne.retrocrate

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.kayanne.retrocrate.data.network.HttpClient
import com.kayanne.retrocrate.data.persistence.CatalogStore
import com.kayanne.retrocrate.data.persistence.CrashLog
import com.kayanne.retrocrate.data.persistence.HomeSnapshotStore
import com.kayanne.retrocrate.data.persistence.DownloadHistoryStore
import com.kayanne.retrocrate.data.persistence.LibraryStore
import com.kayanne.retrocrate.data.persistence.RecentSearchesStore
import com.kayanne.retrocrate.core.ui.UiSounds
import com.kayanne.retrocrate.data.persistence.SettingsStore
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.data.source.ia.InternetArchiveSource
import com.kayanne.retrocrate.data.source.openvgdb.OpenVgdbSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.kayanne.retrocrate.data.library.LocalLibrary
import kotlinx.coroutines.launch

class RetroCrateApp : Application(), SingletonImageLoader.Factory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        HttpClient.initialize(this)
        InternetArchiveSource.initialize(this)
        CatalogStore.initialize(this)
        HomeSnapshotStore.initialize(this)
        SettingsStore.initialize(this)
        UiSounds.initialize(this)
        RecentSearchesStore.initialize(this)
        DownloadHistoryStore.initialize(this)
        LibraryStore.initialize(this)
        GameCatalogRepository.initialize(this)
        // OpenVGDB extraction is a one-time ~42 MB asset → filesDir copy. Async so cold launch
        // isn't blocked; the catalog repository awaits init on first use.
        appScope.launch {
            SettingsStore.load()
            RecentSearchesStore.load()
            LibraryStore.load()
            // After SettingsStore so configured folders' history manifests can be merged in.
            DownloadHistoryStore.load(this@RetroCrateApp)
            // What's already in the folders, so game boxes everywhere can show the on-device check.
            LocalLibrary.scan(this@RetroCrateApp)
            OpenVgdbSource.initialize(this@RetroCrateApp)
        }
    }

    // Every picture goes through one loader that says which app is asking. Some image hosts
    // (Wikimedia's, for one) refuse requests carrying a bare library User-Agent, so cover art
    // from them never appeared.
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { HttpClient.imageClient() })) }
            .build()
}
