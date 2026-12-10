package app.pauca.helper

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import app.pauca.data.AppModel
import app.pauca.data.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pedido de pausa: o app que ia abrir e em qual abertura do dia. */
class PauseRequest(val app: AppModel, val count: Int)

/**
 * Contagem de aberturas por app no dia (hora local) e a decisão de mostrar a pausa.
 * Só conta o que passa pelo Pauca; zera sozinho quando o dia muda.
 */
object Pause {

    val LIMITS = listOf(3, 5, 10, 15, 20)

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** Novo dia: esquece contagens e permissões do anterior. */
    private fun rollDay(prefs: Prefs) {
        val day = today()
        if (prefs.pauseDay == day) return
        prefs.pauseDay = day
        prefs.pauseCounts = emptyMap()
        prefs.pauseAllowed = emptySet()
        prefs.pauseAsked = emptySet()
    }

    /** Se [pkg] deve pausar agora, devolve o número desta abertura (a que ainda não aconteceu). */
    fun check(prefs: Prefs, pkg: String): Int? {
        if (!prefs.pauseOn || pkg !in prefs.pauseApps) return null
        rollDay(prefs)
        if (pkg in prefs.pauseAllowed) return null
        val next = (prefs.pauseCounts[pkg] ?: 0) + 1
        return next.takeIf { it >= prefs.pauseLimit }
    }

    fun countOpen(context: Context, prefs: Prefs, pkg: String, label: String) {
        if (!prefs.pauseOn) return
        rollDay(prefs)
        val count = (prefs.pauseCounts[pkg] ?: 0) + 1
        prefs.pauseCounts = prefs.pauseCounts + (pkg to count)
        // App fora da lista que já passou do limite: sugere uma vez por dia (e nunca mais se a pessoa pediu)
        if (prefs.pauseSuggest && pkg !in prefs.pauseApps && count >= prefs.pauseLimit &&
            pkg !in prefs.pauseNeverAsk && pkg !in prefs.pauseAsked && !isUtility(context, pkg)
        ) {
            prefs.pauseAsked = prefs.pauseAsked + pkg
            PauseSuggestion.post(context, pkg, label, count)
        }
    }

    // Mensageiros que não se declaram como app de SMS
    private val MESSENGERS = setOf("com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms")

    /**
     * Apps de uso prático (calculadora, agenda, contatos, mapas, mensagens, câmera, relógio, telefone,
     * ajustes, arquivos): abrir muitas vezes é normal, então nunca viram sugestão.
     * Reconhece pela função que o app declara, então vale para a calculadora de qualquer marca.
     */
    fun isUtility(context: Context, pkg: String): Boolean {
        if (pkg in MESSENGERS) return true
        val main = listOfNotNull(
            Intent.CATEGORY_APP_CALCULATOR, Intent.CATEGORY_APP_CALENDAR, Intent.CATEGORY_APP_CONTACTS,
            Intent.CATEGORY_APP_MAPS, Intent.CATEGORY_APP_MESSAGING,
            if (Build.VERSION.SDK_INT >= 29) Intent.CATEGORY_APP_FILES else null,
        ).map { Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, it) }
        val actions = listOf(
            Intent.ACTION_DIAL, MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA,
            AlarmClock.ACTION_SHOW_ALARMS, Settings.ACTION_SETTINGS,
        ).map(::Intent)
        val pm = context.packageManager
        return (main + actions).any { intent ->
            pm.queryIntentActivities(intent, 0).any { it.activityInfo.packageName == pkg }
        }
    }

    fun allowToday(prefs: Prefs, pkg: String) {
        rollDay(prefs)
        prefs.pauseAllowed = prefs.pauseAllowed + pkg
    }
}
