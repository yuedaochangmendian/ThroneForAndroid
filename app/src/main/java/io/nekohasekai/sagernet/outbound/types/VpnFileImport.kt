package io.nekohasekai.sagernet.outbound.types

import io.nekohasekai.sagernet.outbound.link.Hosts

/**
 * The QHostAddress::parseSubnet port of src/configs/sub/vpnFileImport.cpp (its anonymous namespace, `vpnfi*`).
 * Retained after the OpenVPN/OpenConnect removal for [WireGuard]'s full-tunnel check; the rest of the VPN file
 * import toolkit went with the retired protocols.
 */
internal object VpnFileImport {
    private val UNSIGNED = Regex("\\+?[0-9]+")

    /** QChar::isSpace(): ASCII whitespace, NEL, NBSP and the Unicode separator categories. */
    fun isSpace(c: Char): Boolean {
        if (c == ' ' || c in '\t'..'\r' || c == '\u0085' || c == '\u00a0') return true
        val type = Character.getType(c)
        return type == Character.SPACE_SEPARATOR.toInt() || type == Character.LINE_SEPARATOR.toInt() ||
            type == Character.PARAGRAPH_SEPARATOR.toInt()
    }

    /** QString::trimmed(). */
    fun trimmed(s: String): String {
        var start = 0
        var end = s.length
        while (start < end && isSpace(s[start])) start++
        while (end > start && isSpace(s[end - 1])) end--
        return s.substring(start, end)
    }

    /** QString::simplified(): trimmed, inner whitespace runs collapsed to one space. */
    private fun simplified(s: String): String {
        val sb = StringBuilder()
        var pendingSpace = false
        for (c in trimmed(s)) {
            if (isSpace(c)) {
                pendingSpace = true
                continue
            }
            if (pendingSpace) sb.append(' ')
            pendingSpace = false
            sb.append(c)
        }
        return sb.toString()
    }

    // QString::toUInt skips ASCII whitespace only: NBSP or NEL around a number fails there.
    private fun numberText(s: String): String = s.trim { it == ' ' || it in '\t'..'\r' }

    private fun toUInt(s: String): Long? {
        val t = numberText(s)
        if (!UNSIGNED.matches(t)) return null
        val v = t.toLongOrNull() ?: return null
        return if (v > 0xFFFFFFFFL) null else v
    }

    /** QHostAddress(text) for a string containing ':' (qhostaddress.cpp parse): the 16 bytes and the scope id. */
    private fun parseHostAddressV6(text: String): Pair<ByteArray, String>? {
        val a = simplified(text)
        if (a.isEmpty()) return null
        val pct = a.lastIndexOf('%')
        val scope = if (pct >= 0) a.substring(pct + 1) else ""
        val bytes = Hosts.parseIpv6(if (pct >= 0) a.substring(0, pct) else a) ?: return null
        return Pair(bytes, scope)
    }

    /** QNetmask::setAddress: the prefix length of an IP-style netmask, null unless it is 1s followed by 0s. */
    private fun netmaskPrefixLength(text: String): Int? {
        val a = simplified(text)
        val bytes: ByteArray = if (a.contains(':')) {
            parseHostAddressV6(a)?.first ?: return null
        } else {
            val v4 = Hosts.parseIpv4(a) ?: return null
            byteArrayOf((v4 shr 24).toByte(), (v4 shr 16).toByte(), (v4 shr 8).toByte(), v4.toByte())
        }
        var netmask = 0
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 255) {
                netmask += 8
                i++
                continue
            }
            netmask += when (b) {
                254 -> 7
                252 -> 6
                248 -> 5
                240 -> 4
                224 -> 3
                192 -> 2
                128 -> 1
                0 -> 0
                else -> return null
            }
            break
        }
        i++
        while (i < bytes.size) {
            if (bytes[i].toInt() != 0) return null
            i++
        }
        return netmask
    }

    /** clearBits (qhostaddress.cpp) for a 128-bit address. */
    private fun clearBits(where: ByteArray, start: Int) {
        val end = 128
        if (start == end) return
        val bytemask = 256 - (1 shl (8 - (start and 7)))
        where[start / 8] = (where[start / 8].toInt() and bytemask).toByte()
        for (i in (start + 7) / 8 until end / 8) where[i] = 0
    }

    /**
     * QHostAddress::parseSubnet (qhostaddress.cpp): "a.b.c.d/nn", "a.b.c.d/m.m.m.m", the short "a.b/nn" forms and
     * "<ipv6>/nn"; the host bits are cleared. Returns the network address text and the prefix length, or null.
     */
    fun parseSubnet(subnet: String): Pair<String, Int>? {
        if (subnet.isEmpty()) return null
        val slash = subnet.indexOf('/')
        val netStr = if (slash != -1) subnet.substring(0, slash) else subnet
        var netmask = -1L
        val isIpv6 = netStr.contains(':')
        if (slash != -1) {
            netmask = if (!isIpv6 && subnet.indexOf('.', slash + 1) != -1) {
                (netmaskPrefixLength(subnet.substring(slash + 1)) ?: return null).toLong()
            } else {
                toUInt(subnet.substring(slash + 1)) ?: return null
            }
        }
        if (isIpv6) {
            if (netmask > 128) return null
            if (netmask < 0) netmask = 128
            val (bytes, scope) = parseHostAddressV6(netStr) ?: return null
            clearBits(bytes, netmask.toInt())
            val text = Hosts.formatIpv6(bytes) + (if (scope.isNotEmpty()) "%$scope" else "")
            return Pair(text, netmask.toInt())
        }
        if (netmask > 32) return null
        val parts = netStr.split('.').toMutableList()
        if (parts.size > 4) return null
        if (parts[parts.size - 1].isEmpty()) parts.removeAt(parts.size - 1)
        var addr = 0L
        for (part in parts) {
            val byteValue = toUInt(part) ?: return null
            if (byteValue > 255) return null
            addr = (addr shl 8) + byteValue
        }
        addr = (addr shl (8 * (4 - parts.size))) and 0xFFFFFFFFL
        if (netmask == -1L) {
            netmask = (8 * parts.size).toLong()
        } else if (netmask == 0L) {
            addr = 0
        } else if (netmask != 32L) {
            val shift = (32 - netmask).toInt()
            addr = addr and (((0xFFFFFFFFL ushr shift) shl shift) and 0xFFFFFFFFL)
        }
        return Pair(Hosts.formatIpv4(addr), netmask.toInt())
    }
}
