package app.pauca.ui

import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.graphics.PathParser
import app.pauca.helper.dpToPx
import app.pauca.helper.isSystemAnimationsDisabled
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Desenhos de traço grosso num espaço de 48×48, usados nas páginas de reação do onboarding. */
object LineArt {
    const val PHONE = "M16,6h16a3,3 0 0 1 3,3v30a3,3 0 0 1 -3,3h-16a3,3 0 0 1 -3,-3v-30a3,3 0 0 1 3,-3z M21,11h6"
    const val SOCIAL = "M10,10h28a3,3 0 0 1 3,3v16a3,3 0 0 1 -3,3h-14l-8,7v-7h-6a3,3 0 0 1 -3,-3v-16a3,3 0 0 1 3,-3z " +
        "M24,26c-6,-4 -7,-6 -7,-8.5a3.5,3.5 0 0 1 7,-1a3.5,3.5 0 0 1 7,1c0,2.5 -1,4.5 -7,8.5z"
    const val BELL = "M24,7v3 M14,32c2,-3 3,-6 3,-12a7,7 0 0 1 14,0c0,6 1,9 3,12z M20,36a4,4 0 0 0 8,0"
    const val MOON = "M42,25.6A18,18 0 1 1 22.4,6A14,14 0 0 0 42,25.6z"
    const val HOURGLASS = "M13,7h22 M13,41h22 M16,7c0,9 6,12 8,17c-2,5 -8,8 -8,17 M32,7c0,9 -6,12 -8,17c2,5 8,8 8,17 M20,37h8"
    const val LEAF = "M10,38C10,20 22,9 40,8c0,18 -10,30 -30,30z M14,34C20,26 26,20 33,15 M10,38l-4,4"
    const val CHECK = "M6,24a18,18 0 1 0 36,0a18,18 0 1 0 -36,0 M16,25l6,6l11,-12"
}

/**
 * Pictograma que se desenha sozinho (1,4 s) e depois flutua devagar. Só enfeita:
 * fica fora da leitura de tela. Com animações do sistema desligadas, aparece pronto e parado.
 */
@SuppressLint("ViewConstructor")
class LineArtView(context: Context, pathData: String, private val ink: Int) : View(context) {

    private val path = PathParser.createPathFromPathData(pathData) ?: Path()
    private val measure = PathMeasure(path, false)
    private val lengths = ArrayList<Float>().also {
        measure.setPath(path, false)
        do { it.add(measure.length) } while (measure.nextContour())
    }
    private val total = lengths.sum()
    private val still = context.isSystemAnimationsDisabled()
    private val part = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ink
    }
    private var progress = if (still) 1f else 0f
    private var drawIn: ValueAnimator? = null
    private var float: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (still) return
        drawIn = ValueAnimator.ofFloat(progress, 1f).apply {
            duration = 1400
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
        float = ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
            duration = 3200
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            val amp = 4.dpToPx().toFloat()
            addUpdateListener { translationY = sin(it.animatedValue as Float) * amp }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        drawIn?.cancel()
        float?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        val scale = min(width, height) / VIEWPORT
        canvas.translate((width - VIEWPORT * scale) / 2, (height - VIEWPORT * scale) / 2)
        canvas.scale(scale, scale)
        // Contornos em sequência: cada um gasta uma fatia do progresso proporcional ao seu tamanho
        var left = total * progress
        measure.setPath(path, false)
        for (len in lengths) {
            if (left <= 0f) break
            part.reset()
            measure.getSegment(0f, min(len, left), part, true)
            canvas.drawPath(part, paint)
            left -= len
            measure.nextContour()
        }
    }

    private companion object {
        const val VIEWPORT = 48f
        const val STROKE = 3f
    }
}

/**
 * Olho que fecha até virar a marca do Pauca (espaço 512 do ícone) e então desenha os cílios.
 * A pálpebra de cima desce até cair exatamente sobre a de baixo; a pupila some no caminho.
 */
@SuppressLint("ViewConstructor")
class ClosingEyeView(context: Context, private val ink: Int) : View(context) {

    private val still = context.isSystemAnimationsDisabled()
    private val lashes = PathParser.createPathFromPathData("M166,290l-26,40 M256,318v48 M346,290l26,40") ?: Path()
    private val lashMeasure = PathMeasure()
    private val lashLengths = ArrayList<Float>().also {
        lashMeasure.setPath(lashes, false)
        do { it.add(lashMeasure.length) } while (lashMeasure.nextContour())
    }
    private val lid = Path()
    private val part = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 34f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ink
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private var close = if (still) 1f else 0f
    private var lashProgress = if (still) 1f else 0f
    private var animator: AnimatorSet? = null

    /** Chamado quando o último cílio termina (na hora, com animações desligadas). */
    var onFinished: (() -> Unit)? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun play() {
        if (still) {
            onFinished?.invoke()
            return
        }
        animator?.cancel()
        val closing = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { close = it.animatedValue as Float; invalidate() }
        }
        val drawing = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 500
            addUpdateListener { lashProgress = it.animatedValue as Float; invalidate() }
        }
        animator = AnimatorSet().apply {
            playSequentially(closing, drawing)
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var canceled = false
                override fun onAnimationCancel(a: android.animation.Animator) { canceled = true }
                override fun onAnimationEnd(a: android.animation.Animator) { if (!canceled) onFinished?.invoke() }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
    }

    // Pálpebra aberta (x, y de cada ponto de controle) e a de baixo, que é a curva da marca
    private fun lerp(a: Float, b: Float) = a + (b - a) * close

    override fun onDraw(canvas: Canvas) {
        val scale = min(width / BOX_W, height / BOX_H)
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale, scale)
        canvas.translate(-BOX_CX, -BOX_CY)

        lid.reset()
        lid.moveTo(132f, 226f)
        lid.cubicTo(172f, 288f, 216f, 316f, 256f, 316f)
        lid.cubicTo(296f, 316f, 340f, 288f, 380f, 226f)
        canvas.drawPath(lid, paint)

        lid.reset()
        lid.moveTo(132f, 226f)
        lid.cubicTo(172f, lerp(164f, 288f), 216f, lerp(136f, 316f), 256f, lerp(136f, 316f))
        lid.cubicTo(296f, lerp(136f, 316f), 340f, lerp(164f, 288f), 380f, 226f)
        canvas.drawPath(lid, paint)

        val r = 44f * max(0f, 1f - close / 0.6f)
        if (r > 0f) canvas.drawCircle(256f, 226f, r, fill)

        if (lashProgress > 0f) {
            lashMeasure.setPath(lashes, false)
            for (len in lashLengths) {
                part.reset()
                lashMeasure.getSegment(0f, len * lashProgress, part, true)
                canvas.drawPath(part, paint)
                lashMeasure.nextContour()
            }
        }
    }

    private companion object {
        // Caixa do desenho com o traço: x 115..397, y 119..383
        const val BOX_W = 282f
        const val BOX_H = 264f
        const val BOX_CX = 256f
        const val BOX_CY = 251f
    }
}
