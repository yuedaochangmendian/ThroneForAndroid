package io.nekohasekai.sagernet.update

/**
 * Semantic-version precedence (semver.org §11) of release tags such as `v1.7.0` and `1.7.0-pre.12`. This fork's
 * `MAJOR.MINOR.PATCH-coui.N` and preview `...-coui.N-pre.B` versions carry an explicit COUI track so the coui counter
 * and preview build number compare numerically, a coui release outranks its own previews, and the COUI track sorts
 * above a plain upstream version with the same core (while the next core version stays newer).
 */
object Semver {

    private val COUI_RELEASE = Regex("^coui\\.(\\d+)$")
    private val COUI_PREVIEW = Regex("^coui\\.(\\d+)-pre\\.(\\d+)$")

    /**
     * [pre] holds the dot-separated pre-release identifiers of standard SemVer versions (empty for plain releases and
     * for COUI versions, whose ordering is carried by [coui]/[couiPreview]). [isPrerelease] is the channel signal used
     * by release notes; it never treats a stable `-coui.N` release as a prerelease.
     */
    class Version(
        val core: List<Long>,
        val pre: List<String>,
        val coui: Long?,
        val couiPreview: Long?,
    ) {
        val isPrerelease: Boolean get() = couiPreview != null || pre.isNotEmpty()
    }

    /** `[v]MAJOR[.MINOR[.PATCH]][-PRERELEASE][+BUILD]`, or null; build metadata is ignored. */
    fun parse(text: String): Version? {
        val s = text.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val core = s.substringBefore('-').split('.')
        if (core.size !in 1..3) return null
        val numbers = core.map { part -> part.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toLongOrNull() ?: return null }
        var pre = emptyList<String>()
        var coui: Long? = null
        var couiPreview: Long? = null
        if ('-' in s) {
            val raw = s.substringAfter('-')
            val release = COUI_RELEASE.matchEntire(raw)
            val preview = COUI_PREVIEW.matchEntire(raw)
            when {
                release != null -> coui = release.groupValues[1].toLongOrNull() ?: return null
                preview != null -> {
                    coui = preview.groupValues[1].toLongOrNull() ?: return null
                    couiPreview = preview.groupValues[2].toLongOrNull() ?: return null
                }

                else -> {
                    pre = raw.split('.')
                    if (pre.any { it.isEmpty() }) return null
                }
            }
        }
        return Version(numbers + List(3 - numbers.size) { 0L }, pre, coui, couiPreview)
    }

    fun compare(a: Version, b: Version): Int {
        for (i in 0 until 3) {
            val c = a.core[i].compareTo(b.core[i])
            if (c != 0) return c
        }
        val aCoui = a.coui
        val bCoui = b.coui
        if (aCoui != null && bCoui != null) {
            val c = aCoui.compareTo(bCoui)
            if (c != 0) return c
            val aPre = a.couiPreview
            val bPre = b.couiPreview
            return when {
                aPre == null && bPre == null -> 0
                aPre == null -> 1
                bPre == null -> -1
                else -> aPre.compareTo(bPre)
            }
        }
        if (aCoui != null || bCoui != null) {
            // A plain release outranks a COUI preview of the same core, while a COUI release outranks a plain release.
            return if (aCoui != null) {
                if (a.isPrerelease && !b.isPrerelease) -1 else 1
            } else {
                if (b.isPrerelease && !a.isPrerelease) 1 else -1
            }
        }
        // Standard SemVer: a release outranks its pre-releases.
        if (a.pre.isEmpty() || b.pre.isEmpty()) return b.pre.size.coerceAtMost(1) - a.pre.size.coerceAtMost(1)
        for (i in 0 until minOf(a.pre.size, b.pre.size)) {
            val c = compareIdentifier(a.pre[i], b.pre[i])
            if (c != 0) return c
        }
        return a.pre.size.compareTo(b.pre.size)
    }

    /** Positive when [a] is newer than [b]; null when either is not a version. */
    fun compare(a: String, b: String): Int? {
        return compare(parse(a) ?: return null, parse(b) ?: return null)
    }

    private fun compareIdentifier(a: String, b: String): Int {
        val na = a.takeIf { it.all(Char::isDigit) }?.toBigIntegerOrNull()
        val nb = b.takeIf { it.all(Char::isDigit) }?.toBigIntegerOrNull()
        return when {
            na != null && nb != null -> na.compareTo(nb)
            na != null -> -1
            nb != null -> 1
            else -> a.compareTo(b)
        }
    }
}
