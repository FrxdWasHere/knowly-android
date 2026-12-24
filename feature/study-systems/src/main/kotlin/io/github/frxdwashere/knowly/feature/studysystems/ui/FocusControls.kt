package io.github.frxdwashere.knowly.feature.studysystems.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.feature.studysystems.StudyStrings
import io.github.frxdwashere.knowly.feature.studysystems.focusChimePcm

/**
 * Play the web Focus chime (660 Hz sine, see `focusChimePcm`).
 * Audio is optional, exactly like web: any failure is swallowed
 * and the phase change itself still stands. The track releases
 * itself when playback completes.
 */
fun playFocusChime() {
    runCatching {
        val sampleRate = 44_100
        val pcm = focusChimePcm(sampleRate)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        track.setNotificationMarkerPosition(pcm.size)
        track.setPlaybackPositionUpdateListener(
            object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(track: AudioTrack?) {
                    track?.release()
                }

                override fun onPeriodicNotification(track: AudioTrack?) = Unit
            },
        )
        track.play()
    }
}

/**
 * Focus sitting controls shared by the native and heterogeneous
 * sittings: round position, Skip phase (web `advance(false)`),
 * and the session chime toggle (web keeps it in page state,
 * default on — not persisted).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusPhaseControls(
    strings: StudyStrings,
    round: Int,
    roundsBeforeLongBreak: Int,
    chimeOn: Boolean,
    onToggleChime: () -> Unit,
    onSkipPhase: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        KnowlyChip(
            strings.focusRoundOf.format(
                round.coerceAtLeast(1),
                roundsBeforeLongBreak.coerceAtLeast(1),
            ),
        )
        KnowlyButton(
            text = strings.skipPhase,
            variant = KnowlyButtonVariant.Outline,
            onClick = onSkipPhase,
        )
        KnowlyButton(
            text = if (chimeOn) strings.chimeOn else strings.chimeOff,
            variant = if (chimeOn) {
                KnowlyButtonVariant.Secondary
            } else {
                KnowlyButtonVariant.Outline
            },
            onClick = onToggleChime,
        )
    }
}

/**
 * One block-length stepper row (web numberRow): label, − value +.
 * Bounds are the web ones; the caller clamps and disables at the
 * ends via [value] reaching [min]/[max].
 */
@Composable
fun FocusLengthRow(
    strings: StudyStrings,
    label: String,
    value: Int,
    suffix: String,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        KnowlyButton(
            text = "−",
            variant = KnowlyButtonVariant.Outline,
            enabled = value > min,
            onClick = { onChange((value - 1).coerceAtLeast(min)) },
            modifier = Modifier.semantics {
                contentDescription = strings.decreaseLabel.format(label)
            },
        )
        Spacer(Modifier.width(KnowlySpacing.Sm))
        Text(
            "$value $suffix",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(64.dp).semantics {
                contentDescription = "$label: $value $suffix"
            },
        )
        Spacer(Modifier.width(KnowlySpacing.Sm))
        KnowlyButton(
            text = "+",
            variant = KnowlyButtonVariant.Outline,
            enabled = value < max,
            onClick = { onChange((value + 1).coerceAtMost(max)) },
            modifier = Modifier.semantics {
                contentDescription = strings.increaseLabel.format(label)
            },
        )
    }
    Spacer(Modifier.height(KnowlySpacing.Xs))
}
