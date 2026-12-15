package io.nekohasekai.sagernet.outbound.import

import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.outbound.BuildContext
import io.nekohasekai.sagernet.outbound.Outbound
import io.nekohasekai.sagernet.outbound.OutboundFactory
import io.nekohasekai.sagernet.outbound.QtStrings
import io.nekohasekai.sagernet.outbound.common.TLS_UNSAFE_FINGERPRINT
import io.nekohasekai.sagernet.outbound.json.JsonArray
import io.nekohasekai.sagernet.outbound.json.JsonInput
import io.nekohasekai.sagernet.outbound.json.JsonObject
import io.nekohasekai.sagernet.outbound.json.JsonValues
import io.nekohasekai.sagernet.outbound.json.JsonWriter
import io.nekohasekai.sagernet.outbound.json.jsonObjectOf
import io.nekohasekai.sagernet.outbound.link.Base64Strict
import io.nekohasekai.sagernet.outbound.link.LinkCodec
import io.nekohasekai.sagernet.outbound.link.LinkParser
import io.nekohasekai.sagernet.outbound.types.Custom
import io.nekohasekai.sagernet.outbound.types.Shadowsocks
import io.nekohasekai.sagernet.outbound.types.WireGuard
import io.nekohasekai.sagernet.validation.Issue
import io.nekohasekai.sagernet.validation.ParseDiag
import io.nekohasekai.sagernet.validation.Severity
import io.nekohasekai.sagernet.validation.Validation
import io.nekohasekai.sagernet.validation.vplural
import io.nekohasekai.sagernet.validation.vtr
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * The desktop's subscription / clipboard / file parser (src/configs/sub/SubscriptionParser.cpp with the scanning
 * helpers of include/configs/sub/SubscriptionScan.hpp). [parse] is ParseText: the whole body is base64-decoded
 * when it looks like one blob (standard, then a wrapped standard blob, then the url-safe alphabet), then the
 * document is classified in the desktop's order: JSON (sing-box outbounds / endpoints,
 * SIP008), Clash YAML, a WireGuard INI file, an OpenVPN profile, an OpenConnect profile, and finally one item per
 * line (a line opening a bracket yields its balanced JSON block), each of which may itself be base64 or a share
 * link. Every parsed profile goes through stripForeignState and validate: an Error issue refuses it, and every item
 * that was refused or carries issues leaves a [ParseReport].
 */
object ProfileImport {

    /** The profiles produced and one [ParseReport] per item that was refused or carries issues. */
    class Result(@JvmField val outbounds: List<Outbound>, @JvmField val reports: List<ParseReport>) {
        /** The reports as log lines, "source: [error] field: message". */
        val messages: List<String>
            get() = reports.flatMap { report ->
                report.issues.map { issue ->
                    val tag = if (issue.severity == Severity.Error) "[error]" else "[warning]"
                    val text = if (issue.field.isEmpty()) issue.message else issue.field + ": " + issue.message
                    if (report.source.isEmpty()) "$tag $text" else "${report.source}: $tag $text"
                }
            }

        /** The aggregate for the import box; the caller sets the stored count with [ImportReport.setImported]. */
        fun report(): ImportReport = ImportReport().also { it.addAll(reports) }
    }

    private const val MAX_DEPTH = 16

    /** The size cap of a compressed vpn:// payload (SubscriptionParser.cpp). */
    private const val MAX_VPN_PAYLOAD = 16L * 1024 * 1024

    /**
     * [ctx] carries the global settings validate reads (SettingsMapper.buildContext()). [fileName] is the base name of
     * the file [text] came from, "" for other text: it names the profile of a file that holds just one and gives it no
     * name of its own.
     */
    @JvmStatic
    @JvmOverloads
    fun parse(
        text: String,
        ctx: BuildContext = BuildContext.DEFAULT,
        fileName: String = "",
    ): Result {
        var body = Scan.trim(text)
        if (body.isEmpty()) return Result(emptyList(), emptyList())
        if (Scan.looksLikeBase64(body)) {
            Scan.decodeBase64(body)?.let { body = it }
        } else if (Scan.looksLikeWrappedBase64(body)) {
            Scan.decodeBase64Lenient(body)?.let { body = it }
        } else if (Scan.looksLikeUrlSafeBase64(body)) {
            Scan.decodeBase64UrlSafe(body)?.let { body = it }
        }
        val parser = Parser(ctx, fileName.trim())
        parser.document(body, allowBase64 = false, needParse = true, depth = 0)
        parser.finish()
        return Result(parser.produced, parser.reports)
    }

    /** ShippedRoutingLink (SubscriptionParser.cpp:1223): the first `<scheme>://routing/...` line of a body, plain or base64; "" when none. */
    fun shippedRoutingLink(text: String): String {
        var body = Scan.trim(text)
        if (body.isEmpty()) return ""
        if (Scan.looksLikeBase64(body)) {
            Scan.decodeBase64(body)?.let { body = it }
        } else if (Scan.looksLikeWrappedBase64(body)) {
            Scan.decodeBase64Lenient(body)?.let { body = it }
        } else if (Scan.looksLikeUrlSafeBase64(body)) {
            Scan.decodeBase64UrlSafe(body)?.let { body = it }
        }
        var found = ""
        Scan.forEachLine(body) { raw ->
            val line = Scan.trim(raw)
            if (!isRoutingLink(line)) return@forEachLine true
            found = line
            false
        }
        return found
    }

    /** "happ://routing/onadd/...": a routing profile for the group, read by [shippedRoutingLink], not a proxy. */
    fun isRoutingLink(line: String): Boolean {
        val scheme = linkScheme(line)
        return scheme.isNotEmpty() && line.regionMatches(scheme.length, "://routing/", 0, 11, ignoreCase = true)
    }

    /**
     * WrappedSubscription (SubscriptionParser.hpp): what another app's import link (happ://add/..., *://install-config?url=...,
     * sing-box://import-remote-profile?url=...) or throne://addsub carries. [url] is the http(s) subscription URL, empty
     * when there is none; [refusal] says why the link cannot be added.
     */
    class WrappedSubscription(@JvmField val url: String = "", @JvmField val name: String = "", @JvmField val refusal: String = "") {
        val none: Boolean get() = url.isEmpty() && refusal.isEmpty()
    }

    private val CRYPT_COMMAND = Regex("crypt[0-9]*")

