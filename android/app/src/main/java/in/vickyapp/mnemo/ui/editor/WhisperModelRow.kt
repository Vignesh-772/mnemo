package `in`.vickyapp.mnemo.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.voice.whisper.WhisperModel

/**
 * The one-time speech model download (spec §12), offered where it is needed: never started without a tap, and
 * the size is said up front. Shows nothing once the model is in place.
 */
@Composable
fun WhisperModelPrompt(state: WhisperModel.State, onDownload: () -> Unit, modifier: Modifier = Modifier) {
    if (state == WhisperModel.State.Ready) return
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state) {
            is WhisperModel.State.Downloading -> {
                Text(
                    state.percent?.let { stringResource(R.string.whisper_downloading, it) } ?: stringResource(R.string.whisper_downloading_unknown),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val percent = state.percent
                if (percent != null) LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            else -> {
                Text(
                    stringResource(if (state == WhisperModel.State.Failed) R.string.whisper_failed else R.string.whisper_needed, WhisperModel.SIZE_LABEL_MB),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(onClick = onDownload) { Text(stringResource(R.string.whisper_download)) }
            }
        }
    }
}
