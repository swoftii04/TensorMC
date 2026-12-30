package com.swoft.androidmc.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swoft.androidmc.auth.DeviceCodePrompt
import com.swoft.androidmc.nativebridge.AccountModel
import java.io.File

@Composable
fun AccountsScreen(
    accounts: List<AccountModel>,
    deviceCodePrompt: DeviceCodePrompt?,
    isSigningIn: Boolean,
    authStatus: String,
    skinVersion: Long,
    isBusy: Boolean,
    renderSkinPreview: (String, Boolean) -> Bitmap?,
    renderSkinAvatar: (String) -> Bitmap?,
    onStartMicrosoftLogin: () -> Unit,
    onCancelMicrosoftLogin: () -> Unit,
    onRefreshMicrosoftAccount: (AccountModel) -> Unit,
    onAddOfflineAccount: (String) -> Unit,
    onSetActive: (String) -> Unit,
    onRemove: (String) -> Unit,
    onImportSkinPng: () -> Unit,
    onFetchSkinUsername: (String) -> Unit,
    onSetSkinVariant: (String) -> Unit,
    onResetSkin: () -> Unit
) {
    val context = LocalContext.current
    var showOfflineDialog by remember { mutableStateOf(false) }
    var offlineName by remember { mutableStateOf("") }
    var showFetchDialog by remember { mutableStateOf(false) }
    var fetchUsername by remember { mutableStateOf("") }

    val hasVerifiedMsa = accounts.any {
        it.type == "MSA" && it.ownsMinecraft && it.canPlayMinecraft && it.profileId.isNotBlank()
    }
    val activeAccount = accounts.firstOrNull { it.active } ?: accounts.firstOrNull()
    val isSlim = activeAccount?.skinVariant.equals("SLIM", ignoreCase = true)
    val hasCustomSkin = activeAccount?.skinUrl?.let { it.isNotBlank() && File(it).isFile } == true

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Microsoft account",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (hasVerifiedMsa) {
                                "Minecraft: Java Edition ownership verified"
                            } else {
                                "Sign in required to play"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (hasVerifiedMsa) {
                                "You can add another Microsoft account or manage offline profiles below."
                            } else {
                                "Sign in with a Microsoft account that owns Minecraft: Java Edition. TensorMC verifies ownership directly with Xbox Live and Mojang services."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isSigningIn && deviceCodePrompt == null) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            OutlinedButton(
                                onClick = onCancelMicrosoftLogin,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Cancel sign-in")
                            }
                        } else if (!isSigningIn) {
                            Button(
                                onClick = onStartMicrosoftLogin,
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Sign in with Microsoft")
                            }
                        }
                    }
                }
            }
        }

        if (activeAccount != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Skin",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .width(128.dp)
                                        .height(188.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                ) {
                                    Skin3DViewer(
                                        skinPath = activeAccount.skinUrl,
                                        slim = isSlim,
                                        skinVersion = skinVersion,
                                        modifier = Modifier.fillMaxSize().padding(6.dp)
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = activeAccount.profileName.ifBlank { "Player" },
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = if (hasCustomSkin) {
                                            "Custom skin"
                                        } else {
                                            "Default skin"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = !isSlim,
                                            onClick = { onSetSkinVariant("CLASSIC") },
                                            label = { Text("Classic") },
                                            leadingIcon = if (!isSlim) {
                                                { Icon(Icons.Default.Check, contentDescription = null) }
                                            } else null
                                        )
                                        FilterChip(
                                            selected = isSlim,
                                            onClick = { onSetSkinVariant("SLIM") },
                                            label = { Text("Slim") },
                                            leadingIcon = if (isSlim) {
                                                { Icon(Icons.Default.Check, contentDescription = null) }
                                            } else null
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onImportSkinPng,
                                    enabled = !isBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(AppIcons.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Import PNG")
                                }
                                FilledTonalButton(
                                    onClick = {
                                        fetchUsername = activeAccount.profileName
                                        showFetchDialog = true
                                    },
                                    enabled = !isBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(AppIcons.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("By username")
                                }
                            }

                            if (hasCustomSkin) {
                                OutlinedButton(
                                    onClick = onResetSkin,
                                    enabled = !isBusy,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Reset to default skin")
                                }
                            }
                        }
                    }
                }
            }
        }

        if (authStatus.isNotBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = authStatus,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Profiles",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasVerifiedMsa) {
                        FilledTonalButton(
                            onClick = { showOfflineDialog = true },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add offline")
                        }
                    }
                }

                if (accounts.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No accounts added yet. Sign in with Microsoft above to get started.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            accounts.forEachIndexed { idx, acc ->
                                val idKey = acc.profileId.ifBlank { acc.profileName }
                                val isMsa = acc.type == "MSA"
                                val accHasSkin = acc.skinUrl.isNotBlank() && File(acc.skinUrl).isFile
                                val subtitle = when {
                                    isMsa && acc.ownsMinecraft && acc.canPlayMinecraft ->
                                        if (accHasSkin) "Microsoft, Verified, Custom skin" else "Microsoft, Verified"
                                    isMsa -> "Microsoft, Unverified"
                                    accHasSkin -> "Offline profile, Custom skin"
                                    else -> "Offline profile"
                                }
                                if (idx > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSetActive(idKey) }
                                        .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    ProfileAvatar(
                                        account = acc,
                                        skinVersion = skinVersion,
                                        renderSkinAvatar = renderSkinAvatar,
                                        size = 40.dp,
                                        showRing = acc.active
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = acc.profileName.ifBlank { "Player" },
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            if (acc.active) {
                                                Icon(
                                                    Icons.Default.CheckCircle,
                                                    contentDescription = "Active",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (isMsa) {
                                        IconButton(
                                            onClick = { onRefreshMicrosoftAccount(acc) },
                                            enabled = !isBusy
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = "Refresh session")
                                        }
                                    }
                                    IconButton(onClick = { onRemove(idKey) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remove")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deviceCodePrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = onCancelMicrosoftLogin,
            title = { Text("Sign in with Microsoft") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Open the Microsoft sign-in page in your browser and enter this code:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = prompt.userCode,
                            style = MaterialTheme.typography.headlineMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                        )
                    }
                    Text(
                        text = prompt.verificationUri,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cb.setPrimaryClip(ClipData.newPlainText("Microsoft code", prompt.userCode))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(AppIcons.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy code")
                        }
                        Button(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(prompt.verificationUri))
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Open link")
                        }
                    }
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = authStatus.ifBlank { "Waiting for confirmation..." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onCancelMicrosoftLogin) { Text("Cancel") }
            }
        )
    }

    if (showOfflineDialog) {
        AlertDialog(
            onDismissRequest = { showOfflineDialog = false },
            title = { Text("Add offline profile") },
            text = {
                OutlinedTextField(
                    value = offlineName,
                    onValueChange = { offlineName = it },
                    label = { Text("Player name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showOfflineDialog = false
                        onAddOfflineAccount(offlineName)
                        offlineName = ""
                    }
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showOfflineDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showFetchDialog) {
        AlertDialog(
            onDismissRequest = { showFetchDialog = false },
            title = { Text("Fetch skin by username") },
            text = {
                OutlinedTextField(
                    value = fetchUsername,
                    onValueChange = { fetchUsername = it },
                    label = { Text("Minecraft username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = fetchUsername
                        showFetchDialog = false
                        onFetchSkinUsername(name)
                    }
                ) { Text("Fetch") }
            },
            dismissButton = {
                TextButton(onClick = { showFetchDialog = false }) { Text("Cancel") }
            }
        )
    }
}
