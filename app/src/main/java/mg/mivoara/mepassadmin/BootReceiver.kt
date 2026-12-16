package mg.mivoara.mepassadmin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Relance les rappels après un redémarrage, une mise à jour de l'application ou un changement d'heure. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Reminder.ensureChannel(ctx)
        Reminder.schedule(ctx)
        CheckinWidget.updateAll(ctx)
    }
}
