package io.nekohasekai.sagernet.scan

/**
 * Configs::IpListEntry (IpList.h). [cidr] is canonical: the masked network, host addresses without a suffix
 * ("1.2.3.4", "1.2.3.0/24", "2606:4700::/32"). [latencyMs] (0 = unknown) and [lossPct] (the share of handshakes or
 * burst queries left unanswered, -1 = unknown) are kept by scan result lists only.
 */
data class IpListEntry(
    @JvmField val cidr: String,
    @JvmField val port: Int = 0,
    @JvmField val latencyMs: Int = 0,
    @JvmField val lossPct: Int = -1,
)

/** Configs::IpList: a header, with [entries] only when [entriesLoaded]; header loads fill [entryCount] instead. */
class IpList(
    @JvmField var id: Long = -1L,
    @JvmField var name: String = "",
    /** The scan that owns this list (result or snapshot); -1 for user lists. */
    @JvmField var relatedTestId: Long = -1L,
    @JvmField var role: Role = Role.User,
    @JvmField var sourceKind: SourceKind = SourceKind.Manual,
    /** [SourceKind.Url]: an http(s) URL serving text. */
    @JvmField var source: String = "",
    @JvmField var autoUpdate: Boolean = false,
    /** Minutes; values below 30 are treated as 30. */
    @JvmField var updateInterval: Int = 1440,
    /** Epoch seconds of the last successful refresh; on a scan snapshot, the replace-pending flag. */
    @JvmField var lastUpdate: Long = 0L,
    @JvmField var lastError: String = "",
    @JvmField var entries: List<IpListEntry> = emptyList(),
    @JvmField var entryCount: Int = 0,
    @JvmField var entriesLoaded: Boolean = false,
) {
    enum class Role(@JvmField val code: Int) {
        User(0), ScanResult(1), ScanSnapshot(2);

        companion object {
            @JvmStatic
            fun of(code: Int): Role = Role.entries.firstOrNull { it.code == code } ?: User
        }
    }

    enum class SourceKind(@JvmField val code: Int) {
        Manual(0), Url(1);

        companion object {
            /** A retired rule-set source (2) loads as Manual: its entries stay and it never refreshes. */
            @JvmStatic
            fun of(code: Int): SourceKind = if (code == Url.code) Url else Manual
        }
    }

    val isRemote: Boolean get() = sourceKind != SourceKind.Manual && source.isNotEmpty()

    val isHidden: Boolean get() = role == Role.ScanSnapshot
}
