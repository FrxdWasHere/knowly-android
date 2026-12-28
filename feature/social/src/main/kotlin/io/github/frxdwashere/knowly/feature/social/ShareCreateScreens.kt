package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlySegmented
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.model.Deck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Deck share-link creation (Track Y), the create half of the
 * share surface next to [SocialScreen]'s open-a-link card. Web
 * parity (`share-button.tsx` + `saveShareLink`): pick a deck,
 * choose who can open it (anyone with the link, or restricted
 * to invited emails), and the full deck snapshot is frozen into
 * `share_links.payload` on create — later deck edits do not
 * change what the link shows until it is created again (which
 * rotates the token). Expiry is the Android addition the fixed
 * `createShareLink` already supports: never (web ordinary
 * links), 7 days, or 30 days. The copyable link is the app deep
 * link `knowly://share/<token>`, which the shell routes back
 * into the share-open card.
 */

/** Expiry choices for a created link; null = never expires. */
enum class ShareExpiry(val days: Long?) {
    NEVER(null),
    SEVEN_DAYS(7L),
    THIRTY_DAYS(30L),
    ;

    fun expiresAtEpochMs(nowEpochMs: Long): Long? =
        days?.let { nowEpochMs + it * 24L * 60L * 60L * 1000L }
}

/** Parse the invite field: comma/space/semicolon separated emails. */
fun parseShareEmailsInput(input: String): List<String> =
    normalizeShareEmails(
        input.split(Regex("[,;\\s]+")).filter { it.isNotBlank() },
    )

