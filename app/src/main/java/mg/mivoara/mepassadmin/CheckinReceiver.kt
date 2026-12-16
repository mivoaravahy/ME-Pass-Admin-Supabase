package mg.mivoara.mepassadmin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/** Reçoit le rappel horaire (ACTION_TICK) et le bouton « J'ai fait le check-in » (ACTION_DONE). */
class CheckinReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Reminder.ACTION_TICK -> {
                Reminder.schedule(ctx)   // prochain rappel dans une heure
                if (CheckinStore.remindersOn(ctx) && !CheckinStore.isDone(ctx) && Reminder.inWindow()) Reminder.show(ctx)
                CheckinWidget.updateAll(ctx)
            }
            Reminder.ACTION_DONE -> {
                CheckinStore.markToday(ctx)
                Reminder.cancel(ctx)
                CheckinWidget.updateAll(ctx)
                Toast.makeText(ctx, "Check-in enregistré ✓", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
