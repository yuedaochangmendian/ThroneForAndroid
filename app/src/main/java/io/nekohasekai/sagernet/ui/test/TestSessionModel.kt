package io.nekohasekai.sagernet.ui.test

import android.os.SystemClock
import io.nekohasekai.sagernet.aidl.ICoreService
import io.nekohasekai.sagernet.bg.test.ServiceTestRunner
import io.nekohasekai.sagernet.bg.test.TestSpec
import io.nekohasekai.sagernet.database.GroupSort
import io.nekohasekai.sagernet.database.ProxyEntity
import kotlin.math.min

/**
 * Mutable state of one session; every call happens under [TestSessionClient]'s lock. A compound session's [kind] is
 * the step that runs, each step starting the rows and aggregates over ([beginStep]).
 */
internal class TestSessionModel(
    var kind: Int,
    var scopeLabel: String,
    var groupId: Long,
    val testCurrent: Boolean,
) {
    val compound = kind == TestSpec.KIND_COMPOUND

    var concurrency = 0
    var session = 0
    var running = true
    var preparing = true
    var stopping = false
    var stopRequested = false
    var cancelled = false
    var failure = TestFailure.NONE
    var total = 0
    val startedAt = System.currentTimeMillis()
    var finishedAt = 0L
    var service: ICoreService? = null
    var unbind: (() -> Unit)? = null

    private var order = LongArray(0)
    private val position = HashMap<Long, Int>()
    private val rows = LinkedHashMap<Long, RowState>()
    private val reported = HashSet<Long>()
    private var rowsSnapshot: Map<Long, RowState> = emptyMap()
    private var rowsDirty = false

    private var done = 0
    private var ok = 0
    private var failed = 0
    private var testing = 0

    private val bins = IntArray(LatencyHistogram.BIN_COUNT)
    private var binsFailed = 0
    private var binsConnectOnly = 0
    private var histogram = LatencyHistogram()
    private var histogramDirty = false

    private val countryCounts = HashMap<String, Int>()
    private val ips = HashSet<String>()
    private var countries: List<CountryCount> = emptyList()
    private var countriesDirty = false

    private val working = HashMap<Long, RankedResult>()
    private var ranking: List<RankedResult> = emptyList()
    private var rankable = 0
    private var rankingDirty = false

    private val names = HashMap<Long, String>()
    private val namesRequested = HashSet<Long>()
    private val removed = LinkedHashSet<Long>()

    private var windowStart = 0
    private var windowLeft = 0

    // URL, IP and service tests run in engine batches of [batch] ids in list order and report no "started" event, so
    // the rows of the batch in flight are shown as testing until all of them reported.
    private val batched: Boolean
        get() = !testCurrent && kind != TestSpec.KIND_COMPOUND

    private val batch: Int
        get() = if (kind == TestSpec.KIND_SERVICE) ServiceTestRunner.SERVICE_BATCH_SIZE else BATCH

    /** A compound step of [kind] over [ids] begins: the previous step's rows and aggregates give way to its own. */
    fun beginStep(kind: Int, ids: LongArray) {
        this.kind = kind
        order = LongArray(0)
        position.clear()
        rows.clear()
        reported.clear()
        done = 0
        ok = 0
        failed = 0
        testing = 0
        windowStart = 0
        windowLeft = 0
        bins.fill(0)
        binsFailed = 0
        binsConnectOnly = 0
        histogramDirty = true
        countryCounts.clear()
        ips.clear()
        countriesDirty = true
        working.clear()
        rankingDirty = true
        setIds(ids)
    }

    fun setIds(ids: LongArray) {
        order = ids.distinct().toLongArray()
        order.forEachIndexed { i, id ->
            position[id] = i
            rows[id] = RowState(RowPhase.QUEUED)
        }
        total = if (testCurrent) 1 else order.size
        if (testCurrent) {
            order.firstOrNull()?.let { markTesting(it) }
        } else if (batched) {
            openWindow()
        }
        rowsDirty = true
    }

    fun onStarted(session: Int, total: Int) {
        if (this.session == 0) this.session = session
        this.total = total.coerceAtLeast(0)
        preparing = false
    }

    /** A no-network result ([ProxyEntity.LATENCY_INCONCLUSIVE]) is neither ok nor failed, like an aborted one. */
    fun onUrlResult(profileId: Long, latency: Int, error: String) {
        val ok = ProxyEntity.isWorking(latency)
        val aborted = !ok && (!ProxyEntity.isUnavailable(latency) || ProxyEntity.isTestAborted(error))
        put(profileId, RowState(RowPhase.DONE, latency = latency, error = error, ok = ok, failed = !ok && !aborted))
    }

    fun onIpResult(profileId: Long, ip: String, country: String, error: String) {
        val ok = error.isEmpty()
        val aborted = !ok && ProxyEntity.isTestAborted(error)
        put(
            profileId,
            RowState(RowPhase.DONE, error = error, country = country, ip = ip, ok = ok, failed = !ok && !aborted)
        )
    }

    fun onServiceResult(profileId: Long, error: String) {
        val ok = error.isEmpty()
        val aborted = !ok && ProxyEntity.isTestAborted(error)
        put(profileId, RowState(RowPhase.DONE, error = error, ok = ok, failed = !ok && !aborted))
    }

    fun finish(cancelled: Boolean, failure: TestFailure) {
        running = false
        preparing = false
        stopping = false
        this.cancelled = cancelled
        this.failure = failure
        finishedAt = System.currentTimeMillis()
        for (entry in rows.entries) {
            if (entry.value.phase != RowPhase.DONE) entry.setValue(RowState(RowPhase.DONE))
        }
        testing = 0
        rowsDirty = true
    }

    fun markRemoved(ids: Collection<Long>) {
        removed.addAll(ids)
    }

    fun failedIds(): List<Long> = rows.entries.filter { it.value.failed && it.key !in removed }.map { it.key }

    /** Ids of ranked profiles whose names were never requested; they are marked requested. */
    fun takeMissingNames(): List<Long> {
        val missing = ArrayList<Long>()
        for (r in ranking) if (namesRequested.add(r.profileId)) missing.add(r.profileId)
        return missing
    }

    fun putNames(resolved: Map<Long, String>) {
        names.putAll(resolved)
        rankingDirty = true
    }

    fun snapshot(): TestUiState {
        if (rowsDirty) {
            rowsSnapshot = LinkedHashMap(rows)
            rowsDirty = false
        }
        if (histogramDirty) {
            histogram = LatencyHistogram(bins.toList(), binsFailed, binsConnectOnly)
            histogramDirty = false
        }
        if (countriesDirty) {
            countries = countryCounts.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .map { CountryCount(it.key, it.value) }
            countriesDirty = false
        }
        if (rankingDirty) {
            val ranked = rank()
            rankable = ranked.size
            ranking = ranked.take(TestSessionClient.RANK_LIMIT).map { it.copy(name = names[it.profileId].orEmpty()) }
            rankingDirty = false
        }
        return TestUiState(
            session = session,
            kind = kind,
            scopeLabel = scopeLabel,
            running = running,
            cancelled = cancelled,
            total = total,
            done = done,
            ok = ok,
            failed = failed,
            rows = rowsSnapshot,
            startedAt = startedAt,
            finishedAt = finishedAt,
            groupId = groupId,
            testCurrent = testCurrent,
            preparing = preparing,
            stopping = stopping,
            failure = failure,
            testing = if (testCurrent && running && !preparing && done == 0) 1 else testing,
            histogram = histogram,
            ranking = ranking,
            rankable = rankable,
            countries = countries,
            distinctIps = ips.size,
            removed = if (removed.isEmpty()) emptySet() else removed.toSet(),
            compound = compound,
        )
    }

    // A test of the running connection may report under another id than the one we guessed.
    private fun resolve(profileId: Long): Long =
        if (testCurrent && profileId !in rows && rows.size == 1) rows.keys.first() else profileId

    private fun markTesting(id: Long) {
        val row = rows[id] ?: return
        if (row.phase != RowPhase.QUEUED) return
        rows[id] = row.copy(phase = RowPhase.TESTING)
        testing++
        rowsDirty = true
    }

    private fun openWindow() {
        windowLeft = 0
        val end = min(windowStart + batch, order.size)
        for (i in windowStart until end) {
            val id = order[i]
            val row = rows[id] ?: continue
            if (row.phase == RowPhase.DONE) continue
            windowLeft++
            markTesting(id)
        }
    }

    private fun advanceWindow(id: Long) {
        val pos = position[id] ?: return
        if (pos >= windowStart + batch) {
            windowStart = pos / batch * batch
            openWindow()
        } else if (pos >= windowStart) {
            windowLeft--
        }
        while (windowLeft <= 0 && windowStart + batch < order.size) {
            windowStart += batch
            openWindow()
        }
    }

    private fun put(profileId: Long, row: RowState) {
        val id = resolve(profileId)
        if (rows[id]?.phase == RowPhase.TESTING) testing--
        rows[id] = row
        rowsDirty = true
        if (!reported.add(id)) {
            recount()
            return
        }
        count(id, row)
        if (batched) advanceWindow(id)
    }

    private fun count(id: Long, row: RowState) {
        done++
        if (row.ok) ok++ else if (row.failed) failed++
        when (kind) {
            TestSpec.KIND_URL -> {
                when {
                    row.ok && row.latency > 0 -> bins[LatencyHistogram.binOf(row.latency)]++
                    row.ok -> binsConnectOnly++
                    row.failed -> binsFailed++
                }
                histogramDirty = true
            }

            TestSpec.KIND_IP -> if (row.ok) {
                if (row.country.isNotEmpty()) countryCounts[row.country] = (countryCounts[row.country] ?: 0) + 1
                if (row.ip.isNotEmpty()) ips.add(row.ip)
                countriesDirty = true
            }
        }
        if (row.ok && kind != TestSpec.KIND_IP && kind != TestSpec.KIND_SERVICE) {
            working[id] = RankedResult(
                profileId = id,
                latency = row.latency,
                dlSpeed = row.dlSpeed,
                ulSpeed = row.ulSpeed,
                dlBps = GroupSort.bitrateToBps(row.dlSpeed),
                ulBps = GroupSort.bitrateToBps(row.ulSpeed),
                country = row.country,
            )
            rankingDirty = true
        }
    }

    // A second result for the same profile (a Connect OK verdict after the failure): rebuild every aggregate.
    private fun recount() {
        done = 0
        ok = 0
        failed = 0
        bins.fill(0)
        binsFailed = 0
        binsConnectOnly = 0
        countryCounts.clear()
        ips.clear()
        working.clear()
        for (id in reported) rows[id]?.let { count(id, it) }
        histogramDirty = true
        countriesDirty = true
        rankingDirty = true
    }

    /** Every working result the session's metric can order, best first. */
    private fun rank(): List<RankedResult> {
        val candidates = working.values
        return candidates.filter { it.latency > 0 }.sortedBy { it.latency }
    }

    companion object {
        const val BATCH = 100
    }
}
