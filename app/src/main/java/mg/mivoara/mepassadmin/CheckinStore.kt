package mg.mivoara.mepassadmin

import android.content.Context
import java.util.Calendar
import java.util.TimeZone

/**
 * Mémoire du check-in quotidien (stockée sur le téléphone).
 * Un jour = un numéro de jour local (nombre de jours depuis 1970, à l'heure du téléphone).
 */
object CheckinStore {
    private const val PREFS = "checkin"
    private const val KEY_DAYS = "days"
    private const val KEY_ON = "reminders_on"
    private const val DAY_MS = 86_400_000L

    /** Rappels envoyés chaque heure entre ces deux heures (incluses). Changez-les ici si besoin. */
    const val START_HOUR = 6
    const val END_HOUR = 23

    fun today(now: Long = System.currentTimeMillis()): Long =
        (now + TimeZone.getDefault().getOffset(now)) / DAY_MS   // (date après 1970 : la division arrondit bien vers le bas)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun doneSet(ctx: Context): Set<Long> =
        (prefs(ctx).getStringSet(KEY_DAYS, null) ?: emptySet()).mapNotNull { it.toLongOrNull() }.toSet()

    fun isDone(ctx: Context): Boolean = today() in doneSet(ctx)

    fun markToday(ctx: Context) {
        val t = today()
        val keep = doneSet(ctx).filter { it >= t - 400 }.toMutableSet()
        keep.add(t)
        prefs(ctx).edit().putStringSet(KEY_DAYS, keep.map { it.toString() }.toSet()).apply()
    }

    /** Nombre de jours d'affilée (aujourd'hui compris s'il est fait, sinon en s'arrêtant à hier). */
    fun streak(ctx: Context): Int {
        val d = doneSet(ctx)
        var day = today()
        if (day !in d) day -= 1
        var n = 0
        while (day in d) { n++; day-- }
        return n
    }

    fun remindersOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ON, true)

    fun setRemindersOn(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ON, on).apply()
    }

    /** Numéro du jour dans le mois (1..31) pour un numéro de jour local. */
    fun dayOfMonth(epochDay: Long): Int {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        c.timeInMillis = epochDay * DAY_MS
        return c.get(Calendar.DAY_OF_MONTH)
    }
}
