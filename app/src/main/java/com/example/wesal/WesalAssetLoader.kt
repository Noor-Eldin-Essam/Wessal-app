package com.example.wesal

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.IOException

/**
 * Zero-dependency offline asset server mapping
 *   https://appassets.androidplatform.net/assets/www/...
 * directly to APK assets (`app/src/main/assets/www/...`).
 *
 * Gives Wesal a real, stable HTTPS origin so LocalStorage, Web Audio, Canvas,
 * and local TTF fonts work 100% offline with zero CORS or file:// quirks.
 */
object WesalAssetLoader {
    const val HOST = "appassets.androidplatform.net"
    const val START_URL = "https://$HOST/assets/www/index.html"
    private const val ASSETS_PREFIX = "/assets/"

    fun intercept(context: Context, uri: Uri): WebResourceResponse? {
        if (!HOST.equals(uri.host, ignoreCase = true)) return null
        val path = uri.path ?: return null
        if (!path.startsWith(ASSETS_PREFIX)) return null

        val assetPath = path.removePrefix(ASSETS_PREFIX)
        if (assetPath.contains("..") || assetPath.isBlank()) return null

        return try {
            val stream = context.assets.open(assetPath)
            val (mime, encoding) = guessMimeType(assetPath)
            WebResourceResponse(
                mime,
                encoding,
                200,
                "OK",
                mapOf(
                    "Access-Control-Allow-Origin" to "https://$HOST",
                    "Cache-Control" to "no-cache"
                ),
                stream
            )
        } catch (_: IOException) {
            null
        }
    }

    private fun guessMimeType(path: String): Pair<String, String?> {
        return when (path.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "text/html" to "UTF-8"
            "css" -> "text/css" to "UTF-8"
            "js", "mjs" -> "application/javascript" to "UTF-8"
            "json" -> "application/json" to "UTF-8"
            "svg" -> "image/svg+xml" to "UTF-8"
            "png" -> "image/png" to null
            "jpg", "jpeg" -> "image/jpeg" to null
            "webp" -> "image/webp" to null
            "ico" -> "image/x-icon" to null
            "ttf" -> "font/ttf" to null
            "woff" -> "font/woff" to null
            "woff2" -> "font/woff2" to null
            else -> "application/octet-stream" to null
        }
    }
}
