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
