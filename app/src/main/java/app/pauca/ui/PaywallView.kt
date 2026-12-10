package app.pauca.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import app.pauca.R
import app.pauca.data.Constants
import app.pauca.data.Palette
import app.pauca.helper.dpToPx
import app.pauca.helper.isSystemAnimationsDisabled

/**
 * Convite de tela cheia para comprar o Pauca, só no Lite. Rola o texto; o botão de compra
 * fica fixo embaixo.
 */
@SuppressLint("ViewConstructor")
class PaywallView(
    context: Context,
    private val palette: Palette,
    private val onBuy: () -> Unit,
    private val onClose: () -> Unit,
) : FrameLayout(context) {

    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(32.dpToPx(), 8.dpToPx(), 32.dpToPx(), 24.dpToPx())
    }

    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false

    // Com as animações do sistema desligadas, mostra só o primeiro quadro
    private val still = context.isSystemAnimationsDisabled()
    private var lightIcons = false
    private var covered = false

    private val textureListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
            val sf = Surface(st)
            surface = sf
            try {
                // No Pauca pago o arquivo é um vazio só para compilar; lá o convite nunca aparece
                val uri = Uri.parse("android.resource://${context.packageName}/${R.raw.paywall_hero}")
                player = MediaPlayer().apply {
                    setDataSource(context, uri)
                    setSurface(sf)
                    isLooping = true
                    setVolume(0f, 0f)
                    setOnPreparedListener { prepared = true; if (!still) it.start() else it.seekTo(0) }
                    prepareAsync()
                }
            } catch (_: Exception) {
                // Sem vídeo, o topo fica na cor da página; nunca derruba o launcher
                releasePlayer()
            }
        }

        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}

        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
            releasePlayer()
            return true
        }

        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
    }

    init {
        setBackgroundColor(palette.bg)
        isClickable = true
        isFocusable = true

        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(root, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val scroll = ScrollView(context).apply { isFillViewport = false }
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Vídeo decorativo, sempre 3:2 como o arquivo, por baixo da barra de status
        val hero = object : FrameLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val w = MeasureSpec.getSize(widthMeasureSpec)
                super.onMeasure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(w * 2 / 3, MeasureSpec.EXACTLY),
                )
            }
        }.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        hero.addView(TextureView(context).apply { surfaceTextureListener = textureListener },
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Escurece o topo para os ícones e o botão de fechar lerem sobre imagem clara
        hero.addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x73000000, 0x00000000))
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 112.dpToPx(), Gravity.TOP))
        // Termina na cor da página, não em cinza
        hero.addView(View(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(ColorUtils.setAlphaComponent(palette.bg, 0), palette.bg),
            )
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 112.dpToPx(), Gravity.BOTTOM))
        content.addView(hero, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(column, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        heading(R.string.paywall_title, 34f, 4, palette.accent)
        body(R.string.paywall_subtitle, 16f, 12, lineSpacing = 4)
        body(R.string.paywall_stat_source, 12f, 6)

        val benefits = intArrayOf(
            R.string.paywall_benefit_1_title, R.string.paywall_benefit_1_body,
            R.string.paywall_benefit_2_title, R.string.paywall_benefit_2_body,
            R.string.paywall_benefit_3_title, R.string.paywall_benefit_3_body,
            R.string.paywall_benefit_4_title, R.string.paywall_benefit_4_body,
        )
        for (i in benefits.indices step 2) {
            label(benefits[i], 17f, 700, if (i == 0) 28 else 20)
            body(benefits[i + 1], 15f, 4)
        }

        // Uma linha marca a passagem dos títulos em negrito para os serifados
        column.addView(View(context).apply { setBackgroundColor(ColorUtils.setAlphaComponent(palette.muted, 0x33)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { topMargin = 32.dpToPx() })
        heading(R.string.paywall_price_title, 22f, 32)
        body(R.string.paywall_price_body, 15f, 8)

        heading(R.string.paywall_reviews_title, 22f, 32)
        val reviews = intArrayOf(
            R.string.paywall_review_1, R.string.paywall_review_1_source,
            R.string.paywall_review_2, R.string.paywall_review_2_source,
            R.string.paywall_review_3, R.string.paywall_review_3_source,
        )
        for (i in reviews.indices step 2) {
            val quote = context.getString(reviews[i])
            val source = context.getString(reviews[i + 1])
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = Look.rounded(ColorUtils.setAlphaComponent(palette.text, 0x0D), 16)
                setPadding(16.dpToPx(), 16.dpToPx(), 16.dpToPx(), 16.dpToPx())
                // Um nó só para o leitor de tela: citação e fonte juntas
                isFocusable = true
                contentDescription = "$quote. $source"
            }
            card.addView(TextView(context).apply {
                text = quote
                textSize = 16f
                setTextColor(palette.text)
                setLineSpacing(3.dpToPx().toFloat(), 1f)
                Look.applyFont(this, Constants.Font.JAKARTA, 400)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            card.addView(TextView(context).apply {
                text = source
                textSize = 13f
                setTextColor(palette.muted)
                Look.applyFont(this, Constants.Font.JAKARTA, 400)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 8.dpToPx()
            })
            column.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (if (i == 0) 16 else 12).dpToPx()
            })
        }

        heading(R.string.paywall_faq_title, 22f, 32)
        val faq = intArrayOf(
            R.string.paywall_faq_1_q, R.string.paywall_faq_1_a,
            R.string.paywall_faq_2_q, R.string.paywall_faq_2_a,
            R.string.paywall_faq_3_q, R.string.paywall_faq_3_a,
            R.string.paywall_faq_4_q, R.string.paywall_faq_4_a,
        )
        for (i in faq.indices step 2) {
            label(faq[i], 16f, 500, if (i == 0) 12 else 16)
            body(faq[i + 1], 15f, 4)
        }

        // Barra fixa: não rola, para o botão estar sempre à mão
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
            setPaddingRelative(32.dpToPx(), 16.dpToPx(), 32.dpToPx(), 8.dpToPx())
        }
        root.addView(View(context).apply { setBackgroundColor(ColorUtils.setAlphaComponent(palette.muted, 0x22)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        bar.addView(TextView(context).apply {
            setText(R.string.paywall_cta)
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(palette.accentInk)
            Look.applyFont(this, Constants.Font.JAKARTA, 700)
            background = Look.pressable(palette.accent, 28, palette.accentInk)
            setOnClickListener { onBuy() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 56.dpToPx()))

        bar.addView(TextView(context).apply {
            setText(R.string.paywall_cta_note)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(palette.muted)
            Look.applyFont(this, Constants.Font.JAKARTA, 400)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 8.dpToPx()
        })

        bar.addView(TextView(context).apply {
            setText(R.string.rate_later)
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(palette.muted)
            Look.applyFont(this, Constants.Font.JAKARTA, 500)
            background = Look.pressable(0, 24, palette.text)
            setOnClickListener { onClose() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 48.dpToPx()).apply {
            topMargin = 4.dpToPx()
        })

        // Sem isto o texto rolaria por baixo do relógio e dos ícones da barra de status
        val backdrop = View(context).apply {
            setBackgroundColor(palette.bg)
            alpha = 0f
        }
        addView(backdrop, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.TOP))
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            val edge = hero.height - backdrop.height
            val nowCovered = edge <= 0 || y >= edge
            backdrop.alpha = if (edge > 0) (y.toFloat() / edge).coerceIn(0f, 1f) else 1f
            // Sobre a página os ícones seguem a cor dela (o tema do app segue o modo escuro do sistema,
            // não o tema do Pauca); sobre o vídeo ficam claros
            if (nowCovered != covered) {
                covered = nowCovered
                icons(covered && ColorUtils.calculateLuminance(palette.bg) > 0.5)
            }
        }

        // Topo para o fundo da barra de status, base para a barra
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            backdrop.updateLayoutParams { height = bars.top }
            bar.updatePadding(bottom = 8.dpToPx() + bars.bottom)
            insets
        }
    }

    private fun releasePlayer() {
        prepared = false
        player?.release()
        player = null
        surface?.release()
        surface = null
    }

    // Não decodifica em segundo plano enquanto a Play Store está aberta
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            if (prepared && !still) player?.start()
        } else {
            player?.pause()
        }
    }

    // Entra com o app já aberto: as margens das barras já foram distribuídas e é preciso pedir de novo.
    // O anúncio também só funciona depois de entrar na tela.
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
        // Sobre o vídeo, os ícones da barra de status precisam ser claros
        (context as? Activity)?.window?.let {
            lightIcons = WindowCompat.getInsetsController(it, this).isAppearanceLightStatusBars
        }
        icons(false)
        announceForAccessibility(context.getString(R.string.paywall_title))
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        icons(lightIcons)
    }

    private fun icons(light: Boolean) {
        (context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, this).isAppearanceLightStatusBars = light }
    }

    private fun add(tv: TextView, top: Int) = column.addView(
        tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = top.dpToPx()
        }
    )

    private fun heading(res: Int, size: Float, top: Int, color: Int = palette.text) = add(TextView(context).apply {
        setText(res)
        textSize = size
        setTextColor(color)
        setLineSpacing(2.dpToPx().toFloat(), 1f)
        Look.applyFont(this, Constants.Font.NEWSREADER, 500, size)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
    }, top)

    private fun label(res: Int, size: Float, weight: Int, top: Int) = add(TextView(context).apply {
        setText(res)
        textSize = size
        setTextColor(palette.text)
        Look.applyFont(this, Constants.Font.JAKARTA, weight)
    }, top)

    private fun body(res: Int, size: Float, top: Int, lineSpacing: Int = 3) = add(TextView(context).apply {
        setText(res)
        textSize = size
        setTextColor(palette.muted)
        setLineSpacing(lineSpacing.dpToPx().toFloat(), 1f)
        Look.applyFont(this, Constants.Font.JAKARTA, 400)
    }, top)

    /** Some em 200 ms e sai da tela; não decide nada sobre o app. */
    fun dismiss() {
        animate().cancel()
        animate().alpha(0f).setDuration(200).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start()
    }
}
