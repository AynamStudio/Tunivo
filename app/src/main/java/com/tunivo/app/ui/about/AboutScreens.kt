package com.tunivo.app.ui.about

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tunivo.app.BuildConfig
import com.tunivo.app.R
import com.tunivo.app.about.DeveloperLinks
import com.tunivo.app.about.ExternalLinks
import com.tunivo.app.about.Feedback
import com.tunivo.app.about.LegalContent
import com.tunivo.app.about.MarkdownLite
import com.tunivo.app.ui.LocalActions
import com.tunivo.app.ui.Route
import com.tunivo.app.ui.components.ScreenTopBar
import com.tunivo.app.ui.components.TunivoBrandLockup
import com.tunivo.app.ui.components.TunivoTagline
import com.tunivo.app.ui.settings.GroupTitle
import com.tunivo.app.ui.settings.SettingRow
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.ui.theme.TunivoColor

fun DeveloperLinks.Network.iconRes(): Int = when (this) {
    DeveloperLinks.Network.INSTAGRAM -> R.drawable.ic_brand_instagram
    DeveloperLinks.Network.YOUTUBE -> R.drawable.ic_brand_youtube
    DeveloperLinks.Network.X -> R.drawable.ic_brand_x
    DeveloperLinks.Network.GITHUB -> R.drawable.ic_brand_github
}

@Composable
private fun SocialRow(social: DeveloperLinks.Social, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(social.network.iconRes()), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(social.label, style = MaterialTheme.typography.bodyLarge)
            Text(social.handle, style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val actions = LocalActions.current
    val policyDate = remember { runCatching { LegalContent.policyDate(LegalContent.privacyPolicy(context)) }.getOrNull() }
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(480, easing = EaseOutCubic)) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("About Tunivo", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .alpha(enter.value),
        ) {
            Column(
                Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                TunivoBrandLockup(iconSize = 36.dp, wordmarkHeight = 28.dp, showTagline = true)
                Text(
                    "Tunivo — Music. Connect. Together.",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TunivoColor.TextPrimary,
                )
                Text(
                    "An offline-first music player. Your music stays on your phone — no accounts, no ads. " +
                        "Room Session lets friends listen together over Wi‑Fi. Synced lyrics and a personalized library keep listening focused on what you already own.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TunivoColor.TextSecondary,
                )
                FeatureBullet("Offline-first local music listening")
                FeatureBullet("Room Session — listen together on Wi‑Fi")
                FeatureBullet("Synced lyrics while you play")
                FeatureBullet("Personalized favorites, playlists and recents")
                Text(
                    "Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalExtras.current.secondaryText,
                )
            }

            DeveloperProfileCard(
                heading = "Support the Developer",
                subheading = DeveloperLinks.DEVELOPED_UNDER,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )

            GroupTitle("Follow along")
            DeveloperLinks.socials.forEach { social -> SocialRow(social) { ExternalLinks.open(context, social.url) } }

            GroupTitle("Privacy")
            SettingRow("Privacy Policy", policyDate?.let { "Last updated $it" } ?: "How Tunivo handles your information", onClick = { actions.navigate(Route.PrivacyPolicy) })

            GroupTitle("Help us improve")
            SettingRow(
                "Send Feedback",
                "Found something you love or something we should fix? Your feedback helps make Tunivo better.",
                onClick = { launchFeedback(context, Feedback.Kind.FEEDBACK) },
            )
            SettingRow("Report a Bug", "Describe what went wrong. Your phone model and Android version are added to the message.", onClick = { launchFeedback(context, Feedback.Kind.BUG) })

            GroupTitle("App")
            SettingRow("App Version", "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
            SettingRow("Package", BuildConfig.APPLICATION_ID)
            SettingRow("Open Source Licences", "Libraries Tunivo is built with", onClick = { actions.navigate(Route.Licenses) })
            SettingRow("Website", DeveloperLinks.WEBSITE, onClick = { ExternalLinks.open(context, DeveloperLinks.WEBSITE) })

            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(DeveloperLinks.MADE_WITH_LOVE, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(DeveloperLinks.DEVELOPER_ROLE, style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
            }
        }
    }
}

@Composable
private fun FeatureBullet(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text("•", color = TunivoColor.Cyan, modifier = Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = TunivoColor.TextPrimary)
    }
}

/** Premium developer profile card used on About and Support surfaces. */
@Composable
fun DeveloperProfileCard(
    heading: String,
    subheading: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(shape)
            .border(1.dp, TunivoColor.Border.copy(alpha = 0.45f), shape),
    ) {
        Image(
            painter = painterResource(R.drawable.developer_profile_artwork),
            contentDescription = "Amphitter, developer of Tunivo",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0x66050A18),
                            Color(0xCC050A18),
                            Color(0xF2050A18),
                        ),
                    ),
                ),
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(heading, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = TunivoColor.TextPrimary)
            Text(subheading, style = MaterialTheme.typography.bodyMedium, color = TunivoColor.TextSecondary)
            Text(DeveloperLinks.DEVELOPER_ROLE, style = MaterialTheme.typography.labelLarge, color = TunivoColor.Cyan)
            Text(DeveloperLinks.MADE_WITH_LOVE, style = MaterialTheme.typography.bodySmall, color = TunivoColor.TextMuted)
        }
    }
}

private fun launchFeedback(context: android.content.Context, kind: Feedback.Kind) {
    if (!Feedback.launch(context, kind)) {
        Toast.makeText(context, "No email or sharing app was found on this phone.", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun PrivacyPolicyScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val blocks = remember { runCatching { MarkdownLite.parse(LegalContent.privacyPolicy(context)) }.getOrNull() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("Privacy Policy", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (blocks == null) {
                Text("The privacy policy could not be loaded. It is also available at ${DeveloperLinks.PRIVACY_POLICY_URL}.", style = MaterialTheme.typography.bodyMedium)
            } else {
                blocks.forEach { block ->
                    when (block) {
                        is MarkdownLite.Block.Heading ->
                            if (block.level == 1) Text(block.text, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 4.dp))
                            else Text(block.text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp))
                        is MarkdownLite.Block.Paragraph ->
                            Text(block.text, style = MaterialTheme.typography.bodyMedium, color = if (block.text.startsWith("Last updated")) LocalExtras.current.secondaryText else MaterialTheme.colorScheme.onBackground)
                        is MarkdownLite.Block.Bullets -> block.items.forEach { item ->
                            Row {
                                Text("•", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(18.dp))
                                Text(item, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                Text(
                    "Also available at ${DeveloperLinks.PRIVACY_POLICY_URL}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 12.dp, bottom = 24.dp).clickable { ExternalLinks.open(context, DeveloperLinks.PRIVACY_POLICY_URL) },
                )
            }
        }
    }
}

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var showApache by rememberSaveable { mutableStateOf(false) }
    val apache = remember(showApache) { if (showApache) runCatching { LegalContent.apacheLicense(context) }.getOrNull() else null }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("Open Source Licences", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Text(
                "Tunivo is built with open source software. Thank you to everyone who maintains it.",
                style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            LegalContent.libraries.forEach { lib ->
                SettingRow(lib.name, lib.license, onClick = { ExternalLinks.open(context, lib.url) })
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = LocalExtras.current.outline.copy(alpha = 0.4f))
            }
            SettingRow(
                if (showApache) "Hide Apache License 2.0 text" else "Show Apache License 2.0 text",
                "Applies to the libraries marked Apache License 2.0",
                onClick = { showApache = !showApache },
            )
            if (apache != null) {
                Text(apache, style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, modifier = Modifier.padding(24.dp))
            }
        }
    }
}
