package com.multithreadedllc.prayercards.prayers

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cards.indexCardSidePadding
import com.multithreadedllc.prayercards.deviceFormatted
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.localDateTimeFromTicks
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.toPickerMillis
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import java.time.LocalDate
import java.util.Date
import java.util.TimeZone

/** Where a prayer's row sits, which decides what it shows. */
enum class PrayerRowForm {
    /** Among the prayers of many cards, so the row names its card. */
    InList,

    /** On a line of its own card, which already names it. */
    OnCard,
}

/**
 * What a prayer's row shows: in a list the title, the card name under it and the marks, and on its card
 * the title, the answered date and the check mark. A screen reader reads it as one item, with each mark
 * in words. In a list, [secondLine] takes the card name's place.
 */
@Composable
fun PrayerListRow(
    item: PrayerListItem,
    modifier: Modifier = Modifier,
    form: PrayerRowForm = PrayerRowForm.InList,
    secondLine: String? = null,
) {
    val record = item.record
    val large = isLargeText()
    val isImported = record.isImported == true
    val answeredDate = record.answeredAtTicks?.takeIf { record.isAnswered }?.let { mediumDate(it) }
    val answeredWords = when {
        !record.isAnswered -> null
        answeredDate == null -> stringResource(R.string.answered)
        else -> stringResource(R.string.answered_date, answeredDate)
    }
    if (form == PrayerRowForm.OnCard) {
        CardLineRow(record.title, record.isAnswered, answeredDate, answeredWords, modifier)
        return
    }
    val importedWords = if (isImported) stringResource(R.string.imported) else null
    val underTitle = secondLine ?: item.cardTitle
    val description = listOfNotNull(record.title, underTitle, answeredWords, importedWords).joinToString(", ")
    val secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant
    val secondaryStyle = MaterialTheme.typography.bodyMedium
    // The row's description says all of this, so that no part is read a second time.
    val unread = Modifier.semantics { hideFromAccessibility() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = description }
            .heightIn(min = 64.dp)
            .padding(start = 16.dp, top = 8.dp, end = 20.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                record.title,
                modifier = unread,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    underTitle,
                    modifier = Modifier.weight(1f, fill = false).then(unread),
                    color = secondaryColor,
                    style = secondaryStyle,
                )
                if (isImported) {
                    Icon(
                        painterResource(R.drawable.ic_move_to_inbox),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp).testTag("imported-mark"),
                        tint = secondaryColor,
                    )
                }
            }
            if (large && record.isAnswered) AnsweredMark(answeredDate, unread)
        }
        if (!large && record.isAnswered) AnsweredMark(answeredDate, unread)
    }
}

@Composable
private fun CardLineRow(
    title: String,
    isAnswered: Boolean,
    answeredDate: String?,
    answeredWords: String?,
    modifier: Modifier,
) {
    val description = listOfNotNull(title, answeredWords).joinToString(", ")
    val unread = Modifier.semantics { hideFromAccessibility() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = description }
            .heightIn(min = 48.dp)
            .padding(horizontal = indexCardSidePadding(), vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                modifier = unread,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (answeredDate != null) {
                Text(
                    answeredDate,
                    modifier = unread,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (isAnswered) AnsweredIcon()
    }
}

@Composable
private fun AnsweredIcon() {
    Icon(
        painterResource(R.drawable.ic_check_circle),
        contentDescription = null,
        modifier = Modifier.size(20.dp).testTag("answered-mark"),
        tint = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun AnsweredMark(date: String?, unread: Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnsweredIcon()
        if (date != null) {
            Text(
                date,
                modifier = unread,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** The day of [ticks] in the device's medium date format. */
@Composable
private fun mediumDate(ticks: Long): String = deviceFormatted(ticks) { context ->
    formatMediumDay(context, localDateTimeFromTicks(ticks).toLocalDate())
}

private fun formatMediumDay(context: Context, day: LocalDate): String {
    val format = DateFormat.getMediumDateFormat(context)
    format.timeZone = TimeZone.getTimeZone("UTC")
    return format.format(Date(day.toPickerMillis()))
}

/** A prayer for a preview, which no store has read. */
internal fun samplePrayer(
    id: Long,
    title: String,
    cardTitle: String,
    answeredOn: LocalDate? = null,
    isImported: Boolean = false,
): PrayerListItem = PrayerListItem(
    record = PrayerRequestRecord(
        id = id,
        prayerCardId = 1,
        title = title,
        details = null,
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = answeredOn != null,
        answeredAtTicks = answeredOn?.atStartOfDay()?.ticks,
        notifyHour = null,
        notifyMinute = null,
        notifyDayOfWeek = null,
        notifyDayOfMonth = null,
        notifyDateTicks = null,
        isImported = isImported,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    cardTitle = cardTitle,
    tagIds = emptyList(),
)

@FormFactorPreviews
@Composable
private fun PrayerListRowPreview() = PreviewPage {
    PrayerListRow(samplePrayer(1, "Peace for Eli", "Sarah Mitchell"))
    PrayerListRow(samplePrayer(2, "Safe travel for the retreat", "Small Group", isImported = true))
    PrayerListRow(samplePrayer(3, "Healing after knee surgery", "Sarah Mitchell", LocalDate.of(2026, 12, 3)))
    PrayerListRow(
        samplePrayer(
            4,
            "New members to feel welcome, and time to get to know each other",
            "A card with a name long enough to wrap onto a second line of a phone",
            LocalDate.of(2026, 11, 28),
            isImported = true,
        ),
    )
}
