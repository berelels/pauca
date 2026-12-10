package app.pauca.helper

import android.app.Activity
import android.content.Context
import app.pauca.BuildConfig
import app.pauca.R
import app.pauca.data.Prefs
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Pedido de avaliação na Play Store, no máximo uma vez por semana e nunca na primeira semana.
 * Depois que a pessoa vai avaliar (ou diz que já avaliou), não aparece mais.
 *
 * No Lite é uma janela, só nos ajustes. No Pauca, que a pessoa já pagou, é um cartão discreto
 * no topo da tela principal dos ajustes, sem interromper nada.
 */
object RatePrompt {

    private const val DAY = 24L * 60 * 60 * 1000
    private const val WEEK = 7 * DAY

    fun isDue(context: Context): Boolean {
        val prefs = Prefs(context)
        if (prefs.ratingDone) return false
        var next = prefs.ratingNextAt
        if (next == 0L) {
            // Primeira vez: conta uma semana a partir da instalação (ou de agora, em quem atualizou)
            val start = prefs.firstOpenTime.takeIf { it > 0 } ?: System.currentTimeMillis()
            next = start + WEEK
            prefs.ratingNextAt = next
        }
        return System.currentTimeMillis() >= next
    }

    /** "Agora não": volta daqui a uma semana. */
    fun snooze(context: Context) {
        Prefs(context).ratingNextAt = System.currentTimeMillis() + WEEK
    }

    fun markDone(context: Context) {
        Prefs(context).ratingDone = true
    }

    /** Abre a página deste app (Pauca ou Lite) na Play Store. */
    fun rate(context: Context) {
        markDone(context)
        Edition.openStore(context, BuildConfig.APPLICATION_ID.removeSuffix(".debug"))
    }

    /**
     * Uma vez só, na tela inicial, fora do modo foco: a janela de estrelas da própria Play, sem
     * sair do app. A Play decide se mostra e não conta se a pessoa avaliou; por isso o pedido dos
     * ajustes continua, uma semana depois.
     */
    fun askInApp(activity: Activity) {
        val prefs = Prefs(activity)
        if (prefs.inAppReviewAsked || prefs.focusActive || !isDue(activity)) return
        if (System.currentTimeMillis() - prefs.lastPromptAt < DAY) return
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnCompleteListener { request ->
            // Sem a Play Store (ou sem resposta dela) tenta de novo na próxima volta à tela inicial
            if (!request.isSuccessful || activity.isFinishing || prefs.inAppReviewAsked) return@addOnCompleteListener
            prefs.inAppReviewAsked = true
            prefs.lastPromptAt = System.currentTimeMillis()
            snooze(activity)
            manager.launchReviewFlow(activity, request.result)
        }
    }

    /** Lite: a janela. Já conta como vista ao abrir, então fechar no X espera uma semana. */
    fun dialog(context: Context): OlDialog {
        snooze(context)
        return context.createDialog(
            title = context.getString(R.string.rate_title_lite),
            message = context.getString(R.string.rate_message_lite),
            action = context.getString(R.string.rate_action),
            onAction = { rate(context) },
            neutral = context.getString(R.string.rate_already),
            onNeutral = { markDone(context) },
        )
    }
}
