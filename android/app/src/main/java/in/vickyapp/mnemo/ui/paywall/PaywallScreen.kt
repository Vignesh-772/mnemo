package `in`.vickyapp.mnemo.ui.paywall

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors

private data class Benefit(val icon: Int, val title: Int, val body: Int)

private val Benefits = listOf(
    Benefit(R.drawable.ic_palette, R.string.paywall_personalize, R.string.paywall_personalize_body),
    Benefit(R.drawable.ic_block, R.string.paywall_no_ads, R.string.paywall_no_ads_body),
    Benefit(R.drawable.ic_auto_awesome, R.string.paywall_insights, R.string.paywall_insights_body),
    Benefit(R.drawable.ic_mic, R.string.paywall_long_voice, R.string.paywall_long_voice_body),
    Benefit(R.drawable.ic_location_on, R.string.paywall_extras, R.string.paywall_extras_body),
)

/** The paywall placeholder of spec §4.9: the hero and the §8 benefits, with the purchase button still switched off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaywallScreen(onClose: () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = mnemoTopBarColors(),
                title = {},
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_close))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Hero()
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Benefits.forEach { benefit ->
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            painterResource(benefit.icon),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(stringResource(benefit.title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(benefit.body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(stringResource(R.string.paywall_free_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.paywall_free_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // The purchase flow arrives in M5; until then the button is visible but off.
            Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(stringResource(R.string.paywall_cta))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Hero() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2F2A57), Color(0xFF6C4BA6)))),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(vertical = 24.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(120.dp))
            Text(
                stringResource(R.string.paywall_title),
                style = MaterialTheme.typography.headlineMedium,
                color = Color(0xFFFFF6E9),
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.paywall_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFFFF6E9).copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
            )
        }
    }
}
