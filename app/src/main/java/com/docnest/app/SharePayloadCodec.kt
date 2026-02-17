package com.docnest.app

object SharePayloadCodec {
    fun encode(json: String): String {
        return android.util.Base64.encodeToString(
            json.toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP
        )
    }

    fun decode(encoded: String): String? {
        return try {
            val bytes = android.util.Base64.decode(
                encoded,
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP
            )
            String(bytes, Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
