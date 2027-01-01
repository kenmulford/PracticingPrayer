package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.cards.IndexCardBorderWidth
import com.multithreadedllc.prayercards.cards.IndexCardHeaderTopPadding
import com.multithreadedllc.prayercards.cards.IndexCardShape
import com.multithreadedllc.prayercards.cards.indexCardSidePadding
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.ui.menuContainerColor
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

internal val PrayerCardBlueRuleThickness = 1.dp

/**
 * A face of a card of Prayer Time, which fills the space it is given, so `IndexCard` with its largest
 * width does not serve. [title] stays in place over [prayers], which scroll, unless [scrollsName].
 * A face of several prayers keeps room at its bottom for [CheckedLine]. With [isPreview] the face is to
 * read and not to act on: it draws no control, and what does not fit is cut off at its bottom.
 * [part] gives each element that TalkBack can focus what the screen adds to it.
 */
@Composable
internal fun IndexCardFace(
    title: String,
    prayers: List<PrayerListItem>,
    modifier: Modifier = Modifier,
    number: Int = 1,
    count: Int = 1,
    scrollsName: Boolean = false,
    checkedIds: Set<Long> = emptySet(),
    answeredIds: Set<Long> = emptySet(),
    onCheckedChange: (prayerId: Long, checked: Boolean) -> Unit = { _, _ -> },
    onToggleAnswered: (PrayerListItem) -> Unit = {},
    isPreview: Boolean = false,
    part: (PrayerCardFocus) -> Modifier = { Modifier },
) {
    val faceId = prayers.first().record.id
    val name: @Composable () -> Unit = {
        FaceName(
            title,
            number,
            count,
            nameModifier = part(PrayerCardFocus.Name(faceId)),
            numberModifier = part(PrayerCardFocus.FaceNumber(faceId)),
        )
    }
    OutlinedCard(
        modifier = modifier.testTag("prayer-time-card"),
        shape = IndexCardShape,
        colors = CardDefaults.outlinedCardColors(
            containerColor = PracticingPrayerTheme.colors.paper,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(IndexCardBorderWidth, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxSize().padding(bottom = IndexCardBorderWidth)) {
            val isNameInside = scrollsName || isPreview
            if (!isNameInside) name()
            val overflow = if (isPreview) {
                Modifier.clipToBounds().wrapContentHeight(Alignment.Top, unbounded = true)
            } else {
                Modifier.verticalScroll(rememberScrollState())
            }
            Column(Modifier.weight(1f).fillMaxWidth().then(overflow)) {
                if (isNameInside) name()
                prayers.forEachIndexed { index, item ->
                    val id = item.record.id
                    key(id) {
                        if (index > 0) {
                            HorizontalDivider(
                                thickness = PrayerCardBlueRuleThickness,
                                color = PracticingPrayerTheme.colors.blueRule,
                            )
                        }
                        FacePrayer(
                            item = item,
                            isChecked = id in checkedIds,
                            isAnswered = id in answeredIds,
                            onCheckedChange = { onCheckedChange(id, it) },
                            onToggleAnswered = { onToggleAnswered(item) },
                            isPreview = isPreview,
                            part = part,
                        )
                    }
                }
            }
            // One prayer can't be partly checked, so its face keeps the whole height.
            if (prayers.size > 1 && !isPreview) {
                val checked = prayers.count { it.record.id in checkedIds }
                val isShown = checked in 1 until prayers.size
                // Nothing while it is not shown, which would give TalkBack an element to focus.
                CheckedLine(
                    isShown = isShown,
                    modifier = if (isShown) part(PrayerCardFocus.CheckedLine(faceId)) else Modifier,
                )
            }
        }
    }
}

/** The line at the bottom of a card while only some of its prayers are checked. Its room stays without it. */
@Composable
internal fun CheckedLine(isShown: Boolean, modifier: Modifier = Modifier) {
    val visibility = if (isShown) Modifier else Modifier.alpha(0f).clearAndSetSemantics {}
    Text(
        stringResource(R.string.only_checked_prayers_count),
        modifier = modifier
            .then(visibility)
            .fillMaxWidth()
            .padding(horizontal = indexCardSidePadding(), vertical = 6.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/**
 * The card's name over its red rule, with the face number on a card of several faces: at the end of the
 * name's line, or under the name at large text.
 */
@Composable
internal fun FaceName(
    title: String,
    number: Int,
    count: Int,
    modifier: Modifier = Modifier,
    nameModifier: Modifier = Modifier,
    numberModifier: Modifier = Modifier,
) {
    val side = indexCardSidePadding()
    val position = if (count > 1) stringResource(R.string.position_of_total, number, count) else null
    Column(modifier.fillMaxWidth()) {
        val padding = Modifier
            .fillMaxWidth()
            .padding(start = side, top = IndexCardHeaderTopPadding, end = side, bottom = 10.dp)
        if (isLargeText()) {
            Column(padding) {
                Name(title, nameModifier)
                position?.let { FaceNumber(it, numberModifier) }
            }
        } else {
            Row(padding, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Name(title, Modifier.weight(1f).alignByBaseline().then(nameModifier))
                position?.let { FaceNumber(it, Modifier.alignByBaseline().then(numberModifier)) }
            }
        }
        HorizontalDivider(thickness = 2.dp, color = PracticingPrayerTheme.colors.redRule)
    }
}

@Composable
private fun Name(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        modifier = modifier.semantics { heading() },
        style = PracticingPrayerTheme.typography.openedCardName,
    )
}

@Composable
private fun FaceNumber(position: String, modifier: Modifier = Modifier) {
    Text(
        position,
        modifier = modifier,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/**
 * A prayer's whole row on a card, which the ruler measures as the face draws it, so whatever it draws
 * is counted in the face split.
 */
@Composable
internal fun FacePrayer(
    item: PrayerListItem,
    isChecked: Boolean,
    isAnswered: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onToggleAnswered: () -> Unit,
    modifier: Modifier = Modifier,
    isPreview: Boolean = false,
    part: (PrayerCardFocus) -> Modifier = { Modifier },
) {
    val side = indexCardSidePadding()
    val title = item.record.title
    val id = item.record.id
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        // The button's own space around its icon reaches into the card's side padding.
        val end = if (isPreview) side else (side - 12.dp).coerceAtLeast(0.dp)
        Row(Modifier.padding(start = side, end = end)) {
            // As far down as centers one line of the title on the button.
            Column(Modifier.weight(1f).padding(top = 12.dp, bottom = if (isPreview) 8.dp else 0.dp)) {
                Text(
                    title,
                    modifier = part(PrayerCardFocus.Title(id)),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 1.3.em,
                    ),
                )
                if (isAnswered) {
                    AnsweredMark(Modifier.padding(top = 2.dp), part(PrayerCardFocus.AnsweredMark(id)))
                }
                item.record.details?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        modifier = Modifier.padding(top = 2.dp).then(part(PrayerCardFocus.Details(id))),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            if (!isPreview) {
                MoreButton(title, isAnswered, onToggleAnswered, buttonModifier = part(PrayerCardFocus.More(id)))
            }
        }
        if (!isPreview) {
            PrayedCheckbox(
                title,
                isChecked,
                onCheckedChange,
                Modifier.padding(horizontal = side).then(part(PrayerCardFocus.Checkbox(id))),
            )
        }
    }
}

/** The praying hands as a checkbox, with room for a check beside them whether or not it shows. */
@Composable
private fun PrayedCheckbox(
    title: String,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = stringResource(R.string.i_prayed_for, title)
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .focusRing(RoundedCornerShape(8.dp))
            .toggleable(value = isChecked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .semantics { contentDescription = name }
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_folded_hands),
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = if (isChecked) colors.primary else colors.onSurfaceVariant,
        )
        Box(Modifier.padding(start = 2.dp).size(16.dp)) {
            if (isChecked) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).testTag("prayed-check"),
                    tint = colors.primary,
                )
            }
        }
        Text(
            stringResource(R.string.i_prayed),
            modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
            color = colors.onSurface,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun AnsweredMark(modifier: Modifier = Modifier, textModifier: Modifier = Modifier) {
    val color = PracticingPrayerTheme.colors.accentText
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_check_circle),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = color,
        )
        Text(
            stringResource(R.string.answered),
            modifier = textModifier,
            color = color,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun MoreButton(
    title: String,
    isAnswered: Boolean,
    onToggleAnswered: () -> Unit,
    modifier: Modifier = Modifier,
    buttonModifier: Modifier = Modifier,
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { isOpen = true }, modifier = buttonModifier.keepsFocus("more").focusRing(CircleShape, TouchTargetMargin)) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options_for, title))
        }
        EndAlignedDropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = menuContainerColor,
        ) {
            SecureMenuWindow()
            DropdownMenuItem(
                modifier = Modifier.focusRing(RectangleShape),
                text = { Text(stringResource(if (isAnswered) R.string.mark_active else R.string.mark_answered)) },
                onClick = {
                    isOpen = false
                    onToggleAnswered()
                },
                leadingIcon = {
                    val icon = if (isAnswered) R.drawable.ic_undo else R.drawable.ic_check_circle
                    Icon(painterResource(icon), contentDescription = null)
                },
            )
        }
    }
}

/** The face of the previews, with a name under which every mark shows. */
@Composable
private fun SampleFace(checkedIds: Set<Long> = emptySet(), answeredIds: Set<Long> = emptySet()) {
    val prayer = samplePrayer(1, "Healing after knee surgery", "Sarah Mitchell")
    IndexCardFace(
        title = "Sarah Mitchell",
        prayers = listOf(
            prayer.copy(record = prayer.record.copy(details = "Surgery is on Tuesday.")),
            samplePrayer(2, "Peace for Eli", "Sarah Mitchell"),
        ),
        modifier = Modifier.size(width = 320.dp, height = 420.dp),
        checkedIds = checkedIds,
        answeredIds = answeredIds,
    )
}

@FormFactorPreviews
@Composable
private fun IndexCardFacePreview() = PreviewPage { SampleFace() }

@FormFactorPreviews
@Composable
private fun CheckedFacePreview() = PreviewPage { SampleFace(checkedIds = setOf(1)) }

@FormFactorPreviews
@Composable
private fun AnsweredFacePreview() = PreviewPage { SampleFace(answeredIds = setOf(2)) }
