package mg.mivoara.mepassadmin

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews

/** Widget de l'écran d'accueil : 7 jours, série en cours et bouton de check-in. */
class CheckinWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        Reminder.schedule(ctx)
        mgr.updateAppWidget(ids, build(ctx))
    }

    override fun onEnabled(ctx: Context) {
        Reminder.ensureChannel(ctx)
        Reminder.schedule(ctx)
    }

    companion object {
        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, CheckinWidget::class.java))
            if (ids.isNotEmpty()) mgr.updateAppWidget(ids, build(ctx))
        }

        private fun build(ctx: Context): RemoteViews {
            val rv = RemoteViews(ctx.packageName, R.layout.widget_checkin)
            val today = CheckinStore.today()
            val done = CheckinStore.doneSet(ctx)
            val cells = intArrayOf(R.id.d0, R.id.d1, R.id.d2, R.id.d3, R.id.d4, R.id.d5, R.id.d6)
            // 4 jours avant aujourd'hui, aujourd'hui, 2 jours après (comme sur la capture)
            for (i in cells.indices) {
                val day = today - 4 + i
                val ok = day in done
                rv.setTextViewText(cells[i], CheckinStore.dayOfMonth(day).toString())
                rv.setInt(
                    cells[i], "setBackgroundResource",
                    when {
                        ok -> R.drawable.widget_cell_done
                        day == today -> R.drawable.widget_cell_today
                        else -> R.drawable.widget_cell_todo
                    }
                )
                rv.setTextColor(cells[i], if (ok || day == today) 0xFFFFFFFF.toInt() else 0xFFB8BBC8.toInt())
            }
            val n = CheckinStore.streak(ctx)
            rv.setTextViewText(R.id.streak_value, "  $n ${if (n > 1) "jours" else "jour"}")
            rv.setOnClickPendingIntent(R.id.root, Reminder.openAppIntent(ctx))
            if (today in done) {
                rv.setTextViewText(R.id.btn, "Check-in effectué ✓")
                rv.setInt(R.id.btn, "setBackgroundResource", R.drawable.widget_btn_done)
                rv.setOnClickPendingIntent(R.id.btn, Reminder.openAppIntent(ctx))
            } else {
                rv.setTextViewText(R.id.btn, "J'ai fait le check-in")
                rv.setInt(R.id.btn, "setBackgroundResource", R.drawable.widget_btn_primary)
                rv.setOnClickPendingIntent(R.id.btn, Reminder.doneIntent(ctx))
            }
            return rv
        }
    }
}
