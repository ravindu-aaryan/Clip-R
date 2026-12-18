package com.clipvault.domain

object Masking {
    fun preview(content: String, type: ClipType, masked: Boolean): String {
        if (!masked) {
            return content.take(200).replace("\r\n", "\n").replace("\r", "\n").replace("\n", " \u23CE ")
        }
        return if (type == ClipType.OTP) {
            "\u2022\u2022\u2022\u2022\u2022\u2022"
        } else {
            content.take(2) + "\u2022".repeat(6) + " (${content.length} chars)"
        }
    }
}
