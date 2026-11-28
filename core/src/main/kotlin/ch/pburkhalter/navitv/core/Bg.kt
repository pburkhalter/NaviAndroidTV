package ch.pburkhalter.navitv.core

import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Shared low-priority worker threads (network, decoding, short local work) and the main-thread handler. */
object Bg {
    /** Setup flows and other long waits (minutes): own threads, so they never block [io]. */
    val flows: ExecutorService = Executors.newCachedThreadPool { r -> Thread(r, "navi-flow").apply { isDaemon = true } }

    val io: ExecutorService = Executors.newFixedThreadPool(3) { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "navi-io")
    }
    /**
     * Short local work the UI waits for (baking a glow, reading or writing a small file of Navi's own, a binder call to
     * the system): one thread of its own, so it never queues behind a slow network call on [io], and its tasks run in
     * the order they were given (a file's writes stay in order). Never network, nothing that takes long here.
     */
    val cpu: ExecutorService = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "navi-cpu")
    }.apply { allowCoreThreadTimeOut(true) }

    val main = Handler(Looper.getMainLooper())

    /**
     * Runs [block] on the main thread and waits for the result (≤ 3 s). Never call from the main thread. On a timeout
     * the block is dropped if it has not started yet, so a caller told "failed" does not see it happen later anyway.
     */
    fun <T> onMain(block: () -> T): T {
        val t = FutureTask(block)
        main.post(t)
        return try { t.get(3, TimeUnit.SECONDS) } catch (e: java.util.concurrent.TimeoutException) { t.cancel(false); throw e }
    }
}