    /** UnwrapSubscriptionLink (SubscriptionParser.cpp). */
    @JvmStatic
    fun unwrapSubscriptionLink(link: String): WrappedSubscription {
        val none = WrappedSubscription()
        val text = QtStrings.trimmed(link)
        val sep = text.indexOf("://")
        if (sep <= 0 || text.contains('\n')) return none
        val scheme = text.substring(0, sep).lowercase()
        // A share link of a protocol Throne imports is never a wrapper, whatever its host is called.
        if (OutboundFactory.typeForScheme(text) != null) return none
        var rest = text.substring(sep + 3)
        // The fragment names the subscription (hiddify, sing-box); it is never sent to the server.
        var fragment = ""
        val hash = rest.indexOf('#')
        if (hash >= 0) {
            fragment = QtStrings.trimmed(LinkCodec.decodeFully(rest.substring(hash + 1)))
            rest = rest.substring(0, hash)
        }
        var end = 0
        while (end < rest.length && rest[end] != '/' && rest[end] != '?') end++
        val command = rest.substring(0, end).lowercase()
        val tail = rest.substring(end)

        val name = StringBuilder()
        var candidate = ""
        val queryForm = tail.startsWith('?') || tail.startsWith("/?")
        when {
            scheme == "throne" -> {
                if (command != "addsub") return none
                val payload = if (tail.startsWith('/')) tail.substring(1) else ""
                // A plain URL, else base64 (which never starts with "http") of the URL with its name as the fragment.
                if (payload.startsWith("http", ignoreCase = true)) {
                    candidate = payload
                } else {
                    val query = payload.indexOf('?')
                    val encoded = LinkCodec.decodeFully(if (query < 0) payload else payload.substring(0, query))
                    val decoded = (Base64Strict.decode(encoded) ?: Base64Strict.decode(encoded, urlSafe = true))
                        ?.toString(Charsets.UTF_8).orEmpty()
                    val inner = QtStrings.trimmed(decoded)
                    val innerHash = inner.indexOf('#')
                    if (innerHash >= 0) {
                        name.append(LinkCodec.decodeFully(inner.substring(innerHash + 1)))
                        candidate = inner.substring(0, innerHash)
                    } else {
                        candidate = inner
                    }
                }
            }

            scheme == "http" || scheme == "https" -> return none
            // happ://crypt/ to crypt5/, v2raytun://crypt/: encrypted with the app's own key.
            CRYPT_COMMAND.matches(command) -> return WrappedSubscription(refusal = vtr(R.string.validation_import_wrapped_encrypted, scheme))
            command == "add" || command == "import" -> {
                // happ://add/<url>, streisand://import/<url>, hiddify://import/<url>#name
                if (queryForm) candidate = wrappedQueryUrl(tail.substring(tail.indexOf('?') + 1), name)
                else if (tail.startsWith('/')) candidate = tail.substring(1)
            }

            command == "install-config" || command == "import-remote-profile" || command == "subscription" -> {
                if (queryForm) candidate = wrappedQueryUrl(tail.substring(tail.indexOf('?') + 1), name)
            }

            else -> return none
        }

        if (candidate.startsWith("http%3a", ignoreCase = true) || candidate.startsWith("https%3a", ignoreCase = true)) {
            candidate = LinkCodec.decodeFully(candidate)
        }
        val url = wrappedHttpUrl(candidate)
        if (url.isEmpty()) return WrappedSubscription(refusal = vtr(R.string.validation_import_wrapped_no_url, scheme))
        return WrappedSubscription(url, name.toString().ifEmpty { fragment })
    }

    private fun wrappedHttpUrl(candidate: String): String {
        val text = QtStrings.trimmed(candidate)
        val url = LinkParser.parse(text)
        if (!url.isValid || url.host.isEmpty() || (url.scheme != "http" && url.scheme != "https")) return ""
        return text
    }

