package com.clipvault.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.ui.graphics.vector.ImageVector
import com.clipvault.R
import com.clipvault.domain.ClipType

fun clipTypeIcon(type: ClipType): ImageVector = when (type) {
    ClipType.TEXT -> Icons.Filled.Create
    ClipType.URL -> Icons.AutoMirrored.Filled.ExitToApp
    ClipType.EMAIL -> Icons.Filled.Email
    ClipType.PHONE -> Icons.Filled.Phone
    ClipType.OTP -> Icons.Filled.Lock
}

fun clipTypeLabelRes(type: ClipType): Int = when (type) {
    ClipType.TEXT -> R.string.type_text
    ClipType.URL -> R.string.type_url
    ClipType.EMAIL -> R.string.type_email
    ClipType.PHONE -> R.string.type_phone
    ClipType.OTP -> R.string.type_otp
}
