package ca.thedavisons.screensaver

import android.content.Context
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Android bridge for the bounded diagnostic histories. All writes run on one daemon
 * background thread, are best-effort and never block or alter media presentation,
 * rotation accounting, cache eviction or playback timing.
 */
internal object MediaDiagnostics {
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ScreenSaverDiagnostics").apply { isDaemon = true }
    }
    private val lock = Any()
    private val startupStores = HashMap<String, StartupMusicStore>()
    private val historyStores = HashMap<String, RecentMediaHistoryStore>()

    private fun directory(context: Context): File = context.applicationContext.noBackupFilesDir

    fun startupStore(context: Context): StartupMusicStore {
        val dir = directory(context)
        synchronized(lock) {
            return startupStores.getOrPut(dir.absolutePath) { StartupMusicStore(File(dir, StartupMusicStore.FILE_NAME)) }
        }
    }

    fun historyStore(context: Context): RecentMediaHistoryStore {
        val dir = directory(context)
        synchronized(lock) {
            return historyStores.getOrPut(dir.absolutePath) { RecentMediaHistoryStore(dir) }
        }
    }

    fun submit(block: () -> Unit) {
        runCatching { executor.execute { runCatching { block() } } }
    }

    /** Creates the startup session on the background writer and returns its recorder. */
    fun beginStartup(context: Context, session: StartupMusicSession): StartupMusicRecorder {
        val store = startupStore(context)
        submit { runCatching { store.append(session) } }
        return StartupMusicRecorder(store, session.id, dispatch = { block -> submit(block) })
    }

    fun recordRecent(context: Context, entry: RecentMediaEntry) {
        val store = historyStore(context)
        submit { runCatching { store.append(entry) } }
    }

    /** Waits (bounded) for queued best-effort writes; never called from the writer thread. */
    fun flush(timeoutMs: Long = 2_500L) {
        if (Thread.currentThread().name == "ScreenSaverDiagnostics") return
        val latch = CountDownLatch(1)
        runCatching { executor.execute { latch.countDown() } }
        runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }
    }
}
