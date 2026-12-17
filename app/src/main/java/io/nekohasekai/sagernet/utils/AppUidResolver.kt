package io.nekohasekai.sagernet.utils

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserManager
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.app

/**
 * Resolves package names to app UIDs for the root helpers (and auto_redirect), across every Android
 * user/profile that holds the package. Only public APIs are used:
 * - the current user's package manager gives the app id / shared uid;
 * - UserManager.getUserProfiles() gives the profile user ids;
 * - PackageManager.getPackagesForUid(appId + userId * PER_USER_RANGE) confirms the package is
 *   installed in that user (a shared UID's packages resolve to the same UID).
 */
object AppUidResolver {

    /** UserHandle.PER_USER_RANGE; also the stride of a full Android UID. */
    const val PER_USER_RANGE = 100000

    class Result(
        val uids: List<Int>,
        val unresolved: List<String>,
        val sharedUids: Map<Int, List<String>>,
    )

    fun resolve(packageNames: Collection<String>): Result {
        val pm = app.packageManager
        val profileUsers = profileUserIds()
        val uids = LinkedHashSet<Int>()
        val unresolved = ArrayList<String>()
        val shared = LinkedHashMap<Int, List<String>>()
        for (raw in packageNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct()) {
            val currentUid = runCatching { pm.getApplicationInfo(raw, 0).uid }.getOrNull()
            if (currentUid == null) {
                unresolved.add(raw)
                continue
            }
            val appId = currentUid % PER_USER_RANGE
            var found = false
            for (userId in profileUsers) {
                val candidate = appId + userId * PER_USER_RANGE
                val packages = runCatching { pm.getPackagesForUid(candidate) }.getOrNull()
                if (packages != null && raw in packages) {
                    uids.add(candidate)
                    found = true
                    if (packages.size > 1) shared[candidate] = packages.toList().sorted()
                }
            }
            if (!found) {
                // The current user always has the package (getApplicationInfo succeeded above);
                // keep the actual uid as a fallback if getPackagesForUid failed or omitted it.
                uids.add(currentUid)
                runCatching { pm.getPackagesForUid(currentUid) }.getOrNull()?.takeIf { it.size > 1 }
                    ?.let { shared[currentUid] = it.toList().sorted() }
            }
        }
        if (unresolved.isNotEmpty()) {
            Logs.w("app uid resolver: packages not installed: ${unresolved.joinToString(", ")}")
        }
        for ((uid, packages) in shared) {
            Logs.w("app uid resolver: packages $packages share UID $uid; eBPF/auto_redirect applies to all of them")
        }
        return Result(uids.sorted(), unresolved, shared)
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
