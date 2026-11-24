package com.example.rastro.av2

import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.rastro.TelaRastroActivity
import com.example.rastro.service.EstadoRastro
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Seta até o último SOS recebido, para quem vai socorrer (AV2, IMU completa).
 *   α = β − (ψ + D)
 * α: ângulo da seta na tela; β: azimute da posição local até o SOS; ψ: rumo magnético do aparelho
 * (vetor de rotação); D: declinação magnética local (GeomagneticField). O GNSS não dá ψ: ele só informa
 * a direção do deslocamento, e só com o aparelho em movimento.
 * Abre com toque longo no cartão do SOS da tela principal, ou pelo painel AV2.
 */
class SetaSosActivity : TelaRastroActivity() {
    private lateinit var seta: SetaView
    private lateinit var distancia: TextView
    private lateinit var detalhes: TextView
    private lateinit var bussola: Bussola
    private var rumo = Double.NaN
    private var incerteza: Double? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val raiz = ScrollView(this).apply { id = View.generateViewId() }
        val coluna = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (32 * d).toInt()) }
        raiz.addView(coluna)
        coluna.addView(TextView(this).apply { text = "Direção até o último SOS"; textSize = 20f; setTypeface(typeface, Typeface.BOLD) })
        coluna.addView(TextView(this).apply { text = "Segure o aparelho na horizontal, com a tela para cima, longe de metais."; textSize = 13f })
        seta = SetaView(this)
        coluna.addView(seta, LinearLayout.LayoutParams((260 * d).toInt(), (260 * d).toInt()).apply { topMargin = (16 * d).toInt() })
        distancia = TextView(this).apply { textSize = 28f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER }
        coluna.addView(distancia)
        detalhes = TextView(this).apply { textSize = 13f; typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        coluna.addView(detalhes)
        coluna.addView(Button(this).apply { text = "Voltar"; setAllCaps(false); setOnClickListener { finish() } })
        setContentView(raiz)
        aplicarInsets(raiz.id)
        bussola = Bussola(this) { r, inc -> rumo = r; incerteza = inc; atualizar() }
    }

    override fun onResume() { super.onResume(); bussola.iniciar(); atualizar() }
    override fun onPause() { bussola.parar(); super.onPause() }

    override fun renderizar(estado: EstadoRastro) { atualizar() }

    private fun atualizar() {
        if (!::seta.isInitialized) return
        val sos = estadoAtual.ultimoSos?.mensagem
        val alvo = sos?.localizacao
        val local = estadoAtual.posicaoLocal
        if (alvo == null || local == null) {
            seta.anguloRad = Double.NaN
            distancia.text = "—"
            detalhes.text = when {
                sos == null -> "Nenhum SOS recebido nesta sessão."
                alvo == null -> "O SOS de ${sos.nomeOrigem ?: sos.origem.take(8)} não trouxe posição."
                else -> "Aguardando a posição deste aparelho (GNSS)."
            }
            return
        }
        val r = CalculoSeta.calcular(local.posicao.latitude, local.posicao.longitude, alvo.latitude, alvo.longitude,
            if (rumo.isNaN()) 0.0 else rumo, System.currentTimeMillis())
        seta.anguloRad = if (rumo.isNaN()) Double.NaN else r.anguloRad
        distancia.text = CalculoSeta.distanciaTexto(r.distanciaM)
        val idade = local.idade(SystemClock.elapsedRealtime()) / 1000
        detalhes.text = buildString {
            appendLine("SOS de ${sos.nomeOrigem ?: sos.origem.take(8)}")
            appendLine(String.format(Locale.ROOT, "azimute até o SOS (β)   %5.0f°", Math.toDegrees(r.azimuteRad)))
            if (rumo.isNaN()) appendLine("rumo do aparelho (ψ)    sem vetor de rotação")
            else appendLine(String.format(Locale.ROOT, "rumo do aparelho (ψ)    %5.0f°%s", (Math.toDegrees(rumo) + 360) % 360,
                incerteza?.let { String.format(Locale.ROOT, "  ±%.0f°", Math.toDegrees(it)) } ?: ""))
            appendLine(String.format(Locale.ROOT, "declinação local (D)    %5.1f°", Math.toDegrees(r.declinacaoRad)))
            appendLine(String.format(Locale.ROOT, "seta α = β − (ψ + D)    %5.0f°", Math.toDegrees(r.anguloRad)))
            appendLine("precisão deste aparelho: ${local.posicao.precisaoMetros?.roundToInt()?.let { "$it m" } ?: "?"} · fixo de $idade s")
            append("precisão do SOS: ${alvo.precisaoMetros?.roundToInt()?.let { "$it m" } ?: "?"}")
            if (!bussola.disponivel) append("\nEste aparelho não tem vetor de rotação: a seta não pode ser orientada.")
        }
    }
}
