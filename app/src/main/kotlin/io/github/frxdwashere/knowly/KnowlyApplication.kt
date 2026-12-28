package io.github.frxdwashere.knowly

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import javax.inject.Inject

@HiltAndroidApp
class KnowlyApplication : Application() {

    @Inject
    lateinit var database: KnowlyDatabase

    override fun onCreate() {
        // Trace section (Track AF): Hilt graph creation happens in
        // super.onCreate() via the generated superclass, so the
        // section wraps it to make DI cost visible in Perfetto /
        // Macrobenchmark traces (see StartupTrace).
        StartupTrace.section(StartupTrace.APPLICATION_ON_CREATE) {
            super.onCreate()
            // Preserved-blob drop proof, once per process: async on IO,
            // cheap no-op when no blob rows exist, refusal/failure
            // logged and never user-blocking (see StartupBlobDrop).
            // Injecting the database only builds the Room instance; the
            // first query runs inside the launched IO work, so startup
            // and first frame never wait on it.
            StartupBlobDrop.launch(database)
        }
    }
}
