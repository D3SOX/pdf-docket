package me.d3sox.pdfwallet.reminders

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import me.d3sox.pdfwallet.R
import me.d3sox.pdfwallet.documents.Document
import me.d3sox.pdfwallet.documents.DocumentRepository
import me.d3sox.pdfwallet.documents.REMINDER_TOLERANCE_MILLIS
import me.d3sox.pdfwallet.documents.Reminder
import me.d3sox.pdfwallet.documents.openDocumentIntent
import me.d3sox.pdfwallet.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

private const val ARCHIVE_CHANNEL_ID = "archive_reminders"
private const val CHANNEL_ID = "reminders"
private const val REMINDED_UNTIL = "remindedUntil"
private const val HANDLED = "handled"
// the shortest one that Android 12 and later allow
private const val ALARM_WINDOW_MILLIS = 10 * 60 * 1000L

/** A reminder of [document], shown at [at], unless it's [lateAt] by then, both in epoch millis. */
internal data class ScheduledReminder(val document: Document, val kind: Kind, val at: Long, val lateAt: Long) {
    enum class Kind(val channelId: String, @DrawableRes val icon: Int) {
        /** in the morning before the day it gets archived automatically, its last day */
        ARCHIVE(ARCHIVE_CHANNEL_ID, R.drawable.event_upcoming_24px),

        /** the [Document.reminder] the user picked, e.g. on the day of an event */
        USER(CHANNEL_ID, R.drawable.notifications_24px),
    }

    /** Stays the same in another time zone, unlike [at], but not when the date changes */
    val key: String
        get() = when (kind) {
            Kind.ARCHIVE -> "${document.id}/$kind/${document.archiveAt}"
            Kind.USER -> "${document.id}/$kind/${document.reminder?.date}/${document.reminder?.time}"
        }
}

/**
 * What the last check did: reminders up to [until], in epoch millis, were shown or skipped. [handled] are the
 * [ScheduledReminder.key]s of the ones whose dates are still set, as their time comes again after travelling
 * to an earlier time zone.
 */
internal data class Reminded(val until: Long, val handled: Set<String> = emptySet())

/**
 * Reminds of each document in the morning before the day it gets archived automatically, its last day,
 * and on the day and at the time of its [Document.reminder], with notifications that open it.
 */
