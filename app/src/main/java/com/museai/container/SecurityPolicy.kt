package com.museai.container

import android.net.Uri

/**
 * Exact-origin security policy for Warkop Muse WebViews (1.7.1).
 *
 * A page is trusted only when it is HTTPS on host `muse.ai` or a true
 * subdomain of it (`*.muse.ai`). Substring lookalikes such as
 * `muse.ai.evil.example`, `fakemuse.ai`, userinfo tricks
 * (`https://muse.ai@evil.example/`), non-standard ports, and
 * `muse.ai` appearing in a path/query are all rejected.
 *
 * UI/group code should reuse [isTrustedMuseUrl] instead of substring
 * checks so every layer applies the same rule.
 */
object MuseSecurityPolicy {

    const val MUSE_HOST = "muse.ai"
    const val MUSE_HOME_URL = "https://muse.ai/"

    /** Origin rules for AndroidX WebKit bridge / document-start scripts. */
    val TRUSTED_ORIGIN_RULES: Set<String> = setOf(
        "https://muse.ai",
        "https://*.muse.ai"
    )

    /**
     * Exact hosts where a Muse login may legitimately continue inside the
     * WebView. These pages never receive the JS bridge, observer injection,
     * camera/mic permission, file chooser, or downloads; they are only
     * allowed to render so OAuth redirects are not broken. Any other
     * non-Muse HTTPS navigation from a user gesture opens externally.
     */
    val KNOWN_AUTH_HOSTS: Set<String> = setOf(
        "accounts.google.com",
        "appleid.apple.com",
        "www.facebook.com",
        "m.facebook.com",
        "login.microsoftonline.com",
        "login.live.com",
        "github.com"
    )

    /** Extensions that must never be written to Downloads from a web page. */
    val DANGEROUS_EXTENSIONS: Set<String> = setOf(
        "apk", "aab", "xapk", "apks",
        "exe", "msi", "bat", "cmd", "com", "scr", "pif", "cpl", "hta",
        "sh", "bash", "zsh", "fish", "run", "bin", "elf",
        "js", "mjs", "cjs", "html", "htm", "xhtml", "shtml",
        "jar", "war", "ear", "class",
        "dll", "so", "dylib", "sys", "drv", "ocx",
        "ps1", "psm1", "vbs", "vbe", "jse", "wsf", "wsh", "scf", "lnk", "reg",
        "deb", "rpm", "dmg", "pkg", "appimage", "snap", "flatpak",
        "gadget", "ins", "isp", "jnlp", "lib", "mde", "msc", "msp", "mst",
        "nsh", "sfx", "shb", "u3p", "vb", "vxd", "wsc", "xbap"
    )

    /** MIME types that must never be written to Downloads from a web page. */
    val DANGEROUS_MIME_TYPES: Set<String> = setOf(
        "application/vnd.android.package-archive",
        "application/x-msdownload",
        "application/x-msdos-program",
        "application/x-executable",
        "application/x-elf",
        "application/x-sh",
        "application/x-shellscript",
        "application/x-bat",
        "application/x-cmd",
        "text/x-shellscript",
        "application/java-archive",
        "application/x-java-archive",
        "text/html",
        "application/xhtml+xml",
        "text/javascript",
        "application/javascript",
        "application/x-javascript",
        "text/vbscript",
        "application/x-msi",
        "application/x-ms-installer",
        "application/x-apple-diskimage",
        "application/vnd.debian.binary-package",
        "application/x-rpm",
        "application/x-sharedlib",
        "application/x-object"
    )

    fun isMuseHost(rawHost: String?): Boolean {
        val host = rawHost?.trim()?.lowercase()?.trimEnd('.') ?: return false
        if (host.isEmpty() || host.startsWith(".") || host.contains("..")) return false
        if (host.any { it.isWhitespace() || it == '_' || it == '@' || it == ':' }) return false
        return host == MUSE_HOST || host.endsWith(".$MUSE_HOST")
    }

    /**
     * True only for an HTTPS URI on an exact Muse host, with no userinfo
     * and no non-standard port. Use for pages, origins, saved URLs, and
     * bridge/download/upload/permission decisions.
     */
    fun isTrustedMuseUri(uri: Uri?): Boolean {
        if (uri == null) return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (!uri.userInfo.isNullOrEmpty()) return false
        val port = uri.port
        if (port != -1 && port != 443) return false
        return isMuseHost(uri.host)
    }

    fun isTrustedMuseUrl(rawUrl: String?): Boolean {
        val url = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return isTrustedMuseUri(runCatching { Uri.parse(url) }.getOrNull())
    }

    /** True for a known login host over HTTPS with no userinfo tricks. */
    fun isKnownAuthUri(uri: Uri?): Boolean {
        if (uri == null) return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (!uri.userInfo.isNullOrEmpty()) return false
        val port = uri.port
        if (port != -1 && port != 443) return false
        val host = uri.host?.trim()?.lowercase()?.trimEnd('.') ?: return false
        return host in KNOWN_AUTH_HOSTS
    }

    fun normalizedMimeType(rawMimeType: String?): String =
        rawMimeType.orEmpty().substringBefore(';').trim().lowercase()

    fun isDangerousMimeType(rawMimeType: String?): Boolean =
        normalizedMimeType(rawMimeType) in DANGEROUS_MIME_TYPES

    fun extensionOf(fileName: String?): String {
        val name = fileName.orEmpty().trim().substringAfterLast('/').substringAfterLast('\\')
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return ""
        return name.substring(dot + 1).lowercase().filter { it.isLetterOrDigit() }
    }

    fun isDangerousFileName(fileName: String?): Boolean =
        extensionOf(fileName) in DANGEROUS_EXTENSIONS
}
