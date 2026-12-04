package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest

/**
 * Displays the signed-in Google / Gmail account profile photo inside a crisp circular frame,
 * with an automatic initial or account-icon fallback while loading or offline.
 */
@Composable
fun GoogleProfileAvatar(
    photoUrl: String,
    displayName: String,
    email: String,
    size: Dp = 36.dp,
    borderColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val initial = remember(displayName, email) {
        displayName.trim().firstOrNull()?.uppercaseChar()?.toString()
            ?: email.trim().firstOrNull()?.uppercaseChar()?.toString()
            ?: ""
    }
    val resolvedUrl = remember(photoUrl) { photoUrl.trim() }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.5.dp, borderColor),
        modifier = modifier.size(size),
    ) {
        if (resolvedUrl.isNotBlank()) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(resolvedUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = "Google account profile photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape),
                loading = {
                    AvatarFallbackContent(initial = initial, size = size)
                },
                error = {
                    AvatarFallbackContent(initial = initial, size = size)
                },
            )
        } else {
            AvatarFallbackContent(initial = initial, size = size)
        }
    }
}

@Composable
private fun AvatarFallbackContent(
    initial: String,
    size: Dp,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        if (initial.isNotBlank()) {
            Text(
                text = initial,
                style = if (size >= 42.dp) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.labelLarge
                },
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        } else {
            Icon(
                imageVector = Icons.Filled.AccountCircle,
                contentDescription = "Account avatar",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(size * 0.72f),
            )
        }
    }
}
