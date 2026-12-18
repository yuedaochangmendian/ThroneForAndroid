package io.nekohasekai.sagernet.outbound.config

import java.io.Closeable

/**
 * The loopback ports a generated config listens on once its box or probe runs, held until [close].
 * Generated configs no longer reserve bridge ports on Android, so this lease is a no-op marker kept
 * for the build/probe API that passes it through; closing it is always safe.
 */
class PortLease : Closeable {
    override fun close() {}
}
