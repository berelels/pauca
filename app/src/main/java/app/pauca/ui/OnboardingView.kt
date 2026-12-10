package app.pauca.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputFilter
import android.text.TextUtils
import android.text.TextWatcher
import android.text.Editable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.doOnAttach
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import app.pauca.R
import app.pauca.data.Constants
import app.pauca.data.Palette
import app.pauca.data.Prefs
import app.pauca.helper.Edition
import app.pauca.helper.Paywall
import app.pauca.helper.dpToPx
import app.pauca.helper.isSystemAnimationsDisabled
import kotlin.math.roundToInt

/**
 * Onboarding da primeira abertura, no lugar das boas-vindas: perguntas, reações calmas,
 * um compromisso segurado com o dedo e o fecho. Sem "pular": toda pergunta é respondida.
 * No Lite, antes do fecho entram a demonstração da pausa e o convite para o Pauca.
 * [onDone] roda quando a tela termina de sumir.
 */
@SuppressLint("ViewConstructor")
class OnboardingView(
    context: Context,
    private val palette: Palette,
    private val onDone: () -> Unit,
) : FrameLayout(context) {

    // full: ocupa a tela inteira, sem a barra de cima nem o botão
    private enum class Kind(val full: Boolean = false) {
        Q1, R1, Q2, R2, Q3, R3, COMMIT, R4, HOPE, DEMO(true), PAYWALL(true), FINALE(true)
    }

    private val kinds = Kind.values().filter { Edition.isLite || (it != Kind.DEMO && it != Kind.PAYWALL) }
    private val total = kinds.indexOf(Kind.HOPE) + 1
    private val still = context.isSystemAnimationsDisabled()
    private val prefs = Prefs(context)
    private val rtl = resources.configuration.layoutDirection == LAYOUT_DIRECTION_RTL

    var page = 0
        private set

    // Respostas
    private val q1 = sortedSetOf<Int>()
    private var q2 = -1
    private var q3 = -1
    private var hope = ""

    private var busy = false
    private var current: View? = null
    private var announcement: CharSequence? = null

    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val topBar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val backBtn = ImageView(context)
    private val track = FrameLayout(context)
    private val fillBar = View(context)
    private val content = FrameLayout(context)
    private val continueBtn = TextView(context)
    private val holdBtn = HoldPill(context, palette, ::commit)
    private val fullLayer = FrameLayout(context)

    private val finish = Runnable {
        animate().alpha(0f).setDuration(400).withEndAction {
            (parent as? ViewGroup)?.removeView(this)
            onDone()
        }.start()
    }

    init {
        setBackgroundColor(palette.bg)
        isClickable = true
        isFocusable = true
        ViewCompat.setOnApplyWindowInsetsListener(column) { v, insets ->
            val bars = insets.getInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            // Com o teclado aberto (pergunta opcional), o botão sobe junto e não fica escondido
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.updatePadding(top = bars.top, bottom = maxOf(bars.bottom, ime))
            insets
        }
        addView(column, LayoutParams(M, M))
        addView(fullLayer, LayoutParams(M, M))
        fullLayer.visibility = GONE

        column.addView(topBar, LinearLayout.LayoutParams(M, 56.dpToPx()).apply {
            marginStart = 8.dpToPx()
            marginEnd = 24.dpToPx()
        })
        topBar.addView(backBtn.apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(palette.text)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.onboarding_back)
            background = Look.pressable(0, 24, palette.text)
            if (rtl) scaleX = -1f
            setOnClickListener { back() }
        }, LinearLayout.LayoutParams(48.dpToPx(), 48.dpToPx()))
        topBar.addView(track.apply {
            background = Look.rounded(ColorUtils.setAlphaComponent(palette.text, 0x26), 4)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ -> fillBar.pivotX = if (rtl) (r - l).toFloat() else 0f }
        }, LinearLayout.LayoutParams(0, 8.dpToPx(), 1f).apply { marginStart = 8.dpToPx() })
        track.addView(fillBar.apply {
            background = Look.rounded(palette.accent, 4)
            scaleX = 0f
        }, LayoutParams(M, M))

        column.addView(content, LinearLayout.LayoutParams(M, 0, 1f))

        val bottom = FrameLayout(context)
        bottom.addView(continueBtn.apply {
            setText(R.string.onboarding_continue)
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(palette.accentInk)
            Look.applyFont(this, Constants.Font.JAKARTA, 700)
            background = Look.pressable(palette.accent, 28, palette.accentInk)
            setOnClickListener { go(page + 1) }
        }, LayoutParams(M, 56.dpToPx()))
        bottom.addView(holdBtn, LayoutParams(M, 56.dpToPx()))
        column.addView(bottom, LinearLayout.LayoutParams(M, W).apply {
            marginStart = 32.dpToPx()
            marginEnd = 32.dpToPx()
            topMargin = 8.dpToPx()
            bottomMargin = 24.dpToPx()
        })

        swapTo(0, animated = false)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Entra com o app já aberto: as margens das barras já foram distribuídas
        ViewCompat.requestApplyInsets(this)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(finish)
    }

    // ---- Estado

    fun saveState() = Bundle().apply {
        putInt(PAGE, page)
        putIntArray(Q1_KEY, q1.toIntArray())
        putInt(Q2_KEY, q2)
        putInt(Q3_KEY, q3)
        putString(HOPE_KEY, hope)
    }

    fun restoreState(b: Bundle) {
        q1.clear()
        b.getIntArray(Q1_KEY)?.let { q1.addAll(it.toList()) }
        q2 = b.getInt(Q2_KEY, -1)
        q3 = b.getInt(Q3_KEY, -1)
        hope = b.getString(HOPE_KEY, "")
        swapTo(b.getInt(PAGE, 0).coerceIn(kinds.indices), animated = false)
    }

    /** Volta uma página guardando as respostas; na primeira não faz nada. Nunca deixa o gesto sair. */
    fun back(): Boolean {
        if (page > 0 && kinds[page] != Kind.FINALE) go(page - 1)
        return true
    }

    // ---- Navegação

    private fun go(to: Int) {
        if (busy || to !in kinds.indices || to == page) return
        swapTo(to, animated = !still)
    }

    private fun swapTo(to: Int, animated: Boolean) {
        val old = current
        if (kinds[page] == Kind.HOPE && old != null) {
            prefs.onboardingHope = hope.trim()
            hideKeyboard()
        }
        val forward = to >= page
        page = to
        val kind = kinds[to]
        if (kind == Kind.PAYWALL) Paywall.markShown(context)
        announcement = null
        val view = build(kind)
        current = view
        column.visibility = VISIBLE
        fullLayer.visibility = if (kind.full) VISIBLE else fullLayer.visibility
        (if (kind.full) fullLayer else content).addView(view, LayoutParams(M, M))
        if (!kind.full) updateChrome(kind, animated)
        announcement?.let { announceForAccessibility(it) }

        if (old == null || !animated) {
            old?.let(::removePage)
            settle(kind)
            return
        }
        busy = true
        val w = (if (width > 0) width else resources.displayMetrics.widthPixels).toFloat()
        val dir = (if (forward) 1f else -1f) * (if (rtl) -1f else 1f)
        val ease = DecelerateInterpolator()
        view.translationX = dir * w
        view.animate().translationX(0f).setDuration(SLIDE_MS).setInterpolator(ease).start()
        old.animate().translationX(-dir * w).setDuration(SLIDE_MS).setInterpolator(ease).withEndAction {
            busy = false
            removePage(old)
            settle(kind)
        }.start()
    }

    // A página de tela cheia cobre a coluna; sem ela por baixo, nada fica na leitura de tela
    private fun settle(kind: Kind) {
        column.visibility = if (kind.full) INVISIBLE else VISIBLE
        fullLayer.visibility = if (kind.full) VISIBLE else GONE
    }

    private fun removePage(v: View) {
        if (v is PauseView) v.dismiss() else (v.parent as? ViewGroup)?.removeView(v)
    }

    private fun updateChrome(kind: Kind, animated: Boolean) {
        backBtn.visibility = if (page == 0) INVISIBLE else VISIBLE
        val f = (page + 1f) / total
        if (animated) fillBar.animate().scaleX(f).setDuration(SLIDE_MS).setInterpolator(DecelerateInterpolator()).start()
        else fillBar.scaleX = f
        val hold = kind == Kind.COMMIT
        continueBtn.visibility = if (hold) GONE else VISIBLE
        holdBtn.visibility = if (hold) VISIBLE else GONE
        if (hold) holdBtn.reset()
        refreshContinue()
    }

    private fun refreshContinue() {
        val ok = when (kinds[page]) {
            Kind.Q1 -> q1.isNotEmpty()
            Kind.Q2 -> q2 >= 0
            Kind.Q3 -> q3 >= 0
            else -> true
        }
        continueBtn.alpha = if (ok) 1f else 0.4f
        continueBtn.isEnabled = ok
        continueBtn.isClickable = ok
    }

    private fun commit() {
        if (q3 >= 0) prefs.onboardingGoalMinutes = GOAL_MIN[q3]
        go(page + 1)
    }

    private fun hideKeyboard() {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(windowToken, 0)
        findFocus()?.clearFocus()
    }

    // ---- Páginas

    private fun build(kind: Kind): View = when (kind) {
        Kind.Q1 -> question(R.string.onboarding_q1, Q1_OPTS, true, { it in q1 }) { if (!q1.add(it)) q1.remove(it) }
        Kind.R1 -> {
            val multi = q1.size >= 3
            val i = q1.firstOrNull() ?: 0
            reaction(
                if (multi) LineArt.PHONE else R1_ART[i],
                if (multi) TextUtils.expandTemplate(context.getText(R.string.onboarding_r1_multi), q1.size.toString())
                else context.getText(R1_MSG[i]),
            )
        }
        Kind.Q2 -> question(R.string.onboarding_q2, Q2_OPTS, false, { it == q2 }) { q2 = it }
        Kind.R2 -> reaction(
            LineArt.HOURGLASS,
            TextUtils.expandTemplate(context.getText(R.string.onboarding_r2_title), days(Q2_HOURS[q2.coerceAtLeast(0)]).toString()),
            context.getText(R.string.onboarding_r2_sub),
        )
        Kind.Q3 -> question(R.string.onboarding_q3, Q3_OPTS, false, { it == q3 }) { q3 = it }
        Kind.R3 -> {
            val i = q3.coerceAtLeast(0)
            reaction(
                LineArt.LEAF,
                TextUtils.expandTemplate(
                    context.getText(R.string.onboarding_r3), context.getText(Q3_SHORT[i]), days(GOAL_H[i]).toString()
                ),
            )
        }
        Kind.COMMIT -> commitPage()
        Kind.R4 -> reaction(
            LineArt.CHECK,
            context.getText(R.string.onboarding_r4_title),
            context.getText(if (Edition.isLite) R.string.onboarding_r4_body_lite else R.string.onboarding_r4_body_full),
        )
        Kind.HOPE -> hopePage()
        Kind.DEMO -> PauseView(
            context, palette, context.getString(R.string.onboarding_demo_app), 12,
            onBack = { go(page + 1) }, onOpen = { go(page + 1) },
        )
        Kind.PAYWALL -> PaywallView(
            context, palette,
            onBuy = {
                Edition.openStore(context, Edition.FULL_PACKAGE)
                go(page + 1)
            },
            onClose = { go(page + 1) },
        )
        Kind.FINALE -> finale()
    }

    private fun days(hours: Double) = (hours * 365 / 24).roundToInt()

    private fun scroller(inner: LinearLayout) = ScrollView(context).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(inner, ViewGroup.LayoutParams(M, W))
    }

    private fun inner(center: Boolean) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = if (center) Gravity.CENTER else Gravity.TOP
        setPaddingRelative(32.dpToPx(), 8.dpToPx(), 32.dpToPx(), 16.dpToPx())
    }

    private fun title(text: CharSequence, size: Float, center: Boolean) = TextView(context).apply {
        this.text = text
        textSize = size
        gravity = if (center) Gravity.CENTER else Gravity.START
        setTextColor(palette.text)
        setLineSpacing(2.dpToPx().toFloat(), 1f)
        Look.applyFont(this, Constants.Font.NEWSREADER, 500, size)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
    }

    private fun question(
        titleRes: Int, options: IntArray, multi: Boolean, isOn: (Int) -> Boolean, pick: (Int) -> Unit,
    ): View {
        val box = inner(false)
        val text = context.getText(titleRes)
        announcement = text
        box.addView(title(text, 28f, false), LinearLayout.LayoutParams(M, W).apply { bottomMargin = 12.dpToPx() })
        val rows = options.map { TextView(context).apply { setText(it) } }
        rows.forEachIndexed { i, row ->
            styleRow(row, multi, isOn(i))
            row.setOnClickListener {
                pick(i)
                rows.forEachIndexed { j, r -> styleRow(r, multi, isOn(j)) }
                refreshContinue()
            }
            box.addView(row, LinearLayout.LayoutParams(M, W).apply { topMargin = 12.dpToPx() })
        }
        return scroller(box)
    }

    private fun styleRow(row: TextView, multi: Boolean, on: Boolean) {
        row.apply {
            textSize = 17f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = 56.dpToPx()
            compoundDrawablePadding = 12.dpToPx()
            setPaddingRelative(20.dpToPx(), 12.dpToPx(), 20.dpToPx(), 12.dpToPx())
            setTextColor(palette.text)
            Look.applyFont(this, Constants.Font.JAKARTA, 500)
            isSelected = on
            background = if (on) Look.rounded(ColorUtils.setAlphaComponent(palette.accent, 0x33), 16, palette.accent)
            else Look.rounded(ColorUtils.setAlphaComponent(palette.text, 0x0F), 16, ColorUtils.setAlphaComponent(palette.text, 0x26))
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, if (on) R.drawable.ic_check else 0, 0)
            TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(palette.accent))
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.isCheckable = true
                    info.isChecked = host.isSelected
                    info.className = if (multi) "android.widget.CheckBox" else "android.widget.RadioButton"
                }
            })
        }
    }

    private fun reaction(art: String, message: CharSequence, sub: CharSequence? = null): View {
        val box = inner(true)
        box.addView(LineArtView(context, art, palette.text), LinearLayout.LayoutParams(140.dpToPx(), 140.dpToPx()).apply {
            bottomMargin = 32.dpToPx()
        })
        val views = mutableListOf<View>(title(message, 26f, true).also {
            box.addView(it, LinearLayout.LayoutParams(M, W))
        })
        if (sub != null) views += TextView(context).apply {
            text = sub
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(palette.muted)
            setLineSpacing(4.dpToPx().toFloat(), 1f)
            Look.applyFont(this, Constants.Font.JAKARTA, 400)
            box.addView(this, LinearLayout.LayoutParams(M, W).apply { topMargin = 12.dpToPx() })
        }
        announcement = if (sub != null) "$message $sub" else message
        // A frase entra um instante depois de o desenho começar
        if (!still) views.forEach {
            it.alpha = 0f
            it.translationY = 12.dpToPx().toFloat()
            it.animate().alpha(1f).translationY(0f).setStartDelay(300).setDuration(450)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        return scroller(box)
    }

    private fun commitPage(): View {
        val box = inner(true)
        val head = TextView(context).apply {
            setText(R.string.onboarding_commit_title)
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(palette.muted)
            Look.applyFont(this, Constants.Font.JAKARTA, 600)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
        }
        box.addView(head, LinearLayout.LayoutParams(M, W).apply { bottomMargin = 16.dpToPx() })
        val goal = TextUtils.expandTemplate(context.getText(R.string.onboarding_commit_text), context.getText(Q3_SHORT[q3.coerceAtLeast(0)]))
        box.addView(title(goal, 34f, true), LinearLayout.LayoutParams(M, W))
        announcement = "${head.text}. $goal"
        return scroller(box)
    }

    private fun hopePage(): View {
        val box = inner(false)
        val text = context.getText(R.string.onboarding_hope_title)
        announcement = text
        box.addView(title(text, 28f, false), LinearLayout.LayoutParams(M, W).apply { bottomMargin = 20.dpToPx() })
        box.addView(EditText(context).apply {
            setText(hope)
            setHint(R.string.onboarding_hope_hint)
            textSize = 16f
            gravity = Gravity.TOP or Gravity.START
            minLines = 4
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(300))
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            Look.applyFont(this, Constants.Font.JAKARTA, 400)
            Look.tintTextInput(this, palette.accent)
            setPaddingRelative(20.dpToPx(), 16.dpToPx(), 20.dpToPx(), 16.dpToPx())
            background = Look.rounded(ColorUtils.setAlphaComponent(palette.text, 0x0F), 16, ColorUtils.setAlphaComponent(palette.text, 0x26))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { hope = s?.toString().orEmpty() }
            })
        }, LinearLayout.LayoutParams(M, W))
        return scroller(box)
    }

    private fun finale(): View {
        val box = FrameLayout(context).apply { setBackgroundColor(palette.bg) }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPaddingRelative(32.dpToPx(), 0, 32.dpToPx(), 0)
        }
        val eye = ClosingEyeView(context, palette.text)
        col.addView(eye, LinearLayout.LayoutParams(160.dpToPx(), 150.dpToPx()))
        val msg = title(context.getText(R.string.onboarding_finale), 26f, true).apply { alpha = 0f }
        col.addView(msg, LinearLayout.LayoutParams(M, W).apply { topMargin = 32.dpToPx() })
        box.addView(col, LayoutParams(M, M))
        eye.onFinished = {
            msg.animate().alpha(1f).setDuration(if (still) 0 else 500).start()
            announceForAccessibility(msg.text)
            postDelayed(finish, 1600)
        }
        box.doOnAttach { eye.play() }
        return box
    }

    /**
     * Botão de segurar: o preenchimento sobe em 1,5 s e volta se o dedo sair antes. O tempo vem do
     * relógio, não de animador, para não acabar na hora com as animações do sistema desligadas.
     * Com leitor de tela ligado, um toque normal já confirma.
     */
    @SuppressLint("ViewConstructor")
    private class HoldPill(context: Context, private val palette: Palette, private val onConfirm: () -> Unit) : View(context) {

        private val label = context.getString(R.string.onboarding_commit_hold)
        private val a11y = (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).isEnabled
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(palette.text, 0x26) }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = Look.spToPx(context, 17f)
            textAlign = Paint.Align.CENTER
            typeface = Look.typeface(context, Constants.Font.JAKARTA)
            isFakeBoldText = true
        }
        private val rect = RectF()
        private val clip = Path()
        private var progress = 0f
        private var holding = false
        private var done = false
        private var last = 0L

        private val frame = object : Runnable {
            override fun run() {
                val now = SystemClock.elapsedRealtime()
                val dt = (now - last).coerceIn(0, 100)
                last = now
                progress = (progress + if (holding) dt / HOLD_MS else -dt / BACK_MS).coerceIn(0f, 1f)
                invalidate()
                if (progress >= 1f) complete() else if (holding || progress > 0f) postOnAnimation(this)
            }
        }

        init {
            isClickable = true
            contentDescription = if (a11y) "$label. ${context.getString(R.string.onboarding_commit_hold_a11y)}" else label
        }

        fun reset() {
            removeCallbacks(frame)
            progress = 0f
            holding = false
            done = false
            invalidate()
        }

        private fun complete() {
            if (done) return
            done = true
            holding = false
            performHapticFeedback(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
                else HapticFeedbackConstants.LONG_PRESS
            )
            onConfirm()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (done) return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    holding = e.actionMasked == MotionEvent.ACTION_DOWN
                    if (holding) parent?.requestDisallowInterceptTouchEvent(true)
                    last = SystemClock.elapsedRealtime()
                    removeCallbacks(frame)
                    postOnAnimation(frame)
                }
            }
            return true
        }

        // O toque do leitor de tela chega como clique, não como segurar
        override fun performClick(): Boolean {
            if (a11y && !done) {
                progress = 1f
                invalidate()
                complete()
            }
            return super.performClick()
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            removeCallbacks(frame)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val r = h / 2
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, trackPaint)
            val fillW = w * progress
            val y = h / 2 - (textPaint.descent() + textPaint.ascent()) / 2
            canvas.save()
            clip.reset()
            clip.addRoundRect(rect, r, r, Path.Direction.CW)
            canvas.clipPath(clip)
            canvas.drawRect(0f, 0f, fillW, h, fillPaint)
            canvas.save()
            canvas.clipRect(0f, 0f, fillW, h)
            textPaint.color = palette.accentInk
            canvas.drawText(label, w / 2, y, textPaint)
            canvas.restore()
            canvas.clipRect(fillW, 0f, w, h)
            textPaint.color = palette.text
            canvas.drawText(label, w / 2, y, textPaint)
            canvas.restore()
        }

        private companion object {
            const val HOLD_MS = 1500f
            const val BACK_MS = 300f
        }
    }

    private companion object {
        const val M = ViewGroup.LayoutParams.MATCH_PARENT
        const val W = ViewGroup.LayoutParams.WRAP_CONTENT
        const val SLIDE_MS = 320L

        const val PAGE = "page"
        const val Q1_KEY = "q1"
        const val Q2_KEY = "q2"
        const val Q3_KEY = "q3"
        const val HOPE_KEY = "hope"

        val Q1_OPTS = intArrayOf(
            R.string.onboarding_q1_a, R.string.onboarding_q1_b, R.string.onboarding_q1_c,
            R.string.onboarding_q1_d, R.string.onboarding_q1_e,
        )
        val R1_MSG = intArrayOf(
            R.string.onboarding_r1_a, R.string.onboarding_r1_b, R.string.onboarding_r1_c,
            R.string.onboarding_r1_d, R.string.onboarding_r1_e,
        )
        val R1_ART = arrayOf(LineArt.PHONE, LineArt.SOCIAL, LineArt.BELL, LineArt.MOON, LineArt.LEAF)
        val Q2_OPTS = intArrayOf(
            R.string.onboarding_q2_1, R.string.onboarding_q2_2, R.string.onboarding_q2_3, R.string.onboarding_q2_4,
        )
        val Q2_HOURS = doubleArrayOf(1.5, 3.0, 5.0, 7.0)
        val Q3_OPTS = intArrayOf(R.string.onboarding_q3_1, R.string.onboarding_q3_2, R.string.onboarding_q3_3)
        val Q3_SHORT = intArrayOf(R.string.onboarding_q3_short_1, R.string.onboarding_q3_short_2, R.string.onboarding_q3_short_3)
        val GOAL_H = doubleArrayOf(0.5, 1.0, 2.0)
        val GOAL_MIN = intArrayOf(30, 60, 120)
    }
}
