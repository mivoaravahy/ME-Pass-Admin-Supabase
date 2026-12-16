package mg.mivoara.mepassadmin

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import java.util.Calendar

/** Rappel horaire du check-in : notification dans la barre du téléphone, même application fermée. */
object Reminder {
    const val CHANNEL = "checkin"
    const val NOTIF_ID = 1001
    const val ACTION_TICK = "mg.mivoara.mepassadmin.CHECKIN_TICK"
    const val ACTION_DONE = "mg.mivoara.mepassadmin.CHECKIN_DONE"

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "Rappel check-in ME Pass", NotificationManager.IMPORTANCE_HIGH)
            ch.description = "Rappel chaque heure tant que le check-in du jour n'est pas fait"
            nm.createNotificationChannel(ch)
        }
    }

    private fun tickIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, 1, Intent(ctx, CheckinReceiver::class.java).setAction(ACTION_TICK), FLAGS)

    fun doneIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, 2, Intent(ctx, CheckinReceiver::class.java).setAction(ACTION_DONE), FLAGS)

    fun openAppIntent(ctx: Context): PendingIntent =
        PendingIntent.getActivity(
            ctx, 3,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            FLAGS
        )

    /** Programme le prochain rappel à la prochaine heure pile (ex. 14 h 00). Se reprogramme à chaque passage. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val c = Calendar.getInstance()
        c.add(Calendar.HOUR_OF_DAY, 1)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 5)
        c.set(Calendar.MILLISECOND, 0)
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, c.timeInMillis, tickIntent(ctx))
        } catch (e: Exception) {
        }
    }

    fun inWindow(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h in CheckinStore.START_HOUR..CheckinStore.END_HOUR
    }

    fun cancel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
    }

    @Suppress("DEPRECATION")
    fun show(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val n = CheckinStore.streak(ctx)
        val text = if (n > 0)
            "Tu n'as pas encore fait ton check-in aujourd'hui. Série en cours : $n ${if (n > 1) "jours" else "jour"}, ne la perds pas !"
        else
            "Tu n'as pas encore fait ton check-in aujourd'hui. Fais ta présence sur ME Pass."
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, CHANNEL)
        else Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
        b.setSmallIcon(R.drawable.ic_stat_checkin)
            .setColor(0xFF0A84FF.toInt())
            .setContentTitle("ME Pass · Check-in du jour")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(openAppIntent(ctx))
            .setAutoCancel(false)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(ctx, R.drawable.ic_stat_checkin),
                    "J'ai fait le check-in",
                    doneIntent(ctx)
                ).build()
            )
        nm.notify(NOTIF_ID, b.build())
    }
}
