package com.tunivo.app.ui.about

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tunivo.app.AppContainer
import com.tunivo.app.about.DeveloperLinks
import com.tunivo.app.about.ExternalLinks
import com.tunivo.app.about.SupportPrompt
import com.tunivo.app.ui.theme.LocalExtras
import kotlinx.coroutines.delay

/**
 * Shows the developer-support card when [SupportPrompt] says it is due. It is an ordinary dialog: playback and
 * Room Sessions keep running behind it, and every way of leaving it (close, back, tap outside) is a polite "later".
 */
@Composable
fun SupportPromptHost(container: AppContainer, setupDone: Boolean, roomActive: Boolean, onOpenAbout: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    val prefs = container.prefs

    LaunchedEffect(setupDone, roomActive) {
        if (visible) return@LaunchedEffect
        if (!SupportPrompt.shouldShow(System.currentTimeMillis(), prefs.supportPromptDueAt, setupDone, container.supportPromptShown, roomActive)) return@LaunchedEffect
        delay(2_500)
        if (SupportPrompt.shouldShow(System.currentTimeMillis(), prefs.supportPromptDueAt, setupDone, container.supportPromptShown, roomActive)) {
            container.supportPromptShown = true
            visible = true
        }
    }

    if (!visible) return
    val context = LocalContext.current
    val remindLater = {
        prefs.supportPromptDueAt = SupportPrompt.nextDueAfterRemindLater(System.currentTimeMillis())
        visible = false
    }
    SupportPromptDialog(
        onDismiss = remindLater,
        onRemindLater = remindLater,
        onSupport = {
            prefs.supportPromptDueAt = SupportPrompt.NEVER
            visible = false
            onOpenAbout()
        },
        onOpenLink = { social ->
            if (ExternalLinks.open(context, social.url)) {
                prefs.supportPromptDueAt = SupportPrompt.NEVER
                visible = false
            }
        },
    )
}

@Composable
fun SupportPromptDialog(
    onDismiss: () -> Unit,
    onRemindLater: () -> Unit,
    onSupport: () -> Unit,
    onOpenLink: (DeveloperLinks.Social) -> Unit,
) {
    val enter = remember { Animatable(0.92f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        alpha.animateTo(1f, tween(320, easing = EaseOutCubic))
        enter.animateTo(1f, tween(360, easing = EaseOutCubic))
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .scale(enter.value)
                .alpha(alpha.value)
                .testTag("support_prompt"),
        ) {
            Box {
                IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = LocalExtras.current.secondaryText)
                }
                Column(
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "Enjoying Tunivo?",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    DeveloperProfileCard(
                        heading = "Support the Developer",
                        subheading = DeveloperLinks.DEVELOPED_UNDER,
                    )
                    Text(
                        "If you enjoy using Tunivo, a follow on social media would mean a lot and help support independent development.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    DeveloperLinks.socials.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            pair.forEach { social ->
                                OutlinedButton(
                                    onClick = { onOpenLink(social) },
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(painterResource(social.network.iconRes()), contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(8.dp))
                                    Text(social.label, maxLines = 1)
                                }
                            }
                        }
                    }
                    Button(onClick = onSupport, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Support the Developer")
                    }
                    TextButton(onClick = onRemindLater, modifier = Modifier.fillMaxWidth()) {
                        Text("Remind Me Later", color = LocalExtras.current.secondaryText)
                    }
                }
            }
        }
    }
}
