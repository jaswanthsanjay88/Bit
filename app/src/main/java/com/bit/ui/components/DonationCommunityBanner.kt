package com.bit.ui.components

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bit.R
import com.bit.global.Standards
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.Glass
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.Motion
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object UpiDonation {
    const val UPI_ID = "jaswanthsanjay@ybl"
    const val BUY_ME_A_COFFEE_URL = "https://buymeacoffee.com/jaswanthsanjay"
    const val DISCORD_URL = "https://discord.gg/xpyVUwErUy"
    const val WEBSITE_URL = "https://bit.jaswanthsanjay.me"

    suspend fun saveQrToGallery(context: Context): Uri = withContext(Dispatchers.IO) {
        val name = "BIT-UPI-${System.currentTimeMillis()}.png"
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/BIT")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
            try {
                checkNotNull(resolver.openOutputStream(uri)).use { output ->
                    context.resources.openRawResource(R.drawable.donate_upi_qr).use { it.copyTo(output) }
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                check(resolver.update(uri, values, null, null) > 0)
                uri
            } catch (error: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw error
            }
        } else {
            check(ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED)
            @Suppress("DEPRECATION")
            val directory = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "BIT")
            check(directory.isDirectory || directory.mkdirs())
            val file = File.createTempFile("BIT-UPI-", ".png", directory)
            try {
                file.outputStream().use { output ->
                    context.resources.openRawResource(R.drawable.donate_upi_qr).use { it.copyTo(output) }
                }
                withTimeoutOrNull(30_000) {
                    suspendCancellableCoroutine<Uri> { continuation ->
                        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png")) { _, uri ->
                            if (continuation.isActive) {
                                if (uri != null) continuation.resume(uri)
                                else continuation.resumeWithException(IllegalStateException("Gallery could not index QR image"))
                            } else if (uri != null) {
                                runCatching { context.contentResolver.delete(uri, null, null) }
                            }
                        }
                    }
                } ?: error("Gallery indexing timed out")
            } catch (error: Exception) {
                file.delete()
                throw error
            }
        }
    }
}

/**
 * Community & Donation Banner inspired by AndroidHarness.
 * Completely inline with NO disruptive modal popups.
 */
@Composable
fun DonationCommunityCard(
    modifier: Modifier = Modifier,
    dismissable: Boolean = true,
    onDismiss: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val haptics = LocalBitHaptics.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    var showQr by rememberSaveable { mutableStateOf(false) }
    var isSavingQr by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scope.launch {
                isSavingQr = true
                try {
                    UpiDonation.saveQrToGallery(context)
                    Toast.makeText(context, "UPI QR saved to Gallery (Pictures/BIT)", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(context, "Failed to save QR code", Toast.LENGTH_SHORT).show()
                } finally {
                    isSavingQr = false
                }
            }
        } else {
            Toast.makeText(context, "Storage permission required to save QR", Toast.LENGTH_SHORT).show()
        }
    }

    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = Motion.content()),
        backgroundColor = Glass.Surface,
        borderColor = Glass.BorderSubtle,
        cornerRadius = Standards.CardCornerRadius,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header notice
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "We’re short on funds to keep BIT development going. Your support helps us keep building.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (dismissable && onDismiss != null) {
                    IconButton(
                        onClick = {
                            haptics.selection()
                            onDismiss()
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.X,
                            contentDescription = "Dismiss notice",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            GlassDivider()

            // 1. Buy Me a Coffee Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) {
                        haptics.selection()
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UpiDonation.BUY_ME_A_COFFEE_URL)))
                        } catch (_: Exception) {
                            Toast.makeText(context, "Unable to open browser", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFFFDD00))
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_buy_me_a_coffee),
                        contentDescription = "Buy Me a Coffee",
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Donate",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Glass.TextPrimary
                    )
                    Text(
                        text = "Help us keep building",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = TnIcons.ExternalLink,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
            }

            GlassDivider()

            // 2. Join Discord Community Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) {
                        haptics.selection()
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UpiDonation.DISCORD_URL)))
                        } catch (_: Exception) {
                            Toast.makeText(context, "Unable to open browser", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF5865F2))
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_discord),
                        contentDescription = "Discord Community",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Join our Discord community",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Glass.TextPrimary
                    )
                    Text(
                        text = "Get help, share feedback, and meet other users",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = TnIcons.ExternalLink,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
            }

            GlassDivider()

            // 3. UPI Donation Row (Inline, No Popup)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(scheme.surfaceContainerHighest)
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_upi),
                            contentDescription = "UPI",
                            modifier = Modifier.size(width = 18.dp, height = 24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "UPI Donation",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Glass.TextPrimary
                        )
                        Text(
                            text = UpiDonation.UPI_ID,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    // Copy button
                    IconButton(
                        onClick = {
                            haptics.selection()
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("UPI ID", UpiDonation.UPI_ID))
                            Toast.makeText(context, "UPI ID copied: ${UpiDonation.UPI_ID}", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.Copy,
                            contentDescription = "Copy UPI ID",
                            tint = scheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    // Toggle QR button
                    FilledTonalButton(
                        onClick = {
                            haptics.selection()
                            showQr = !showQr
                        },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(
                            text = if (showQr) "Hide QR" else "Show QR",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                // Expandable Inline QR section (No Dialog / Popup)
                AnimatedVisibility(
                    visible = showQr,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(max = 200.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .padding(12.dp)
                        ) {
                            Image(
                                painter = painterResource(R.drawable.donate_upi_qr),
                                contentDescription = "UPI QR Code",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f),
                                contentScale = ContentScale.Fit
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                haptics.selection()
                                if (Build.VERSION.SDK_INT < 29 && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                                    permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                } else {
                                    scope.launch {
                                        isSavingQr = true
                                        try {
                                            UpiDonation.saveQrToGallery(context)
                                            Toast.makeText(context, "UPI QR saved to Gallery", Toast.LENGTH_SHORT).show()
                                        } catch (_: Exception) {
                                            Toast.makeText(context, "Could not save QR image", Toast.LENGTH_SHORT).show()
                                        } finally {
                                            isSavingQr = false
                                        }
                                    }
                                }
                            },
                            enabled = !isSavingQr,
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.Download,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isSavingQr) "Saving..." else "Save QR to Gallery",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }
    }
}
