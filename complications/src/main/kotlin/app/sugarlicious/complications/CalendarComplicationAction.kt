package app.sugarlicious.complications

import android.app.PendingIntent
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract

internal fun calendarComplicationAction(context: Context, nowEpochMs: Long): PendingIntent? {
    val calendar = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
    val day =
        Intent(
            Intent.ACTION_VIEW,
            ContentUris.withAppendedId(
                CalendarContract.CONTENT_URI
                    .buildUpon()
                    .appendPath("time")
                    .build(),
                nowEpochMs,
            ),
        )
    val intent = systemCalendarIntent(context.packageManager, calendar) ?: systemCalendarIntent(context.packageManager, day) ?: return null
    return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
}

private fun systemCalendarIntent(manager: PackageManager, intent: Intent): Intent? {
    val target =
        manager
            .resolveActivity(
                intent.selector ?: intent,
                PackageManager.ResolveInfoFlags.of((PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY).toLong()),
            )?.activityInfo
            ?.takeIf { it.exported && it.packageName != "android" } ?: return null
    return Intent(intent).apply {
        selector = null
        component = ComponentName(target.packageName, target.name)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
