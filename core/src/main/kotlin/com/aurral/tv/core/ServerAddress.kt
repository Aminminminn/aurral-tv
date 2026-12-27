package com.aurral.tv.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Turns what someone typed with a remote into server origins to try, best
 * guess first. "192.168.1.20:3001" tries http, then https. "music.example.com"
 * is tried over https only: falling back to http there would send the
 * password unencrypted to whatever answers, so plain http to a public host
 * needs "http://" typed out. A trailing `/api` and slashes
 * are dropped; any other path stays, for a server behind a reverse proxy
 * under a sub-path.
 */
object ServerAddress {
    private val scheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    private val ipv4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    fun candidates(input: String): List<String> {
        val trimmed = input.trim().replace(" ", "")
        if (clean(trimmed.replace(scheme, "")).isEmpty()) return emptyList()
        if (scheme.containsMatchIn(trimmed)) {
            val lower = trimmed.lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return emptyList()
            return listOf(clean(trimmed))
        }
        val cleaned = clean(trimmed)
        val authority = cleaned.substringBefore('/')
        val host = hostOf(authority)
        return if (isLocal(host)) listOf("http://$cleaned", "https://$cleaned") else listOf("https://$cleaned")
    }

    private fun clean(value: String): String {
        var out = value.trimEnd('/')
        if (out.endsWith("/api", ignoreCase = true)) out = out.dropLast(4).trimEnd('/')
        return out
    }

    private fun hostOf(authority: String): String {
        val withoutUser = authority.substringAfterLast('@')
        if (withoutUser.startsWith("[")) return withoutUser.substringBefore(']') + "]"
        return withoutUser.substringBefore(':').lowercase()
    }

    /** Hosts a home network serves, where Aurral usually runs on plain http. */
    fun isLocal(host: String): Boolean {
        if (host == "localhost") return true
        if (host.startsWith("[")) return isLocalIpv6(host)
        if (ipv4.matches(host)) {
            val parts = host.split('.').map { it.toInt() }
            return parts[0] == 10 || parts[0] == 127 ||
                (parts[0] == 192 && parts[1] == 168) ||
                (parts[0] == 172 && parts[1] in 16..31) ||
                (parts[0] == 169 && parts[1] == 254) ||
                (parts[0] == 100 && parts[1] in 64..127) // Tailscale's CGNAT range
        }
        return !host.contains('.') ||
            listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".ts.net").any { host.endsWith(it) }
    }

    /** This device, private (fc00::/7, Tailscale's included) and link-local (fe80::/10) addresses. Any other can be on the internet. */
    private fun isLocalIpv6(host: String): Boolean {
        // OkHttp writes each address one way, and an IPv4 one in IPv6 form as plain IPv4.
        val address = "http://$host".toHttpUrlOrNull()?.host ?: return false
        if (':' !in address) return isLocal(address)
        if (address == "::1") return true
        val first = address.substringBefore(':').toIntOrNull(16) ?: return false
        return first in 0xfc00..0xfdff || first in 0xfe80..0xfebf
    }

    /**
     * [serverUrl], or its https form when a request to it [answered] there: a
     * proxy that sends http on to https. Passwords don't follow redirects, so
     * they have to go to the https address in the first place. A redirect to
     * another host, or to anything but https, changes nothing.
     */
    internal fun afterRedirect(serverUrl: String, answered: HttpUrl): String {
        val asked = serverUrl.toHttpUrlOrNull() ?: return serverUrl
        if (asked.isHttps || !answered.isHttps || asked.host != answered.host) return serverUrl
        return asked.newBuilder().scheme("https").port(answered.port).build().toString().trimEnd('/')
    }
}
