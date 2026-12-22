package io.github.leonhardweiler.diffusion.manager

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.leonhardweiler.diffusion.MainActivity
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.ReminderReceiver
import io.github.leonhardweiler.diffusion.data.AppPreferences
import io.github.leonhardweiler.diffusion.data.index.Due
import io.github.leonhardweiler.diffusion.data.index.RemindAt
import io.github.leonhardweiler.diffusion.data.index.Reminder
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.between
import io.github.leonhardweiler.diffusion.data.index.nextAfter
import io.github.leonhardweiler.diffusion.data.index.remindersIn
import io.github.leonhardweiler.diffusion.data.index.remindersOf
import io.github.leonhardweiler.diffusion.data.index.textOf
import io.github.leonhardweiler.diffusion.data.index.toText
import io.github.leonhardweiler.diffusion.helper.dateFormatOf
import io.github.leonhardweiler.diffusion.helper.timeFormatOf
import io.github.leonhardweiler.diffusion.ui.model.NoteHeader
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

private const val CHANNEL = "tasks"
private const val NOTIFICATION_ID = 1
private const val REPO_ID = "repoId"
private const val FILE_NAME = "fileName"

/** The entry of a tapped notification. */
data class Reminded(val repoId: String, val fileName: String)

fun remindedIn(intent: Intent): Reminded? {
    return Reminded(
        repoId = intent.getStringExtra(REPO_ID) ?: return null,
        fileName = intent.getStringExtra(FILE_NAME) ?: return null,
    )
}

/** The due tasks of every repository are stored, so an alarm or a restart need not read all notes. */
class Reminders(
    private val context: Context,
    private val repoManager: RepoManager,
    private val appPreferences: AppPreferences,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    private val locker = Mutex()

    /** Android 12 and older allow notifications without a question. */
    suspend fun wantToAsk(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !notifications.areNotificationsEnabled() &&
            !appPreferences.askedForNotifications.get() &&
            appPreferences.remindAt() != RemindAt(onDayBefore = null, before = null)

    val areBlocked: Boolean
        get() = !notifications.areNotificationsEnabled() ||
                notifications.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun keepUpToDate() {
        val shown = repoManager.active.flatMapLatest { repo ->
            combine(repo.entries, repo.reminders) { _, reminders -> repo to reminders }.distinctUntilChanged()
        }

        combine(shown, repoManager.repos) { new, _ -> new }.collect { (repo, reminders) ->
            update {
                if (reminders != null && repo in repoManager.repos.value) repo.prefs.reminders.update(reminders.toText())
            }
        }
    }

    /** Whatever moves a reminder goes through [change], so a new one in the past is not shown. */
    suspend fun update(change: suspend () -> Unit = {}) = locker.withLock {
        val zone = ZoneId.systemDefault()
        val instant = Instant.now()
        val now = LocalDateTime.ofInstant(instant, zone)
        val since = Instant.ofEpochMilli(appPreferences.remindedUntil.get()).coerceAtMost(instant)

        repoManager.load().forEach { repo ->
            remindersOf(repo.prefs.reminders.get())
                .between(LocalDateTime.ofInstant(since, zone), now, appPreferences.remindAt())
                .forEach { show(repo, it, now) }
        }
        appPreferences.remindedUntil.update(instant.toEpochMilli())

        change()

        val reminders = repoManager.repos.value.associateWith { remindersOf(it.prefs.reminders.get()) }

        val tags = reminders.flatMapTo(HashSet()) { (repo, ofRepo) -> ofRepo.map { tagOf(repo, it) } }
        notifications.activeNotifications.forEach {
            if (it.id == NOTIFICATION_ID && it.tag !in tags) notifications.cancel(it.tag, it.id)
        }

        schedule(reminders.values.flatten().nextAfter(now, appPreferences.remindAt())?.atZone(zone)?.toInstant())
    }

    // without the folder, so a new tag keeps the notification
    private fun tagOf(repo: RepoSession, reminder: Reminder) =
        "${repo.id}/${textOf(reminder.due)}|${reminder.relativePath.substringAfterLast('/')}"

    private fun schedule(next: Instant?) {
        val alarm = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val isExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

        when {
            next == null -> alarms.cancel(alarm)
            isExact -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilli(), alarm)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilli(), alarm)
        }
    }

    private fun show(repo: RepoSession, reminder: Reminder, now: LocalDateTime) {
        val fileName = reminder.relativePath.substringAfterLast('/')
        val header = NoteHeader(reminder.relativePath, lastModifiedTimeMillis = 0, id = 0, fileName = fileName)
        val entry = readEntry(repo.path, header, Written(now, exact = false))
        // changed by something else while the app was not running
        if (reminder !in remindersIn(listOf(entry))) return

        val tag = tagOf(repo, reminder)
        val open = Intent(context, MainActivity::class.java)
            .setIdentifier(tag)
            .putExtra(REPO_ID, repo.id)
            .putExtra(FILE_NAME, fileName)

        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH)
        )
        notifications.notify(
            tag,
            NOTIFICATION_ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(entry.firstLine)
                .setContentText(dateOf(reminder.due))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setShowWhen(false)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
                .build(),
        )
    }

    // never "tomorrow": it is still there the next day
    private fun dateOf(due: Due): String {
        val locale = Locale.getDefault()

        return listOfNotNull(
            dateFormatOf("EEEEdMMMM", locale).format(due.day),
            due.time?.let(timeFormatOf(context, locale)::format),
        ).joinToString(", ")
    }
}
