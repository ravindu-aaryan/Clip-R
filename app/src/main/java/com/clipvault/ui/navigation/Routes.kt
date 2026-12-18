package com.clipvault.ui.navigation

object Routes {
    const val SETUP = "setup"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val BLOCKLIST = "blocklist"

    const val ARG_CLIP_ID = "clipId"
    const val DETAIL_PATTERN = "detail/{$ARG_CLIP_ID}"
    fun detail(id: Long): String = "detail/$id"
}