    /**
     * The url parameter: percent-encoded up to the next '&', or raw to the end of the query (Remnawave appends it last)
     * unless an '&' comes before the raw URL's own '?' (Marzban pages append &name= after it). A name= parameter fills
     * [name] while it is empty.
     */
    private fun wrappedQueryUrl(query: String, name: StringBuilder): String {
        var start = if (query.startsWith("url=", ignoreCase = true)) 0 else -1
        if (start < 0) {
            val found = query.indexOf("&url=", ignoreCase = true)
            if (found >= 0) start = found + 1
        }
        if (start < 0) return ""
        fun readName(params: String) {
            for (param in params.split('&')) {
                if (name.isEmpty() && param.startsWith("name=", ignoreCase = true)) {
                    name.append(QtStrings.trimmed(LinkCodec.decodeFully(param.substring(5))))
                }
            }
        }
        readName(query.substring(0, start))
        val value = query.substring(start + 4)
        if (value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)) {
            val cut = value.indexOf('&')
            val ownQuery = value.indexOf('?')
            if (cut < 0 || (ownQuery in 0 until cut)) return value
            readName(value.substring(cut + 1))
            return value.substring(0, cut)
        }
        val amp = value.indexOf('&')
        if (amp >= 0) readName(value.substring(amp + 1))
        return LinkCodec.decodeFully(if (amp < 0) value else value.substring(0, amp))
    }

    /** looksLikeSip008Array (SubscriptionParser.cpp). */
    private fun looksLikeSip008Array(doc: Any): Boolean {
        if (doc !is JsonArray || doc.isEmpty()) return false
        val first = doc[0] as? JsonObject ?: return false
        return first.contains("server") && first.contains("server_port") && first.contains("method")
    }

    /** singBoxReportUnmodelled: set sing-box keys no profile stores; local knobs such as kernel TLS go silently. */
    private fun singBoxReportUnmodelled(out: JsonObject, issues: MutableList<Issue>) {
        val dropped = ArrayList<String>()
        val tls = out.obj("tls")
        val engine = QtStrings.trimmed(tls.string("engine"))
        if (engine.isNotEmpty() && engine != "go") dropped.add("tls.engine")
        val tricks = tls.obj("tls_tricks")
        for (key in listOf("padding_mode", "padding_size", "padding_sni")) {
            if (QtStrings.trimmed(tricks.string(key)).isNotEmpty()) dropped.add("tls.tls_tricks.$key")
        }
        if (dropped.isEmpty()) return
        issues.add(parserWarning(vtr(R.string.validation_import_singbox_unstorable, dropped.joinToString(", "))))
    }

    private enum class SingBoxSubType { OutboundInJson, OutboundJsonArray, OutboundObject, Invalid }
    private enum class LegacySubType { OutboundInJson, OutboundJsonArray, OutboundObject, ConfigJsonArray, Invalid }

    private fun parserError(message: String, field: String = "") = Issue(Severity.Error, field, message)
    private fun parserWarning(message: String, field: String = "") = Issue(Severity.Warning, field, message)
    private fun elide(text: String): String {
        val trimmed = text.trim()
        return if (trimmed.length > 64) trimmed.take(64) + "…" else trimmed
    }
    /** Non-proxy entries every full config carries; skipping them is not worth a report. */
    private fun isSingBoxInfraType(type: String) =
        type == "direct" || type == "block" || type == "dns" || type == "selector" || type == "urltest"
    private val CLASH_INFRA_TYPES = setOf(
        "direct", "reject", "reject-drop", "dns", "pass", "compatible", "relay", "select", "url-test", "fallback", "load-balance",
    )
    /** INI sections ("[Interface]", "[General]") also open with '['; JSON arrays hold values, not bare words. */
    private fun looksLikeJson(text: String): Boolean {
        if (text[0] == '{') return true
        val rest = Scan.trim(text.substring(1))
        if (rest.isEmpty()) return false
        val c = rest[0]
        return c == '{' || c == '[' || c == '"' || c == ']' || c == '-' || c in '0'..'9'
    }
    /** "ssr" for "ssr://...": the RFC 3986 scheme grammar, so plain text and "#key: value" metadata never qualify. */
    private fun linkScheme(line: String): String {
        val sep = line.indexOf("://")
        if (sep <= 0 || !(line[0] in 'a'..'z' || line[0] in 'A'..'Z')) return ""
        for (i in 1 until sep) {
            val c = line[i]
            if (!(c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '+' || c == '.' || c == '-')) return ""
        }
        return line.substring(0, sep)
    }
    /** Never the raw link: "scheme://host:port #name", the address taken from the parsed outbound when it has one. */
    private fun linkSource(link: String, ob: Outbound?): String {
        val sep = link.indexOf("://")
        val label = StringBuilder(if (sep > 0) link.substring(0, sep).lowercase() + "://" else "")
        var host = ob?.server?.trim().orEmpty()
        var port = ob?.serverPort ?: 0
        var name = ob?.name.orEmpty()
        if (host.isEmpty() || name.isBlank()) {
            val url = LinkParser.parse(link)
            // Base64 bodies (vmess://, legacy ss://) parse as a host; only a host:port authority is an address.
            if (host.isEmpty() && url.port > 0 && url.host.isNotEmpty()) {
                host = url.host
                port = url.port
            }
            if (name.isBlank()) name = url.fragment.orEmpty()
        }
        if (host.isNotEmpty()) {
            label.append(if (host.contains(':')) "[$host]" else host)
            if (port > 0) label.append(':').append(port)
        }
        val shown = elide(name)
        if (shown.isNotEmpty()) label.append(" #").append(shown)
        return label.toString()
    }
    private fun singBoxSource(endpoint: Boolean, tag: String, index: Int): String {
        val name = elide(tag)
        return if (endpoint) {
            if (name.isEmpty()) vtr(R.string.validation_import_singbox_endpoint_index, index.toString())
            else vtr(R.string.validation_import_singbox_endpoint_named, name)
        } else {
            if (name.isEmpty()) vtr(R.string.validation_import_singbox_outbound_index, index.toString())
            else vtr(R.string.validation_import_singbox_outbound_named, name)
        }
    }
    private fun clashSource(proxyName: String, index: Int): String {
        val name = elide(proxyName)
        return if (name.isEmpty()) vtr(R.string.validation_import_clash_proxy_index, index.toString())
        else vtr(R.string.validation_import_clash_proxy_named, name)
    }
    private fun namedFileSource(kind: String, profileName: String): String {
        val name = elide(profileName)
        return if (name.isEmpty()) kind else "$kind \"$name\""
    }

    private class Parser(
        private val ctx: BuildContext,
        private val fileName: String,
    ) {
        val produced = ArrayList<Outbound>()
        val reports = ArrayList<ParseReport>()

        /** Parser::finish: names a lone unnamed profile after the file. */
        fun finish() {
            if (fileName.isNotEmpty() && produced.size == 1) setNameIfEmpty(produced[0], fileName)
        }

        /** [source] is a function: labels are only built for items that have something to report. */
        private fun report(source: () -> String, imported: Boolean, issues: List<Issue>, subscriptions: List<LinkedSubscription> = emptyList()) {
            // A view such as ClashProxy re-reads a key for each block that uses it: one bad value, one issue.
            reports.add(ParseReport(source(), imported, issues.distinct(), subscriptions = subscriptions))
        }

        /** About the whole document rather than one profile: its errors become the import's reasons. */
        private fun reportDocument(source: String, issues: List<Issue>, subscriptions: List<LinkedSubscription> = emptyList()) {
            reports.add(ParseReport(source, false, issues.distinct(), document = true, subscriptions = subscriptions))
        }

        /**
         * Parser::accept: the import checks after a parse; an Error refuses the profile, warnings travel with it.
         * Android also refuses what the core it would run in cannot run (#63, [CoreSupport]).
         */
        private fun accept(outbound: Outbound?, parsed: Boolean, issues: MutableList<Issue>, source: () -> String) =
            accept(outbound, parsed, issues, emptyList(), source)

        private fun accept(
            outbound: Outbound?,
            parsed: Boolean,
            issues: MutableList<Issue>,
            subscriptions: List<LinkedSubscription>,
            source: () -> String,
        ) {
            var imported = false
            if (outbound == null || !parsed) {
                if (!Validation.hasError(issues)) issues.add(parserError(vtr(R.string.validation_import_unparsed)))
            } else {
                try {
                    outbound.stripForeignState(issues)
                    outbound.validate(issues, ctx)
                } catch (e: RuntimeException) {
                    issues.add(parserError(e.message ?: e.javaClass.simpleName))
                }
                CoreSupport.problem(outbound)?.let { issues.add(parserError(it)) }
                imported = !Validation.hasError(issues)
            }
            if (!imported || issues.isNotEmpty() || subscriptions.isNotEmpty()) report(source, imported, issues, subscriptions)
            if (imported) produced.add(outbound!!)
        }

        /** [ParseDiag.scoped], with an unexpected exception of [parse] reported as this item's error instead of aborting the import. */
        private inline fun guarded(issues: MutableList<Issue>, parse: () -> Boolean): Boolean = try {
            ParseDiag.scoped(issues, parse)
        } catch (e: Exception) {
            issues.add(parserError(unreadable(e)))
            false
        }

        private fun unreadable(e: Exception): String =
            e.message?.takeIf { it.isNotBlank() }?.let { vtr(R.string.validation_import_clash_unreadable_reason, it) }
                ?: vtr(R.string.validation_import_clash_unreadable)

        /** Parser::document (SubscriptionParser.cpp); [overrideName] names a WireGuard profile that has none. */
        fun document(raw: String, allowBase64: Boolean, needParse: Boolean, depth: Int, overrideName: String = "") {
            if (depth > MAX_DEPTH) return
            val text = Scan.trim(raw)
            if (text.isEmpty()) return

            if (allowBase64) {
                val decoded = when {
                    Scan.looksLikeBase64(text) -> Scan.decodeBase64(text)
                    Scan.looksLikeUrlSafeBase64(text) -> Scan.decodeBase64UrlSafe(text)
                    else -> null
                }
                if (decoded != null) {
                    document(decoded, allowBase64 = false, needParse = true, depth = depth + 1, overrideName = overrideName)
                    return
                }
            }

            if (text[0] == '{' || text[0] == '[' || text[0] == '/') {
                // sing-box reads its configs through a comment filter.
                val stripped = Scan.stripJsonComments(text)
                val body = Scan.trim(stripped)
                if (body.isNotEmpty() && (body[0] == '{' || body[0] == '[')) {
                    val parsed = JsonInput.parse(stripped)
                    if (parsed.value != null) {
                        json(parsed.value, body)
                        return
                    }
                    // Whole documents only: the per-line split of a broken one would repeat the error for every brace line.
                    if (needParse && looksLikeJson(body)) {
                        val before = produced.size
                        val reportedBefore = reports.size
                        documentBody(text, needParse, depth, overrideName)
                        if (produced.size == before && reports.size == reportedBefore) reportJsonSyntax(stripped, parsed)
                        return
                    }
                }
            }

            documentBody(text, needParse, depth, overrideName)
        }

        private fun documentBody(text: String, needParse: Boolean, depth: Int, overrideName: String) {
            if (text.contains("proxies:")) {
                clash(text)
                return
            }

            if (hasWireGuardSections(text)) {
                wireguardFile(text, overrideName)
                return
            }

            if (needParse && text.contains('\n')) {
                Scan.forEachItem(text) { item ->
                    document(item, allowBase64 = true, needParse = false, depth = depth + 1, overrideName = overrideName)
                }
                return
            }

            link(text, depth, overrideName)
        }

        private fun reportJsonSyntax(text: String, parsed: JsonInput.Result) {
            reportDocument("", listOf(parserError(jsonSyntaxMessage(text, parsed))))
        }

        /** jsonSyntaxMessage (SubscriptionParser.cpp): Qt's error text; the column counts UTF-8 bytes, as on the desktop. */
        private fun jsonSyntaxMessage(text: String, parsed: JsonInput.Result): String {
            val lineColumn = JsonInput.lineColumn(text, parsed.offset)
            return vtr(R.string.validation_import_json_syntax, JsonInput.errorString(parsed.error), lineColumn[0].toString(), lineColumn[1].toString())
        }

        /** Parser::json (SubscriptionParser.cpp): legacy-core documents are discarded; sing-box shares the `outbounds` wrapper. */
        private fun json(doc: Any, text: String) {
            val legacyType = legacySubType(doc)
            if (legacyType != LegacySubType.Invalid) {
                reportDocument("", listOf(parserWarning(vtr(R.string.validation_import_unsupported_core_discarded))))
                return
            }

            val subType = singBoxSubType(doc)
            if (subType == SingBoxSubType.OutboundObject) {
                val tag = (doc as JsonObject).string("tag")
                // The text as given, as the desktop stores it.
                val custom = Custom()
                custom.subtype = Custom.CUSTOM_OUTBOUND
                custom.config = text
                accept(custom, true, ArrayList()) { singBoxSource(false, tag, 1) }
                return
            }
            if (subType != SingBoxSubType.Invalid) {
                singBox(doc, subType)
                return
            }

            if (looksLikeSip008Array(doc)) {
                sip008(doc as JsonArray)
                return
            }
            if (text.contains("version") && text.contains("servers")) {
                sip008((doc as? JsonObject)?.array("servers") ?: JsonArray())
                return
            }
            // mihomo loads JSON configs too: YAML is a superset of JSON.
            if ((doc as? JsonObject)?.get("proxies") is JsonArray) {
                clash(text)
                return
            }
            reportDocument("", listOf(parserError(vtr(R.string.validation_import_json_unrecognized))))
        }

        /** getSingBoxSubType (SubscriptionParser.cpp). */
        private fun singBoxSubType(doc: Any): SingBoxSubType {
            if (doc is JsonObject) {
                if (doc.contains("outbounds") || doc.contains("endpoints")) return SingBoxSubType.OutboundInJson
                if (doc.contains("type")) return SingBoxSubType.OutboundObject
                return SingBoxSubType.Invalid
            }
            if (doc is JsonArray && doc.isNotEmpty()) {
                val first = doc[0]
                if (first is JsonObject && first.contains("type")) return SingBoxSubType.OutboundJsonArray
            }
            return SingBoxSubType.Invalid
        }

        /** SubscriptionParser.cpp's legacy-core subtype probe: it tags outbounds with `protocol` where sing-box uses `type`. */
        private fun legacySubType(doc: Any): LegacySubType {
            if (doc is JsonObject) {
                if (doc.contains("outbounds") && hasLegacyOutbound(doc.array("outbounds"))) return LegacySubType.OutboundInJson
                if (doc.contains("protocol")) return LegacySubType.OutboundObject
                return LegacySubType.Invalid
            }
            if (doc is JsonArray && doc.isNotEmpty()) {
                val first = doc[0]
                if (first is JsonObject) {
                    if (first.contains("protocol")) return LegacySubType.OutboundJsonArray
                    if (first.contains("outbounds") && hasLegacyOutbound(first.array("outbounds"))) return LegacySubType.ConfigJsonArray
                }
            }
            return LegacySubType.Invalid
        }

        private fun hasLegacyOutbound(outbounds: JsonArray): Boolean =
            outbounds.any { it is JsonObject && it.contains("protocol") }

        /** Parser::singBox (SubscriptionParser.cpp). */
        private fun singBox(doc: Any, type: SingBoxSubType) {
            val outbounds: JsonArray
            val endpoints: JsonArray
            when (type) {
                SingBoxSubType.OutboundInJson -> {
                    val json = doc as JsonObject
                    outbounds = json.array("outbounds")
                    endpoints = json.array("endpoints")
                }

                SingBoxSubType.OutboundJsonArray -> {
                    outbounds = doc as JsonArray
                    endpoints = JsonArray()
                }

                else -> return
            }
            fun handle(value: Any, endpoint: Boolean, index: Int) {
                val out = value as? JsonObject ?: return
                val source = { singBoxSource(endpoint, out.string("tag"), index) }
                if (out.isEmpty()) {
                    report(source, false, listOf(parserWarning(vtr(R.string.validation_import_empty_object))))
                    return
                }
                val type = out.string("type")
                val profileType = OutboundFactory.typeForSingBox(type)
                if (profileType == null) {
                    if (isSingBoxInfraType(type)) return
                    val message = if (type.isEmpty()) vtr(R.string.validation_import_missing_type)
                    else vtr(R.string.validation_import_singbox_unsupported, type)
                    report(source, false, listOf(parserWarning(message)))
                    return
                }
                val outbound = OutboundFactory.newByType(profileType)
                val issues = ArrayList<Issue>()
                val parsed = !outbound.invalid && guarded(issues) { outbound.parseFromJson(out) }
                // PasarGuard marks every WireGuard endpoint system; a kernel interface needs privileges and is Throne's to choose.
                if (parsed && outbound is WireGuard) outbound.system = false
                if (parsed) singBoxReportUnmodelled(out, issues)
                accept(outbound, parsed, issues, source)
            }
            for ((i, outbound) in outbounds.withIndex()) handle(outbound, false, i + 1)
            for ((i, endpoint) in endpoints.withIndex()) handle(endpoint, true, i + 1)
        }

        /** Parser::sip008 (SubscriptionParser.cpp). */
        private fun sip008(servers: JsonArray) {
            for ((i, o) in servers.withIndex()) {
                val index = i + 1
                val source = { vtr(R.string.validation_import_sip008_server, index.toString()) }
                val out = o as? JsonObject ?: JsonObject()
                if (out.isEmpty()) {
                    report(source, false, listOf(parserWarning(vtr(R.string.validation_import_empty_server))))
                    continue
                }
                val shadowsocks = Shadowsocks()
                val issues = ArrayList<Issue>()
                val parsed = guarded(issues) { shadowsocks.parseFromSip008(out) }
                accept(shadowsocks, parsed, issues, source)
            }
        }

        /** Parser::clash (SubscriptionParser.cpp): one entry at a time; an unreadable entry is reported, the rest still import. */
        private fun clash(text: String) {
            try {
                val doc = ClashYaml.document(text)
                val proxies = doc.proxies
                val providers = if (doc.mapping) doc.proxyProviders else null
                val providerIssues = ArrayList<Issue>()
                val linked = ArrayList<LinkedSubscription>()
                for (provider in providers.orEmpty()) {
                    val url = provider.url.trim()
                    val scheme = LinkParser.parse(url).scheme
                    if (scheme == "http" || scheme == "https") {
                        providerIssues.add(parserWarning(vtr(R.string.validation_import_clash_provider_linked, provider.name, url)))
                        linked.add(LinkedSubscription(provider.name, url))
                    } else {
                        providerIssues.add(parserWarning(vtr(R.string.validation_import_clash_provider_unread, provider.name)))
                    }
                }
                if (proxies.isNullOrEmpty()) {
                    val message = if (providers != null) vtr(R.string.validation_import_clash_providers)
                    else vtr(R.string.validation_import_clash_no_proxies)
                    providerIssues.add(0, parserError(message))
                    reportDocument("", providerIssues, linked)
                    return
                }
                if (providerIssues.isNotEmpty()) reportDocument("", providerIssues, linked)
                for ((i, node) in proxies.withIndex()) {
                    val index = i + 1
                    try {
                        clashProxy(node, index)
                    } catch (e: Exception) {
                        val reason = e.message?.takeIf { it.isNotBlank() }?.let { vtr(R.string.validation_import_clash_unreadable_reason, it) }
                            ?: vtr(R.string.validation_import_clash_unreadable)
                        report({ clashSource(ClashProxy.proxyName(node), index) }, false, listOf(parserError(reason)))
                    }
                }
            } catch (e: Exception) {
                val reason = e.message?.takeIf { it.isNotBlank() }?.let { vtr(R.string.validation_import_clash_doc_reason, it) }
                    ?: vtr(R.string.validation_import_clash_doc)
                reportDocument("", listOf(parserError(reason)))
            }
        }

        /** Parser::clashProxy: the scope covers the whole read of the entry, as the desktop's struct decode does. */
        private fun clashProxy(node: JsonObject, index: Int) {
            var outbound: Outbound? = null
            var name = ""
            var unsupported = ""
            var infra = false
            var parsed = false
            val issues = ArrayList<Issue>()
            val scope = ParseDiag.Scope()
            try {
                val proxy = ClashProxy(node)
                name = proxy.string("name")
                val profileType = OutboundFactory.typeForClash(proxy.type)
                if (profileType == null) {
                    infra = proxy.type in CLASH_INFRA_TYPES
                    unsupported = proxy.string("type")
                } else {
                    val created = OutboundFactory.newByType(profileType)
                    parsed = created.parseFromClash(node)
                    val dialer = proxy.string("dialer-proxy").trim()
                    if (dialer.isNotEmpty()) ParseDiag.warn("dialer-proxy", vtr(R.string.validation_import_clash_dialer_proxy, dialer))
                    // #63 (Android only): what the entry asked for that its parse dropped without a trace.
                    if (parsed) CoreSupport.clashProblem(proxy, created)?.let { issues.add(parserError(it)) }
                    outbound = created
                }
            } finally {
                issues.addAll(0, scope.take())
                scope.close()
            }
            val source = { clashSource(name, index) }
            if (outbound == null) {
                if (infra) return
                issues.add(
                    parserWarning(
                        if (unsupported.isEmpty()) vtr(R.string.validation_import_missing_type)
                        else vtr(R.string.validation_import_clash_unsupported, unsupported)
                    )
                )
                report(source, false, issues)
                return
            }
            accept(outbound, parsed, issues, source)
        }

        /** Parser::wireguardFile (SubscriptionParser.cpp). */
        private fun wireguardFile(text: String, overrideName: String) {
            val wireguard = WireGuard()
            val issues = ArrayList<Issue>()
            val parsed = guarded(issues) { wireguard.parseFromLink(text) }
            if (parsed) {
                val names = extractWireGuardNames(text)
                setNameIfEmpty(wireguard, overrideName, names.explicitName, names.peerComment)
            } else if (!Validation.hasError(issues)) {
                if (wireguard.private_key.isBlank()) {
                    issues.add(parserError(vtr(R.string.validation_import_wg_no_private_key), "PrivateKey"))
                }
                if (wireguard.peer.public_key.isBlank()) {
                    issues.add(parserError(vtr(R.string.validation_import_wg_no_public_key), "PublicKey"))
                }
            }
            accept(wireguard, parsed, issues) {
                namedFileSource(vtr(R.string.validation_import_kind_wireguard), if (parsed) wireguard.name else overrideName)
            }
        }

        /**
         * Parser::link (SubscriptionParser.cpp): comments and short lines are skipped, json:// and throne://add/ carry
         * JSON, everything else follows the scheme table. [overrideName] only reaches a link of a wireguard scheme.
         */
        private fun link(line: String, depth: Int, overrideName: String) {
            try {
                linkBody(line, depth, overrideName)
            } catch (e: Exception) {
                report({ linkSource(line, null) }, false, listOf(parserError(unreadable(e))))
            }
        }

        private fun linkBody(line: String, depth: Int, overrideName: String) {
            if (line.startsWith("//") || line.startsWith("#") || line.length < 2) return
            if (line.startsWith("json://")) {
                jsonLink(line, false)
                return
            }
            if (line.startsWith("throne://add/", ignoreCase = true)) {
                jsonLink(line, true)
                return
            }
            if (line.startsWith("vpn://", ignoreCase = true)) {
                vpnLink(line, depth)
                return
            }
            val profileType = OutboundFactory.typeForScheme(line)
            if (profileType == null) {
                if (isRoutingLink(line)) return
                val wrapped = unwrapSubscriptionLink(line)
                if (!wrapped.none) {
                    val message = wrapped.refusal.ifEmpty { vtr(R.string.validation_import_wrapped_link) }
                    val linked = if (wrapped.url.isNotEmpty()) listOf(LinkedSubscription(wrapped.name, wrapped.url)) else emptyList()
                    reportDocument(linkSource(line, null), listOf(parserWarning(message)), linked)
                    return
                }
                val written = linkScheme(line)
                if (written.isNotEmpty()) {
                    val lower = written.lowercase()
                    val known = lower == "json" || OutboundFactory.typeForScheme("$lower://") != null
                    val message = if (known) vtr(R.string.validation_import_link_lowercase, lower, written)
                    else vtr(R.string.validation_import_link_unsupported, written)
                    report({ linkSource(line, null) }, false, listOf(parserWarning(message)))
                }
                return
            }
            val outbound = OutboundFactory.newByType(profileType)
            // Go splits the user-info at the last '@', LinkParser at the first.
            val issues = ArrayList<Issue>()
            val parsed = ParseDiag.scoped(issues) { outbound.parseFromLink(LinkParser.escapeUserInfoAts(line)) }
            if (parsed && profileType == "wireguard") setNameIfEmpty(outbound, overrideName)
            accept(outbound, parsed, issues) { linkSource(line, outbound) }
        }

        /** Parser::jsonLink (SubscriptionParser.cpp): `throne://add/<base64 of ExportToJson>` or `json://#<base64url>`. */
        private fun jsonLink(str: String, throneAdd: Boolean) {
            var type = ""
            var name = ""
            val source = {
                val label = StringBuilder(if (throneAdd) "throne://add/" else "json://").append(type)
                val shown = elide(name)
                if (shown.isNotEmpty()) label.append(" #").append(shown)
                label.toString()
            }
            fun damaged(message: String) = report(source, false, listOf(parserError(message)))

            val url = LinkParser.parse(str)
            if (!url.isValid) {
                damaged(vtr(R.string.validation_import_link_damaged_url))
                return
            }
            var dataBytes = if (throneAdd) Base64Strict.decode(url.path.drop(1)) else Base64Strict.decode(url.fragment ?: "", urlSafe = true)
            // ExportJsonLink emits the url-safe alphabet, which the standard decoder rejects whenever '-' or '_' occurs
            if ((dataBytes == null || dataBytes.isEmpty()) && throneAdd) dataBytes = Base64Strict.decode(url.path.drop(1), urlSafe = true)
            if (dataBytes == null || dataBytes.isEmpty()) {
                damaged(vtr(R.string.validation_import_link_damaged_base64))
                return
            }
            val data = JsonInput.parseObject(dataBytes)
            if (data.isEmpty()) {
                damaged(vtr(R.string.validation_import_link_damaged_object))
                return
            }
            name = data.string("tag")
            if (data.contains("protocol")) {
                damaged(vtr(R.string.validation_import_unsupported_core_discarded))
                return
            }
            type = data.string("type")
            val refusal = OutboundFactory.refusedForeignType(type)
            if (refusal.isNotEmpty()) {
                damaged(refusal)
                return
            }
            val outbound = OutboundFactory.newByType(type)
            if (outbound.invalid) {
                damaged(if (type.isEmpty()) vtr(R.string.validation_import_missing_type) else vtr(R.string.validation_import_unsupported_type, type))
                return
            }
            val issues = ArrayList<Issue>()
            val parsed = ParseDiag.scoped(issues) { outbound.parseFromJson(data) }
            accept(outbound, parsed, issues, source)
        }

        /**
         * Parser::vpnLink (SubscriptionParser.cpp), the AmneziaVPN share link: base64 (standard, then url-safe),
         * optionally Qt-compressed, holding either the `containers` JSON (each protocol's `last_config` carries a
         * config document) or a config document itself. The #fragment, else the export's `description` or `name`,
         * becomes the name of the WireGuard profiles inside.
         */
        private fun vpnLink(line: String, depth: Int) {
            var raw = line.substring(6)
            var fragmentName = ""
            val fragment = raw.indexOf('#')
            if (fragment != -1) {
                fragmentName = LinkCodec.decodeFully(raw.substring(fragment + 1)).trim()
                raw = raw.substring(0, fragment)
            }
            val source = { namedFileSource("vpn://", fragmentName) }
            raw = LinkCodec.decodeFully(raw)
            val decoded = Base64Strict.decode(raw)?.takeIf { it.isNotEmpty() }
                ?: Base64Strict.decode(raw, urlSafe = true)?.takeIf { it.isNotEmpty() }
            if (decoded == null) {
                report(source, false, listOf(parserError(vtr(R.string.validation_import_vpn_undecodable))))
                return
            }
            val data = uncompressVpnPayload(decoded) ?: decoded

            val text = String(data, Charsets.UTF_8)
            val trimmed = Scan.trim(text)
            var doc: JsonObject? = null
            // A JSON payload is the export itself, so a broken one reports why instead of being read as a config.
            if (trimmed.startsWith("{")) {
                val parsed = JsonInput.parse(Scan.trim(data))
                if (parsed.value == null) {
                    report(source, false, listOf(parserError(jsonSyntaxMessage(trimmed, parsed))))
                    return
                }
                doc = parsed.value as JsonObject
            }
            val before = produced.size
            val reportedBefore = reports.size
            if (doc != null && doc.contains("containers")) {
                var jsonName = doc.string("description").trim()
                if (jsonName.isEmpty()) jsonName = doc.string("name").trim()
                val targetName = fragmentName.ifEmpty { jsonName }

                val entries = ArrayList<VpnConfigEntry>()
                var wgCount = 0

                for (container in doc.array("containers")) {
                    val containerObj = container as? JsonObject ?: continue
                    val containerType = containerObj.string("container").trim()

                    for (key in containerObj.sortedKeys()) {
                        val protoObj = containerObj[key] as? JsonObject ?: continue
                        var conf = ""
                        var settings = JsonObject()
                        when (val lastConfig = protoObj["last_config"]) {
                            is String -> {
                                settings = JsonInput.parseObject(lastConfig)
                                conf = if (settings.contains("config")) settings.string("config") else lastConfig
                            }

                            is JsonObject -> {
                                settings = lastConfig
                                conf = settings.string("config")
                            }
                        }
                        if (conf.isEmpty()) continue

                        val isWireGuard = hasWireGuardSections(conf)
                        if (isWireGuard) {
                            conf = withLastConfigMtu(conf, settings["mtu"])
                            wgCount++
                        }
                        entries.add(VpnConfigEntry(conf, containerType, isWireGuard))
                    }
                }

                for (e in entries) {
                    // Several WireGuard confs in one export would share a single name, so each is tagged with its container type.
                    var name = targetName
                    if (e.isWireGuard && wgCount > 1 && name.isNotEmpty() && e.containerType.isNotEmpty()) {
                        name += " (" + e.containerType + ")"
                    }
                    document(e.conf, allowBase64 = false, needParse = true, depth = depth + 1, overrideName = name)
                }
            } else {
                document(text, allowBase64 = false, needParse = true, depth = depth + 1, overrideName = fragmentName)
            }
            // Inner items that failed already said why.
            if (produced.size == before && reports.size == reportedBefore) {
                report(source, false, listOf(parserError(vtr(R.string.validation_import_vpn_empty))))
            }
        }

        /**
         * uncompressVpnPayload (SubscriptionParser.cpp): qUncompress data (4-byte big-endian size, then a zlib
         * stream) after validating the header; null when it is not such data.
         */
        private fun uncompressVpnPayload(data: ByteArray): ByteArray? {
            if (data.size < 6) return null
            val expected = ((data[0].toLong() and 0xFF) shl 24) or ((data[1].toLong() and 0xFF) shl 16) or
                ((data[2].toLong() and 0xFF) shl 8) or (data[3].toLong() and 0xFF)
            val cmf = data[4].toInt() and 0xFF
            val flg = data[5].toInt() and 0xFF
            if (expected == 0L || expected > MAX_VPN_PAYLOAD || (cmf and 0x0F) != 8 || ((cmf shl 8) or flg) % 31 != 0) {
                return null
            }
            val inflater = Inflater()
            return try {
                inflater.setInput(data, 4, data.size - 4)
                val out = ByteArrayOutputStream(minOf(expected, 1L shl 20).toInt())
                val buffer = ByteArray(64 * 1024)
                while (!inflater.finished()) {
                    val n = inflater.inflate(buffer)
                    if (n == 0 && !inflater.finished()) return null
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_VPN_PAYLOAD) return null
                }
                out.toByteArray()
            } catch (e: Exception) {
                null
            } finally {
                inflater.end()
            }
        }

    }

    // PCRE2's ASCII \s and \b spelled out: Android's ICU engine reads them as Unicode.

    /** hasWireGuardSections (SubscriptionParser.cpp): shared by document and vpnLink so both agree on what a WireGuard conf is. */
    private fun hasWireGuardSections(text: String): Boolean {
        var iface = false
        var peer = false
        var at = text.indexOf('[')
        while (at >= 0 && !(iface && peer)) {
            iface = iface || Scan.startsWithNoCase(text, at, "[interface]")
            peer = peer || Scan.startsWithNoCase(text, at, "[peer]")
            at = text.indexOf('[', at + 1)
        }
        return iface && peer
    }

    /**
     * withLastConfigMtu (SubscriptionParser.cpp): AmneziaVPN keeps the MTU in last_config's `mtu` (a string in its
     * exports), not in the INI it carries; the INI gets it as `MTU = <mtu>` after [Interface] unless it has one.
     */
    private fun withLastConfigMtu(conf: String, mtuValue: Any?): String {
        val mtu = if (mtuValue is String) QtStrings.toInt(mtuValue) else JsonValues.toInt(mtuValue)
        if (mtu <= 0) return conf
        val lines = conf.split('\n').toMutableList()
        var interfaceLine = -1
        for ((i, raw) in lines.withIndex()) {
            val comment = raw.indexOf('#')
            val line = QtStrings.trimmed(if (comment < 0) raw else raw.substring(0, comment))
            if (interfaceLine < 0 && line.equals("[Interface]", ignoreCase = true)) interfaceLine = i
            val eq = line.indexOf('=')
            if (eq > 0 && QtStrings.trimmed(line.substring(0, eq)).equals("MTU", ignoreCase = true)) return conf
        }
        if (interfaceLine < 0) return conf
        lines.add(interfaceLine + 1, "MTU = $mtu")
        return lines.joinToString("\n")
    }

    // PCRE2's \s and \w spelled out: Unicode-wide where the desktop sets UseUnicodePropertiesOption, ASCII elsewhere.
    // java.util.regex (ASCII by default) and Android's ICU engine (Unicode) would each get one of them wrong.
    private val WG_NAME_SEPARATOR = Regex("""[\p{Z}\t\n\u000B\f\r\u0085_\-.:]+""")
    private val WG_COMMENT_MARKERS = Regex("""^[#;\p{Z}\t\n\u000B\f\r\u0085]+""")
    private val WG_DIRECTIVE = Regex("""^[A-Za-z0-9_]+[ \t\n\u000B\f\r]*=""")
    private val WG_EXPLICIT_NAME = Regex("""^(?:name|remarks?)[ \t\n\u000B\f\r]*[:=][ \t\n\u000B\f\r]*(.+)$""", RegexOption.IGNORE_CASE)
    private val WG_GENERIC_WORDS = setOf("peer", "server", "wireguard", "configuration", "config", "interface", "client", "wg")

    /**
     * looksLikeName (SubscriptionParser.cpp:108-121): filters dividers and boilerplate headers ("# WireGuard
     * configuration", "# Peer 1") so only a real node name can become a profile name.
     */
    private fun looksLikeName(comment: String): Boolean {
        // QChar::isLetterOrNumber covers every L* and N* category; Char.isLetterOrDigit stops at Nd
        if (comment.none { it.category.code[0] in "LN" }) return false
        for (word in comment.lowercase().split(WG_NAME_SEPARATOR)) {
            val w = word.trimEnd { it.isDigit() }
            if (w.isEmpty()) continue
            if (w !in WG_GENERIC_WORDS) return true
        }
        return false
    }

    /** WireGuardNames (SubscriptionParser.cpp:123-126). */
    private class WireGuardNames {
        var explicitName = ""
        var peerComment = ""
    }

    /**
     * extractWireGuardNames (SubscriptionParser.cpp:128-163): an explicit `name`/`remark(s)` comment, and the comment
     * directly above the last `[Peer]`. Any blank or config line in between drops that comment, so `[Interface]`
     * comments cannot leak in.
     */
    private fun extractWireGuardNames(text: String): WireGuardNames {
        val out = WireGuardNames()
        var lastComment = ""

        Scan.forEachLine(text) { raw ->
            val line = Scan.trim(raw)
            val isComment = line.isNotEmpty() && (line[0] == '#' || line[0] == ';')
            if (!isComment) {
                // Assigned on every [Peer]: the name comes from the last peer, the one WireGuard.parseFromLink keeps.
                if (line.startsWith("[peer]", ignoreCase = true)) out.peerComment = lastComment
                lastComment = ""
                return@forEachLine true
            }

            val comment = WG_COMMENT_MARKERS.replace(line, "").trim()

            if (out.explicitName.isEmpty()) {
                WG_EXPLICIT_NAME.find(comment)?.let { out.explicitName = it.groupValues[1].trim() }
            }

            // Commented-out options such as "# DNS = 1.1.1.1" are not names.
            lastComment = if (!WG_DIRECTIVE.containsMatchIn(comment) && looksLikeName(comment)) comment else ""
            true
        }

        return out
    }

    /**
     * setNameIfEmpty (SubscriptionParser.cpp:165-175): candidates in priority order; a name the link parse already
     * read from a #fragment is never overwritten.
     */
    private fun setNameIfEmpty(outbound: Outbound, vararg candidates: String) {
        if (outbound.name.trim().isNotEmpty()) return
        for (c in candidates) {
            val t = c.trim()
            if (t.isNotEmpty()) {
                outbound.name = t
                return
            }
        }
    }

    /** ConfigEntry of Parser::vpnLink (SubscriptionParser.cpp:669-673): one config document of a `containers` export. */
    private class VpnConfigEntry(val conf: String, val containerType: String, val isWireGuard: Boolean)

    /** Subscription::scan (include/configs/sub/SubscriptionScan.hpp) on strings. */
    internal object Scan {
        private fun isSpace(c: Char): Boolean =
            c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000B' || c == '\u000C'

        private fun isBase64Char(c: Char): Boolean =
            c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '+' || c == '/' || c == '='

        private fun isUrlSafeBase64Char(c: Char): Boolean =
            c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_' || c == '='

        /** scan::trim: ASCII whitespace and NBSP on both ends, a BOM at the front. */
        fun trim(s: String): String {
            var start = 0
            var end = s.length
            while (start < end) {
                val c = s[start]
                if (isSpace(c) || c == '\u00A0' || c == '\uFEFF') start++ else break
            }
            while (end > start) {
                val c = s[end - 1]
                if (isSpace(c) || c == '\u00A0') end-- else break
            }
            return s.substring(start, end)
        }

        /** scan::trim on raw bytes, which may hold malformed UTF-8 that a String would replace. */
        fun trim(b: ByteArray): ByteArray {
            fun space(i: Int) = isSpace((b[i].toInt() and 0xFF).toChar())
            fun nbsp(i: Int) = b[i] == 0xC2.toByte() && b[i + 1] == 0xA0.toByte()
            var start = 0
            var end = b.size
            while (true) {
                start += when {
                    start < end && space(start) -> 1
                    end - start >= 2 && nbsp(start) -> 2
                    end - start >= 3 && b[start] == 0xEF.toByte() && b[start + 1] == 0xBB.toByte() && b[start + 2] == 0xBF.toByte() -> 3
                    else -> break
                }
            }
            while (true) {
                end -= when {
                    end > start && space(end - 1) -> 1
                    end - start >= 2 && nbsp(end - 2) -> 2
                    else -> break
                }
            }
            return b.copyOfRange(start, end)
        }

        /** scan::startsWithNoCase at [offset]: only ASCII letters fold, unlike Kotlin's ignoreCase. */
        fun startsWithNoCase(s: String, offset: Int, lowerPrefix: String): Boolean {
            if (s.length - offset < lowerPrefix.length) return false
            for (i in lowerPrefix.indices) {
                var c = s[offset + i]
                if (c in 'A'..'Z') c += 'a' - 'A'
                if (c != lowerPrefix[i]) return false
            }
            return true
        }

        /** scan::matchingClose: the index of the bracket closing the one at [open], honouring JSON string escapes; -1 when unbalanced. */
        fun matchingClose(s: String, open: Int): Int {
            var depth = 0
            var inString = false
            var escaped = false
            var i = open
            while (i < s.length) {
                val c = s[i]
                if (inString) {
                    when {
                        escaped -> escaped = false
                        c == '\\' -> escaped = true
                        c == '"' -> inString = false
                    }
                } else if (c == '"') {
                    inString = true
                } else if (c == '{' || c == '[') {
                    depth++
                } else if (c == '}' || c == ']') {
                    if (--depth == 0) return i
                }
                i++
            }
            return -1
        }

        /**
         * scan::stripJsonComments: `//` and `/* */` comments outside JSON strings, as sing-box skips them. Each
         * code point of a comment becomes one space and line breaks stay, so both apps give the same text and lines.
         */
        fun stripJsonComments(s: String): String {
            if (s.indexOf('/') < 0) return s
            val out = StringBuilder(s.length)
            var inString = false
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (inString) {
                    out.append(c)
                    if (c == '\\' && i + 1 < s.length) out.append(s[++i]) else if (c == '"') inString = false
                    i++
                    continue
                }
                if (c == '/' && i + 1 < s.length && (s[i + 1] == '/' || s[i + 1] == '*')) {
                    val block = s[i + 1] == '*'
                    val found = if (block) s.indexOf("*/", i + 2) else s.indexOf('\n', i + 2)
                    val end = if (found < 0) s.length else if (block) found + 2 else found
                    for (j in i until end) {
                        val ch = s[j]
                        if (ch == '\n' || ch == '\r') out.append(ch)
                        else if (!(Character.isLowSurrogate(ch) && j > i && Character.isHighSurrogate(s[j - 1]))) out.append(' ')
                    }
                    i = end
                    continue
                }
                if (c == '"') inString = true
                out.append(c)
                i++
            }
            return out.toString()
        }

        /** scan::forEachLine: the segments of QString::split('\n'); [fn] returns false to stop. */
        fun forEachLine(s: String, fn: (String) -> Boolean) {
            var idx = 0
            while (true) {
                val nl = s.indexOf('\n', idx)
                if (nl < 0) {
                    fn(s.substring(idx))
                    return
                }
                if (!fn(s.substring(idx, nl))) return
                idx = nl + 1
            }
        }

        /** scan::forEachItem: one item per line, except that a line opening a bracket yields the whole balanced block. */
        fun forEachItem(s: String, fn: (String) -> Unit) {
            val n = s.length
            var idx = 0
            while (idx < n) {
                if (s[idx] == '\n') {
                    idx++
                    continue
                }
                if (s[idx] == '{' || s[idx] == '[') {
                    val end = matchingClose(s, idx)
                    if (end >= 0) {
                        fn(s.substring(idx, end + 1))
                        idx = end + 1
                        continue
                    }
                }
                var nl = s.indexOf('\n', idx)
                if (nl < 0) nl = n
                fn(s.substring(idx, nl))
                idx = nl + 1
            }
        }

        fun looksLikeBase64(s: String): Boolean = s.isNotEmpty() && s.all { isBase64Char(it) }

        /** The url-safe alphabet, which only counts when a `-` or `_` proves it is not standard base64. */
        fun looksLikeUrlSafeBase64(s: String): Boolean =
            s.isNotEmpty() && s.all { isUrlSafeBase64Char(it) } && s.any { it == '-' || it == '_' }

        /** scan::looksLikeWrappedBase64: one blob wrapped at a fixed column, as `base64` and MIME emit it. */
        fun looksLikeWrappedBase64(s: String): Boolean {
            var width = 0
            var lines = 0
            var sawShort = false
            var ok = true
            forEachLine(s) { raw ->
                var line = raw
                while (line.isNotEmpty() && isSpace(line[line.length - 1])) line = line.substring(0, line.length - 1)
                if (line.isEmpty()) return@forEachLine true
                if (!line.all { isBase64Char(it) }) {
                    ok = false
                    return@forEachLine false
                }
                lines++
                if (width == 0) {
                    width = line.length
                    return@forEachLine true
                }
                if (line.length > width || sawShort) {
                    ok = false
                    return@forEachLine false
                }
                if (line.length < width) sawShort = true
                true
            }
            return ok && lines >= 2 && width % 4 == 0
        }

        /** scan::decodeBase64 (AbortOnBase64DecodingErrors): null when invalid or empty. */
        fun decodeBase64(s: String): String? = Base64Strict.decode(s)?.takeIf { it.isNotEmpty() }?.let { String(it, Charsets.UTF_8) }

        fun decodeBase64UrlSafe(s: String): String? =
            Base64Strict.decode(s, urlSafe = true)?.takeIf { it.isNotEmpty() }?.let { String(it, Charsets.UTF_8) }

        /** QByteArray::fromBase64 without abort: characters outside the alphabet (line breaks, padding) are skipped. */
        fun decodeBase64Lenient(s: String): String? {
            val filtered = s.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' }
            return decodeBase64(filtered)
        }
    }
}