@Singleton
class Reminders @Inject constructor(
    @ApplicationContext private val context: Context,
    private val documentRepository: DocumentRepository,
    private val settingsRepository: SettingsRepository,
) {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val notificationManager = NotificationManagerCompat.from(context)
    private val mutex = Mutex()

    // stores what was Reminded, the name is from when there were only archive reminders
    private val preferences by lazy { context.getSharedPreferences("archive_reminders", Context.MODE_PRIVATE) }

    private val alarm: PendingIntent get() = alarm(requestCode = 0)

    // a separate alarm, as setting one replaces the other with the same intent
    private val idleAlarm: PendingIntent get() = alarm(requestCode = 1)

    private fun alarm(requestCode: Int) = PendingIntent.getBroadcast(
        context,
        requestCode,
        Intent(context, ArchiveReminderReceiver::class.java).setAction(ACTION_REMIND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Shows the due reminders and schedules the next one when the app starts, which may have been stopped
     * before a reminder, and whenever an archive date or a reminder changes, until cancelled.
     * A date that is set after the time of its reminder is too late for it.
     */
    suspend fun scheduleOnChanges() {
        // the ids of all documents and the keys of their reminders
        var previous: Pair<Set<String>, Set<String>>? = null
        documentRepository.documents
            .map { documents ->
                val reminders = scheduledReminders(documents, ZoneId.systemDefault())
                documents.map { it.id }.toSet() to reminders.map { it.key }.toSet()
            }
            .distinctUntilChanged()
            .collect { (ids, keys) ->
                val (previousIds, previousKeys) = previous ?: (ids to keys)
                previous = ids to keys
                // after reminders that are being shown
                mutex.withLock {
                    (previousIds - ids).forEach { id ->
                        ScheduledReminder.Kind.entries.forEach { notificationManager.cancel(id, it.ordinal) }
                    }
                }
                remindDue(skip = keys - previousKeys)
            }
    }

    /** Removes the reminders, which show document names, once the app lock is turned on, until cancelled. */
    suspend fun hideOnLock() = settingsRepository.settings
        .map { it.requireAuthentication }
        .distinctUntilChanged()
        // only when it's turned on, reminders shown while it was already on don't show names
        .drop(1)
        .filter { it }
        // after reminders that are being shown with the names
        .collect { mutex.withLock { notificationManager.cancelAll() } }

    /** Shows the reminders that are due, except for those with the keys to [skip], and schedules the next one. */
    internal suspend fun remindDue(skip: Set<String> = emptySet()) = mutex.withLock {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val documents = documentRepository.documents.first()
        val reminded = reminded()
        val due = dueReminders(documents, reminded, now, zone).filterNot { it.key in skip }
        if (due.isNotEmpty() && notificationManager.areNotificationsEnabled()) {
            val hideNames = settingsRepository.settings.first().requireAuthentication
            createChannels()
            due.forEach { notify(it, hideNames) }
        }
        val newReminded = Reminded(until = now, handledReminders(documents, reminded.handled, now, zone))
        setReminded(newReminded)
        schedule(nextReminder(documents, newReminded, zone))
    }

    private fun createChannels() {
        notificationManager.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(ARCHIVE_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(context.getString(R.string.archive_reminder_channel))
                    .build(),
                NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(context.getString(R.string.reminder_channel))
                    .build(),
            )
        )
    }

    /** [next] in epoch millis, or null if there is no reminder left */
    private fun schedule(next: Long?) {
        if (next != null) {
            // Exact alarms need a permission. This one is at most a few minutes late, but waits while the device dozes.
            alarmManager.setWindow(AlarmManager.RTC_WAKEUP, next, ALARM_WINDOW_MILLIS, alarm)
            // Goes off while the device dozes, but can be an hour late. Whichever is first schedules both anew.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, idleAlarm)
        } else {
            alarmManager.cancel(alarm)
            alarmManager.cancel(idleAlarm)
        }
    }

    // only called while notifications are enabled, which includes the permission
    @SuppressLint("MissingPermission")
    private fun notify(reminder: ScheduledReminder, hideName: Boolean) {
        val document = reminder.document
        val open = PendingIntent.getActivity(
            context,
            document.id.hashCode(),
            context.openDocumentIntent(document.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val (hiddenTitle, text) = when (reminder.kind) {
            ScheduledReminder.Kind.ARCHIVE -> Pair(
                context.getString(R.string.archive_reminder_hidden),
                context.getString(R.string.archive_reminder_text),
            )
            ScheduledReminder.Kind.USER -> Pair(
                context.getString(R.string.reminder_hidden),
                if (document.reminder?.time != null) {
                    val time = DateUtils.formatDateTime(context, reminder.at, DateUtils.FORMAT_SHOW_TIME)
                    context.getString(R.string.reminder_text_at, time)
                } else {
                    context.getString(R.string.reminder_text)
                },
            )
        }
        val notification = NotificationCompat.Builder(context, reminder.kind.channelId)
            .setSmallIcon(reminder.kind.icon)
            // the lock screen shows notifications without unlocking the app
            .setContentTitle(if (hideName) hiddenTitle else document.name)
            .setContentText(if (hideName) null else text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        // each document can have one reminder of each kind
        notificationManager.notify(document.id, reminder.kind.ordinal, notification)
    }

    /** The first time, there are no reminders before now. */
    private suspend fun reminded(): Reminded = withContext(Dispatchers.IO) {
        Reminded(
            until = preferences.getLong(REMINDED_UNTIL, System.currentTimeMillis()),
            handled = preferences.getStringSet(HANDLED, null).orEmpty().toSet(),
        )
    }

    private suspend fun setReminded(reminded: Reminded) = withContext(Dispatchers.IO) {
        // written right away, the process may stop once the reminders are shown
        preferences.edit(commit = true) {
            putLong(REMINDED_UNTIL, reminded.until)
            putStringSet(HANDLED, reminded.handled)
        }
    }
}

/** In the morning of the day before [archiveAt], the last day of the document. */
internal fun reminderAt(archiveAt: Long, zone: ZoneId): Long = Reminder(
    Instant.ofEpochMilli(archiveAt).atZone(zone).toLocalDate().minusDays(1),
).at(zone)

/**
 * The reminders of the documents that aren't archived. An archive reminder is late once the document is archived,
 * and the user's reminder once its day is over or the document is archived, but not before its alarm had time
 * to go off.
 */
internal fun scheduledReminders(documents: List<Document>, zone: ZoneId): List<ScheduledReminder> = documents
    .filterNot { it.archived }
    .flatMap { document ->
        listOfNotNull(
            document.archiveAt?.let {
                ScheduledReminder(document, ScheduledReminder.Kind.ARCHIVE, reminderAt(it, zone), lateAt = it)
            },
            document.reminder?.let {
                val nextDay = it.date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                // the app archives documents only while it's open
                val limit = minOf(nextDay, document.archiveAt ?: Long.MAX_VALUE)
                val at = it.at(zone)
                val lateAt = if (at < limit) maxOf(limit, at + REMINDER_TOLERANCE_MILLIS) else limit
                ScheduledReminder(document, ScheduledReminder.Kind.USER, at, lateAt)
            },
        )
    }

/** The reminders that came since the last check, [reminded], until [now], and aren't late yet */
internal fun dueReminders(documents: List<Document>, reminded: Reminded, now: Long, zone: ZoneId) =
    scheduledReminders(documents, zone)
        .filter { it.at in (reminded.until + 1)..now && now < it.lateAt && it.key !in reminded.handled }

/** The new [Reminded.handled], with the reminders until [now] and the ones that were already [handled] */
internal fun handledReminders(documents: List<Document>, handled: Set<String>, now: Long, zone: ZoneId): Set<String> =
    scheduledReminders(documents, zone).filter { it.at <= now || it.key in handled }.map { it.key }.toSet()

/** When the first reminder after the last check, [reminded], is due, which it may be already, or null without one */
internal fun nextReminder(documents: List<Document>, reminded: Reminded, zone: ZoneId): Long? =
    scheduledReminders(documents, zone)
        .filter { it.at > reminded.until && it.key !in reminded.handled }
        .minOfOrNull { it.at }
