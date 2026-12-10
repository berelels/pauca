package app.pauca.helper

import android.content.Context
import android.content.pm.PackageManager
import app.pauca.data.Prefs

/** Convite do Lite para o Pauca: 3 dias depois de instalar, depois a cada 7, nunca no mesmo dia de outro pedido. */
object Paywall {

    private const val DAY = 24L * 60 * 60 * 1000
    private const val FIRST_DELAY = 3 * DAY
    private const val INTERVAL = 7 * DAY

    fun isDue(context: Context): Boolean {
        if (!Edition.isLite) return false
        val prefs = Prefs(context)
        if (prefs.paywallOff) return false
        try {
            context.packageManager.getPackageInfo(Edition.FULL_PACKAGE, 0)
            return false // já tem o Pauca
        } catch (_: PackageManager.NameNotFoundException) {
        }
        val now = System.currentTimeMillis()
        if (now - prefs.lastPromptAt < DAY) return false
        var next = prefs.paywallNextAt
        if (next == 0L) {
            next = (prefs.firstOpenTime.takeIf { it > 0 } ?: now) + FIRST_DELAY
            prefs.paywallNextAt = next
        }
        return now >= next
    }

    fun markShown(context: Context) {
        val prefs = Prefs(context)
        val now = System.currentTimeMillis()
        prefs.paywallNextAt = now + INTERVAL
        prefs.lastPromptAt = now
    }
}