/** What the create form hands the repository. */
data class ShareCreateRequest(
    val deck: Deck,
    /** `anyone` or `restricted` (web ShareVisibility). */
    val visibility: String,
    val allowedEmails: List<String>,
    val expiresAtEpochMs: Long?,
)

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun ShareCreateCard(
    decks: List<Deck>,
    onCreate: suspend (ShareCreateRequest) -> ShareLink,
    modifier: Modifier = Modifier,
    nowEpochMs: () -> Long = { System.currentTimeMillis() },
) {
    val palette = LocalKnowlyPalette.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var selectedDeckId by remember(decks) {
        mutableStateOf(decks.firstOrNull()?.id?.value)
    }
    var visibilityIndex by remember { mutableIntStateOf(0) }
    var expiryIndex by remember { mutableIntStateOf(0) }
    var emailsInput by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var createdLink by remember { mutableStateOf<ShareLink?>(null) }
    var copied by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf(false) }

    val selectedDeck = decks.firstOrNull { it.id.value == selectedDeckId }
    val restricted = visibilityIndex == 1
    val emails = parseShareEmailsInput(emailsInput)
    val canCreate = selectedDeck != null && !creating &&
        (!restricted || emails.isNotEmpty())

    KnowlyCard(
        modifier = modifier.fillMaxWidth().testTag("share_create_card"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Text(
            text = stringResource(R.string.social_share_create_title),
            style = KnowlyTextStyles.CardTitle,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.social_share_create_body),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        if (decks.isEmpty()) {
            Text(
                text = stringResource(R.string.social_share_create_no_decks),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("share_create_no_decks"),
            )
            return@KnowlyCard
        }
        Text(
            text = stringResource(R.string.social_share_create_pick_deck),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            for (deck in decks) {
                val isSelected = deck.id.value == selectedDeckId
                KnowlyCard(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("share_create_deck_${deck.id.value}"),
                    onClick = {
                        selectedDeckId = deck.id.value
                        createdLink = null
                        copied = false
                        createError = false
                    },
                    contentDescription = stringResource(
                        R.string.social_share_create_select_deck,
                        deck.title,
                    ),
                    variant = KnowlyCardVariant.Flat,
                ) {
                    Text(text = deck.title, style = KnowlyTextStyles.CardTitle)
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    FlowRow(
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                    ) {
                        KnowlyChip(
                            text = pluralStringResource(
                                R.plurals.social_share_questions,
                                deck.questions.size,
                                deck.questions.size,
                            ),
                            selected = isSelected,
                        )
                        if (isSelected) {
                            KnowlyChip(
                                text = stringResource(
                                    R.string.social_share_create_selected,
                                ),
                                selected = true,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.social_share_create_access),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        KnowlySegmented(
            options = listOf(
                stringResource(R.string.social_share_create_anyone),
                stringResource(R.string.social_share_create_restricted),
            ),
            selectedIndex = visibilityIndex,
            onSelect = {
                visibilityIndex = it
                createdLink = null
                copied = false
            },
            modifier = Modifier.testTag("share_create_visibility"),
        )
        Text(
            text = stringResource(
                if (restricted) {
                    R.string.social_share_create_restricted_body
                } else {
                    R.string.social_share_create_anyone_body
                },
            ),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        if (restricted) {
            KnowlyTextField(
                value = emailsInput,
                onValueChange = { emailsInput = it },
                label = stringResource(R.string.social_share_create_emails_label),
                placeholder = stringResource(
                    R.string.social_share_create_emails_placeholder,
                ),
                modifier = Modifier.fillMaxWidth(),
                fieldTestTag = "share_create_emails_field",
            )
            if (emails.isEmpty()) {
                Text(
                    text = stringResource(
                        R.string.social_share_create_emails_needed,
                    ),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("share_create_emails_needed"),
                )
            }
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.social_share_create_expiry),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        KnowlySegmented(
            options = listOf(
                stringResource(R.string.social_share_create_expiry_never),
                stringResource(R.string.social_share_create_expiry_7),
                stringResource(R.string.social_share_create_expiry_30),
            ),
            selectedIndex = expiryIndex,
            onSelect = {
                expiryIndex = it
                createdLink = null
                copied = false
            },
            modifier = Modifier.testTag("share_create_expiry"),
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlyButton(
            text = stringResource(
                if (creating) {
                    R.string.social_share_creating
                } else {
                    R.string.social_share_create_button
                },
            ),
            onClick = {
                val deck = selectedDeck ?: return@KnowlyButton
                creating = true
                createError = false
                copied = false
                scope.launch {
                    try {
                        createdLink = onCreate(
                            ShareCreateRequest(
                                deck = deck,
                                visibility = if (restricted) {
                                    "restricted"
                                } else {
                                    "anyone"
                                },
                                allowedEmails = if (restricted) {
                                    emails
                                } else {
                                    emptyList()
                                },
                                expiresAtEpochMs = ShareExpiry.entries[
                                    expiryIndex
                                ].expiresAtEpochMs(nowEpochMs()),
                            ),
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Network/RLS/validation: honest failure,
                        // no link is shown that does not exist.
                        createdLink = null
                        createError = true
                    } finally {
                        creating = false
                    }
                }
            },
            enabled = canCreate,
            loading = creating,
            modifier = Modifier.testTag("share_create_button"),
        )
        if (createError) {
            Text(
                text = stringResource(R.string.social_share_create_error),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("share_create_error"),
            )
        }
        createdLink?.let { link ->
            val deepLink = shareDeepLink(link.token)
            Spacer(Modifier.height(KnowlySpacing.Sm))
            Text(
                text = stringResource(R.string.social_share_created_title),
                style = KnowlyTextStyles.CardTitle,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = deepLink,
                style = KnowlyTextStyles.MonoCount,
                modifier = Modifier.testTag("share_created_link"),
            )
            KnowlyButton(
                text = stringResource(
                    if (copied) {
                        R.string.social_share_copied
                    } else {
                        R.string.social_share_copy_button
                    },
                ),
                onClick = {
                    clipboard.setText(AnnotatedString(deepLink))
                    copied = true
                },
                variant = KnowlyButtonVariant.Outline,
                modifier = Modifier.testTag("share_copy_button"),
            )
            if (copied) {
                Text(
                    text = stringResource(R.string.social_share_copied_body),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("share_copied"),
                )
            }
        }
    }
}
