package app.pauca.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import app.pauca.R
import app.pauca.data.Constants
import app.pauca.data.Palette
import app.pauca.helper.dpToPx

/**
 * Boas-vindas da primeira abertura, antes do diálogo do sistema de "app de tela inicial".
 * Três páginas; a última pede para virar a tela inicial ou deixa para depois.
 */
@SuppressLint("ViewConstructor")
class WelcomeView(
    context: Context,
    private val palette: Palette,
    private val onSetHome: () -> Unit,
    private val onSkip: () -> Unit,
) : FrameLayout(context) {

    private val titles = intArrayOf(R.string.welcome_title_1, R.string.welcome_title_2, R.string.welcome_title_3)
    private val bodies = intArrayOf(R.string.welcome_body_1, R.string.welcome_body_2, R.string.welcome_body_3)
    private val appName = context.getString(R.string.app_name)

    private val title = TextView(context)
    private val body = TextView(context)
    private val dots = TextView(context)
    private val primary = TextView(context)
    private val notNow = TextView(context)

    var page = 0
        private set

    init {
        setBackgroundColor(palette.bg)
        isClickable = true
        isFocusable = true
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val bars = insets.getInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(32.dpToPx(), 24.dpToPx(), 32.dpToPx(), 24.dpToPx())
        }
        addView(column, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Texto centrado na vertical, botões embaixo
        val text = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        text.addView(title.apply {
            textSize = 28f
            setTextColor(palette.text)
            setLineSpacing(2.dpToPx().toFloat(), 1f)
            Look.applyFont(this, Constants.Font.NEWSREADER, 500, 28f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 16.dpToPx()
        })
        text.addView(body.apply {
            textSize = 16f
            setTextColor(palette.muted)
            setLineSpacing(4.dpToPx().toFloat(), 1f)
            Look.applyFont(this, Constants.Font.JAKARTA, 400)
        })
        column.addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        column.addView(dots.apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(palette.muted)
            Look.applyFont(this, Constants.Font.JAKARTA, 500)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 16.dpToPx()
        })

        column.addView(primary.apply {
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(palette.accentInk)
            Look.applyFont(this, Constants.Font.JAKARTA, 700)
            background = Look.pressable(palette.accent, 28, palette.accentInk)
            setOnClickListener { if (page < titles.lastIndex) show(page + 1) else onSetHome() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 56.dpToPx()))

        column.addView(notNow.apply {
            setText(R.string.welcome_not_now)
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(palette.muted)
            Look.applyFont(this, Constants.Font.JAKARTA, 500)
            background = Look.pressable(0, 24, palette.text)
            setOnClickListener { onSkip() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 48.dpToPx()).apply {
            topMargin = 8.dpToPx()
        })

        render()
    }

    private fun render() {
        title.setText(titles[page])
        body.text = context.getString(bodies[page], appName)
        dots.text = "${page + 1}/${titles.size}"
        val last = page == titles.lastIndex
        primary.setText(if (last) R.string.welcome_set_home else R.string.welcome_next)
        notNow.visibility = if (last) View.VISIBLE else View.INVISIBLE
    }

    fun show(index: Int) {
        page = index
        render()
        announceForAccessibility(title.text)
    }

    /** Volta uma página; na primeira, quem chama decide (some a tela). */
    fun back(): Boolean {
        if (page == 0) return false
        show(page - 1)
        return true
    }

    /** Some em 200 ms e sai da tela; não decide nada sobre o app. */
    fun dismiss() {
        animate().cancel()
        animate().alpha(0f).setDuration(200).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start()
    }
}
