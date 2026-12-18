package io.nekohasekai.sagernet.scan

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteStatement
import io.nekohasekai.sagernet.database.IpListEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.Logs
import java.util.concurrent.Callable
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Configs::IpListsRepo (IpListsRepo.h/.cpp) on the shared Room database. Getters return fresh objects. Everything is
 * safe from any thread of either process but blocks, so callers stay off the main thread.
 *
 * Readers only see a list's `entries_generation`. A bulk write fills another generation in chunks, each its own short
 * transaction, and flips to it with its last chunk. Writes that change the generation run one at a time per list
 * within a process (the desktop's ListClaim); across processes every chunk re-checks that the generation the write
 * started from is still live, so a write from the other process, a backup restore or a delete in between makes it
 * give up and remove what it staged.
 *
 * Only the paths still used by [IpListUpdater] remain: reading the headers, the last-update result and replacing
 * entries. The old IP-list editor and scan UI were removed.
 */
object IpListsRepo {

    /** Keeps every write transaction far below SQLite's busy timeout. */
    private const val CHUNK_ROWS = 20000

    private const val INSERT_ENTRY =
        "INSERT OR IGNORE INTO `ip_list_entries` (`ip_list_id`, `generation`, `entry_order`, `cidr`, `port`, " +
            "`latency_ms`, `loss_pct`) VALUES (?, ?, ?, ?, ?, ?, ?)"

    private val db get() = SagerDatabase.instance
    private val raw: SupportSQLiteDatabase get() = SagerDatabase.instance.openHelper.writableDatabase
    private val dao get() = SagerDatabase.ipListDao

    // ------------------------------------------------------------------------------------------------ plumbing

    private class Rollback : RuntimeException(null, null, false, false)

    private class Staged(@JvmField val generation: Long, @JvmField val written: Int)

    private class Pace {
        @JvmField var lastEnd = 0L
        @JvmField var lastHeld = 0L
    }

    private val pace = object : ThreadLocal<Pace>() {
        override fun initialValue() = Pace()
    }

    private val claimLock = ReentrantLock()
    private val claimReleased = claimLock.newCondition()
    private val claimed = HashSet<Long>()

    private inline fun <T> guard(op: String, fallback: T, body: () -> T): T = try {
        body()
    } catch (e: Exception) {
        Logs.e("IpListsRepo.$op", e)
        fallback
    }

    /** One write transaction; a null result rolls it back. */
    private fun <T : Any> tx(body: (SupportSQLiteDatabase) -> T?): T? {
        val database = db
        return try {
            database.runInTransaction(Callable { body(database.openHelper.writableDatabase) ?: throw Rollback() })
        } catch (_: Rollback) {
            null
        }
    }

    // Neither the connection pool nor SQLite's busy wait is fair: back-to-back chunks first wait half the last hold (1..50 ms).
    private fun <T : Any> chunk(body: (SupportSQLiteDatabase) -> T?): T? {
        val p = pace.get()!!
        val gap = (p.lastHeld / 2).coerceIn(1_000_000L, 50_000_000L)
        val idle = System.nanoTime() - p.lastEnd
        if (idle in 0 until gap) {
            val wait = gap - idle
            Thread.sleep(wait / 1_000_000L, (wait % 1_000_000L).toInt())
        }
        val start = System.nanoTime()
        try {
            return tx(body)
        } finally {
            p.lastEnd = System.nanoTime()
            p.lastHeld = p.lastEnd - start
        }
    }

    /** ListClaim: [body] is this process's only generation-changing write to list [id] while it runs. */
    private fun <T> claim(id: Long, body: () -> T): T {
        claimLock.withLock {
            while (id in claimed) claimReleased.awaitUninterruptibly()
            claimed.add(id)
        }
        try {
            return body()
        } finally {
            claimLock.withLock {
                claimed.remove(id)
                claimReleased.signalAll()
            }
        }
    }

    private fun SupportSQLiteDatabase.longOrNull(sql: String, vararg args: Any?): Long? =
        query(sql, args).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }

    private fun SupportSQLiteDatabase.liveGeneration(id: Long): Long =
        longOrNull("SELECT `entries_generation` FROM `ip_lists` WHERE `id` = ?", id) ?: -1L

    private fun SupportSQLiteDatabase.highestGeneration(id: Long): Long = longOrNull(
        "SELECT `generation` FROM `ip_list_entries` WHERE `ip_list_id` = ? ORDER BY `generation` DESC LIMIT 1", id,
    ) ?: -1L

    private fun SupportSQLiteDatabase.setGeneration(id: Long, generation: Long) = execSQL(
        "UPDATE `ip_lists` SET `entries_generation` = ?, `updated_at` = strftime('%s', 'now') WHERE `id` = ?",
        arrayOf<Any?>(generation, id),
    )

    private fun SupportSQLiteStatement.bindEntry(id: Long, generation: Long, order: Long, entry: IpListEntry) {
        bindLong(1, id)
        bindLong(2, generation)
        bindLong(3, order)
        bindString(4, entry.cidr)
        bindLong(5, entry.port.toLong())
        bindLong(6, entry.latencyMs.toLong())
        if (entry.lossPct < 0) bindNull(7) else bindLong(7, entry.lossPct.toLong())
    }

    /** Entries [begin, end) of [entries] as rows of [generation], each at its index; returns how many were new. */
    private fun SupportSQLiteDatabase.insertEntries(
        id: Long, generation: Long, entries: List<IpListEntry>, begin: Int, end: Int,
    ): Int {
        if (begin >= end) return 0
        var written = 0
        compileStatement(INSERT_ENTRY).use { insert ->
            for (i in begin until end) {
                insert.bindEntry(id, generation, i.toLong(), entries[i])
                written += insert.executeUpdateDelete()
            }
        }
        return written
    }

    private fun unique(entries: List<IpListEntry>): List<IpListEntry> {
        val seen = HashSet<String>(entries.size * 2)
        val out = ArrayList<IpListEntry>(entries.size)
        for (entry in entries) if (entry.cidr.isNotEmpty() && seen.add(entry.cidr + " " + entry.port)) out.add(entry)
        return out
    }

    private fun IpListEntity.toModel(count: Int = 0) = IpList(
        id = id, name = name, relatedTestId = relatedTestId, role = IpList.Role.of(role),
        sourceKind = IpList.SourceKind.of(sourceKind), source = source, autoUpdate = autoUpdate,
        updateInterval = updateInterval, lastUpdate = lastUpdate, lastError = lastError, entryCount = count,
    )

    // ------------------------------------------------------------------------------------------------ generations

    /**
     * Writes [entries] (already unique) into a new generation of list [id] and makes it live with the last chunk; null,
     * with the staged rows removed, once [current] is no longer the live generation.
     */
    private fun stage(id: Long, current: Long, entries: List<IpListEntry>): Staged? {
        var target = -1L
        var written = 0
        var begin = 0
        try {
            do {
                val end = minOf(begin + CHUNK_ROWS, entries.size)
                val done = chunk { d ->
                    if (d.liveGeneration(id) != current) return@chunk null
                    // Above every generation, so it never meets the leftovers of a write cut short.
                    val generation = if (target >= 0) target else maxOf(current, d.highestGeneration(id)) + 1
                    val rows = d.insertEntries(id, generation, entries, begin, end)
                    if (end == entries.size) d.setGeneration(id, generation)
                    longArrayOf(generation, rows.toLong())
                }
                if (done == null) {
                    if (target >= 0) purgeGeneration(id, target)
                    return null
                }
                target = done[0]
                written += done[1].toInt()
                begin = end
            } while (begin < entries.size)
        } catch (e: Exception) {
            if (target >= 0) runCatching { purgeGeneration(id, target) }
            throw e
        }
        return Staged(target, written)
    }

    /** Deletes [generation] of list [id] chunk by chunk; false once it is the live one (a restore can make it so). */
    private fun purgeGeneration(id: Long, generation: Long): Boolean {
        while (true) {
            val more = chunk { d ->
                if (d.liveGeneration(id) == generation) return@chunk null
                val bound = d.longOrNull(
                    "SELECT `entry_order` FROM `ip_list_entries` WHERE `ip_list_id` = ? AND `generation` = ? " +
                        "ORDER BY `entry_order` LIMIT 1 OFFSET ?",
                    id, generation, CHUNK_ROWS - 1,
                )
                if (bound != null) {
                    d.execSQL(
                        "DELETE FROM `ip_list_entries` WHERE `ip_list_id` = ? AND `generation` = ? AND `entry_order` <= ?",
                        arrayOf<Any?>(id, generation, bound),
                    )
                } else {
                    d.execSQL(
                        "DELETE FROM `ip_list_entries` WHERE `ip_list_id` = ? AND `generation` = ?",
                        arrayOf<Any?>(id, generation),
                    )
                }
                bound != null
            } ?: return false
            if (!more) return true
        }
    }

    /**
     * Purges the generations of list [id] below [keep], and above it too with [above]. Only a write's own staging lies
     * above the live generation, so nothing else purges there while the other process may be staging.
     */
    private fun purgeOther(id: Long, keep: Long, above: Boolean): Boolean {
        while (true) {
            val stale = raw.longOrNull(
                "SELECT `generation` FROM `ip_list_entries` WHERE `ip_list_id` = ? AND `generation` < ? LIMIT 1", id, keep,
            ) ?: (if (above) {
                raw.longOrNull(
                    "SELECT `generation` FROM `ip_list_entries` WHERE `ip_list_id` = ? AND `generation` > ? LIMIT 1", id, keep,
                )
            } else null) ?: return true
            if (!purgeGeneration(id, stale)) return false
        }
    }

    // ------------------------------------------------------------------------------------------------ lists

    /** GetIpListHeader: no entries and no count (entryCount stays 0); hidden lists too. */
    fun getIpListHeader(id: Long): IpList? = guard("getIpListHeader", null) { dao.get(id)?.toModel() }

    /** GetAllIpLists: headers with their entry counts in list order; scan snapshots only with [includeHidden]. */
    @JvmOverloads
    fun getAllIpLists(includeHidden: Boolean = false): List<IpList> = guard("getAllIpLists", emptyList()) {
        (if (includeHidden) dao.allWithCounts() else dao.visibleWithCounts()).map { it.list.toModel(it.entryCount) }
    }

    /** A refresh's outcome (last_update, last_error) without touching the rest of the header; false when the list is gone. */
    fun saveUpdateResult(id: Long, lastUpdate: Long, lastError: String): Boolean {
        if (id < 0) return false
        return guard("saveUpdateResult", false) { dao.saveUpdateResult(id, lastUpdate, lastError) > 0 }
    }

    /** ReplaceEntries: atomic for readers; the first of duplicate (cidr, port) pairs wins. False when the list is gone. */
    fun replaceEntries(id: Long, entries: List<IpListEntry>): Boolean {
        if (id < 0) return false
        val fresh = unique(entries)
        return guard("replaceEntries", false) {
            claim(id) {
                val current = dao.generation(id) ?: return@claim false
                val staged = stage(id, current, fresh) ?: return@claim false
                purgeOther(id, staged.generation, above = false)
                true
            }
        }
    }
}
