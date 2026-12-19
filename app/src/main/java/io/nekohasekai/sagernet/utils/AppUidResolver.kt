package io.nekohasekai.sagernet.utils

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserManager
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves package names to app UIDs for the root helpers (and auto_redirect), across every Android
 * user/profile that holds the package. Only public APIs are used:
 * - the current user's package manager gives the app id / shared uid;
 * - UserManager.getUserProfiles() gives the profile user ids;
 * - PackageManager.getPackagesForUid(appId + userId * PER_USER_RANGE) confirms the package is
 *   installed in that user (a shared UID's packages resolve to the same UID).
 *
 * Unresolved (not installed) packages are skipped, never an error: callers fall back to an empty uid
 * list (or the app's own uid for include mode). Results for the same package set are cached briefly
 * and warnings are logged only when the unresolved/shared-UID set changes, since config generation
 * runs on every connection and test batch.
 */
object AppUidResolver {

    /** UserHandle.PER_USER_RANGE; also the stride of a full Android UID. */
    const val PER_USER_RANGE = 100000

    private const val CACHE_TTL_MS = 30_000L

    class Result(
        val uids: List<Int>,
        val unresolved: List<String>,
        val sharedUids: Map<Int, List<String>>,
    )

    private class CacheEntry(val result: Result, val at: Long)

    private val cache = ConcurrentHashMap<List<String>, CacheEntry>()
    private val logLock = Any()
    private var lastUnresolved: List<String> = emptyList()
    private var lastSharedUids: Map<Int, List<String>> = emptyMap()

    fun resolve(packageNames: Collection<String>): Result {
        val packages = packageNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        val now = System.currentTimeMillis()
        cache[packages]?.takeIf { now - it.at in 0L..CACHE_TTL_MS }?.let { return it.result }
        val result = resolveUncached(packages)
        if (cache.size > 64) cache.clear()
        cache[packages] = CacheEntry(result, now)
        logChanges(result)
        return result
    }

    private fun resolveUncached(packages: List<String>): Result {
        val pm = app.packageManager
        val profileUsers = profileUserIds()
        val uids = LinkedHashSet<Int>()
        val unresolved = ArrayList<String>()
        val shared = LinkedHashMap<Int, List<String>>()
        for (raw in packages) {
            val currentUid = runCatching { pm.getApplicationInfo(raw, 0).uid }.getOrNull()
                ?: uidInOtherProfile(raw)
            if (currentUid == null) {
                unresolved.add(raw)
                continue
            }
            val appId = currentUid % PER_USER_RANGE
            var found = false
            for (userId in profileUsers) {
                val candidate = appId + userId * PER_USER_RANGE
                val packagesOfUid = runCatching { pm.getPackagesForUid(candidate) }.getOrNull()
                if (packagesOfUid != null && raw in packagesOfUid) {
                    uids.add(candidate)
                    found = true
                    if (packagesOfUid.size > 1) shared[candidate] = packagesOfUid.toList().sorted()
                }
            }
            // getPackagesForUid only sees the current user, so a package that is installed in both the
            // current user and a work profile yields only the current-user uid above. LauncherApps can
            // query each profile individually and reports the real uid installed there, so ask it for
            // every profile (including the current user) and add those uids directly.
            for (uid in launcherProfileUids(raw)) {
                if (uids.add(uid)) found = true
                // Shared-UID packages of other profiles are invisible to this PM; a null result is
                // expected there and simply skips the shared-UID report for that uid.
                runCatching { pm.getPackagesForUid(uid) }.getOrNull()?.takeIf { it.size > 1 }
                    ?.let { shared[uid] = it.toList().sorted() }
            }
            if (!found) {
                // The current user always has the package (getApplicationInfo succeeded above);
                // keep the actual uid as a fallback if getPackagesForUid failed or omitted it.
                uids.add(currentUid)
                runCatching { pm.getPackagesForUid(currentUid) }.getOrNull()?.takeIf { it.size > 1 }
                    ?.let { shared[currentUid] = it.toList().sorted() }
            }
        }
        return Result(uids.sorted(), unresolved, shared)
    }

    /**
     * The real uid of [packageName] in every profile where LauncherApps can see it. Unlike
     * PackageManager.getPackagesForUid, LauncherApps.getApplicationInfo(packageName, 0, user) is the
     * authoritative "installed in this user" check for any user in [LauncherApps.getProfiles].
     * Returns an empty list when LauncherApps is unavailable or the package is in no profile.
     */
    private fun launcherProfileUids(packageName: String): List<Int> {
        val launcherApps = runCatching {
            app.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        }.getOrNull() ?: return emptyList()
        val profiles = runCatching { launcherApps.profiles }.getOrNull() ?: return emptyList()
        val result = LinkedHashSet<Int>()
        for (user in profiles) {
            runCatching { launcherApps.getApplicationInfo(packageName, 0, user).uid }
                .getOrNull()?.let(result::add)
        }
        return result.toList()
    }

    private fun logChanges(result: Result) {
        synchronized(logLock) {
            if (result.unresolved != lastUnresolved) {
                if (result.unresolved.isNotEmpty()) {
                    Logs.w("app uid resolver: packages not installed: ${result.unresolved.joinToString(", ")}")
                }
                lastUnresolved = result.unresolved
            }
            if (result.sharedUids != lastSharedUids) {
                for ((uid, packages) in result.sharedUids) {
                    Logs.w("app uid resolver: packages $packages share UID $uid; eBPF/auto_redirect applies to all of them")
                }
                lastSharedUids = result.sharedUids
            }
        }
    }

    /**
     * A package installed only in a work profile / secondary user is invisible to the current
     * user's PackageManager. Query each profile's LauncherApps when available; failures
     * (permission or missing profile access) leave the package unresolved as before.
     */
    private fun uidInOtherProfile(packageName: String): Int? {
        val launcherApps = runCatching {
            app.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        }.getOrNull() ?: return null
        val profiles = runCatching { launcherApps.profiles }.getOrNull() ?: return null
        val currentUser = Process.myUserHandle()
        for (user in profiles) {
            if (user == currentUser) continue
            val uid = runCatching { launcherApps.getApplicationInfo(packageName, 0, user).uid }.getOrNull()
            if (uid != null) return uid
        }
        return null
    }

    private fun profileUserIds(): List<Int> {
        val users = LinkedHashSet<Int>()
        users.add(Process.myUid() / PER_USER_RANGE)
        runCatching {
            val userManager = app.getSystemService(Context.USER_SERVICE) as? UserManager ?: return@runCatching
            for (handle in userManager.userProfiles) {
                val userId = handle.hashCode()
                if (userId in 0 until 1000) users.add(userId)
            }
        }.onFailure {
            Logs.w("app uid resolver: cannot list user profiles: ${it.message}")
        }
        return users.toList()
    }
}
