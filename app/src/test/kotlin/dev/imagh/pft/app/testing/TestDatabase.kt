package dev.imagh.pft.app.testing

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.data.PftDatabase
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The one way app tests get a database: a real [PftDatabase] over in-memory SQLite (Robolectric's
 * native SQLite), built through [PftDatabase.create], the production entry point, so the migrations
 * and the audit triggers are wired exactly as in the app. Until A4b the only difference is the
 * missing file and encryption.
 *
 * Close the database in an `@After`. Suspend DAO calls are made from `runSuspending`.
 */
object TestDatabase {
    /** A fresh, empty in-memory database at the latest schema version. */
    fun create(context: Context = ApplicationProvider.getApplicationContext()): PftDatabase =
        PftDatabase.create(context, name = null)

    /** [PftDatabase] plus the throwaway `sample_thing` table (see `SampleThing`), for the shared-block tests. */
    fun createWithSample(context: Context = ApplicationProvider.getApplicationContext()): SampleDatabase =
        PftDatabase.build(context, SampleDatabase::class.java, name = null, openHelperFactory = null)
}

/**
 * Closes this database once the work already started on it has finished: the `@After` of a flow test that
 * resumes a screen which reads again (Home does, on every resume after the first).
 *
 * A read in flight when a plain `close()` runs fails inside the ViewModel's coroutine ("The database is not open",
 * "no current transaction") and the error is reported against the **next, unrelated test**
 * (`UncaughtExceptionsBeforeTest`). The test cannot see that read, so this waits for it. A round lets the main
 * looper run (the continuations of finished queries), then waits until **every** thread of Room's query pool is
 * free at once ([awaitPoolIdle]) and until its serial transaction queue has run what it holds. Rounds repeat until
 * [QUIET_ROUNDS] in a row end with nothing left for the main looper, because a finished query can start the next
 * one. It sleeps on nothing: every wait is a latch or barrier with a deadline.
 *
 * @throws AssertionError if the work does not settle within [timeoutMillis].
 */
fun PftDatabase.closeWhenIdle(timeoutMillis: Long = SETTLE_TIMEOUT_MILLIS) {
    awaitSettled(timeoutMillis)
    close()
}

/**
 * Waits until the work already started on this database has finished, exactly as [closeWhenIdle] does before it
 * closes, but leaves the database open. It is how a test proves that something did **not** happen (a read that must
 * not have been made) without a sleep: once everything in flight has settled, a count that is still unchanged is
 * final.
 *
 * @throws AssertionError if the work does not settle within [timeoutMillis].
 */
fun PftDatabase.awaitSettled(timeoutMillis: Long = SETTLE_TIMEOUT_MILLIS) {
    val main = shadowOf(Looper.getMainLooper())
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
    var quiet = 0
    while (quiet < QUIET_ROUNDS) {
        main.idle()
        awaitPoolIdle(queryExecutor, deadline)
        awaitSerialQueue(transactionExecutor, deadline)
        quiet = if (main.isIdle) quiet + 1 else 0
    }
}

/**
 * Waits until all [IO_THREADS] threads of the pool behind [executor] are free at the same moment: one task per
 * thread waits at a barrier that this thread also joins, so the barrier opens only when every thread has finished
 * what it was doing before.
 */
private fun awaitPoolIdle(
    executor: Executor,
    deadline: Long,
) {
    val gate = CyclicBarrier(IO_THREADS + 1)
    repeat(IO_THREADS) { executor.execute { runCatching { gate.await(timeLeft(deadline), TimeUnit.NANOSECONDS) } } }
    try {
        gate.await(timeLeft(deadline), TimeUnit.NANOSECONDS)
    } catch (e: TimeoutException) {
        throw AssertionError("the database's query pool did not settle", e)
    }
}

/** Waits until [executor], a serial queue, has run a task queued now, so everything queued before it has run too. */
private fun awaitSerialQueue(
    executor: Executor,
    deadline: Long,
) {
    val ran = CountDownLatch(1)
    executor.execute { ran.countDown() }
    if (!ran.await(
            timeLeft(deadline),
            TimeUnit.NANOSECONDS,
        )
    ) {
        throw AssertionError("the transaction queue did not settle")
    }
}

private fun timeLeft(deadline: Long): Long = (deadline - System.nanoTime()).coerceAtLeast(0)

private const val SETTLE_TIMEOUT_MILLIS = 10_000L

/** The threads in Room's default query pool (`ArchTaskExecutor`'s disk IO executor is a fixed pool of four). */
private const val IO_THREADS = 4

/** Consecutive rounds that must end with an idle main looper before the database is closed. */
private const val QUIET_ROUNDS = 2
