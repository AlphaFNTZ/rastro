package com.example.rastro.av2

import com.example.rastro.av1.DetectorErroGrosseiro
import com.example.rastro.av1.Estatistica
import com.example.rastro.av1.Janelas
import com.example.rastro.av1.Matriz
import com.example.rastro.av1.RegistroFix
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Registro do giroscópio, uma linha por segundo.
 * @property tempoNs carimbo do sensor (base elapsedRealtimeNanos, a mesma dos fixos GNSS) da última amostra integrada.
 * @property giroTotalRad giro em torno da vertical integrado desde o início da sessão (positivo = horário, como o rumo).
 * @property rumoMagneticoRad rumo do aparelho pelo vetor de rotação; NaN sem leitura.
 * @property emMovimento estado do acelerômetro no mesmo segundo; null = desconhecido.
 */
object GiroCsv {
    const val CABECALHO = "tempo_sensor_ns,giro_total_rad,rumo_magnetico_rad,amostras,acuracia,em_movimento"
    data class Linha(val tempoNs: Long, val giroTotalRad: Double, val rumoMagneticoRad: Double, val amostras: Int, val acuracia: Int, val emMovimento: Boolean?)

    fun linha(l: Linha): String = String.format(Locale.ROOT, "%d,%.6f,%s,%d,%d,%s", l.tempoNs, l.giroTotalRad,
        if (l.rumoMagneticoRad.isNaN()) "" else String.format(Locale.ROOT, "%.4f", l.rumoMagneticoRad), l.amostras, l.acuracia,
        when (l.emMovimento) { true -> "1"; false -> "0"; else -> "" })

    fun ler(texto: String): List<Linha> = texto.lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("tempo_sensor_ns") }
        .mapNotNull { l -> l.split(',').takeIf { it.size == 6 }?.let { c -> runCatching {
            Linha(c[0].toLong(), c[1].toDouble(), c[2].toDoubleOrNull() ?: Double.NaN, c[3].toInt(), c[4].toInt(),
                when (c[5]) { "1" -> true; "0" -> false; else -> null })
        }.getOrNull() } }.sortedBy { it.tempoNs }.toList()
}

/**
 * Calibração estática do giroscópio, a partir de incrementos de ~1 s com o aparelho PARADO.
 * Ruído branco na taxa de giro faz o ângulo integrado em Δt ter desvio σ₁ₛ·√Δt.
 * @property viesRadS média da taxa medida parado (o que o giroscópio "acha" que gira sem girar).
 * @property sigma1sRad desvio do incremento de 1 s depois de tirar o viés.
 * @property incrementos1s os incrementos normalizados para 1 s, para o histograma contra a curva normal.
 */
class CalibracaoGiro(val amostras: Int, val viesRadS: Double, val sigma1sRad: Double, val incrementos1s: DoubleArray) {
    fun sigma(dtS: Double): Double = sigma1sRad * sqrt(dtS.coerceAtLeast(0.0))

    companion object {
        /** Usa pares de linhas consecutivas paradas (em_movimento = 0) com 0,5 s ≤ Δt ≤ 2 s. Precisa de pelo menos 30. */
        fun calibrar(linhas: List<GiroCsv.Linha>): CalibracaoGiro? {
            val taxas = ArrayList<Double>(); val dts = ArrayList<Double>()
            for (i in 1 until linhas.size) {
                val a = linhas[i - 1]; val b = linhas[i]
                if (a.emMovimento != false || b.emMovimento != false) continue
                val dt = (b.tempoNs - a.tempoNs) / 1e9
                if (dt < 0.5 || dt > 2.0) continue
                taxas.add((b.giroTotalRad - a.giroTotalRad) / dt); dts.add(dt)
            }
            if (taxas.size < 30) return null
            val vies = taxas.average()
            val inc = DoubleArray(taxas.size) { (taxas[it] - vies) * sqrt(dts[it]) }
            return CalibracaoGiro(taxas.size, vies, Estatistica.desvioPadrao(inc), inc)
        }
    }
}

/**
 * Reconciliação do rumo do GNSS com o giroscópio. Para cada par de fixos consecutivos:
 *   θ(k+1) − θ(k) − Δψₖ = 0
 * θ(k): rumo do fixo k pelo GNSS (rad), com σ da acurácia de rumo que o Android informa (68%, 1σ);
 * Δψₖ: giro medido pelo giroscópio entre os dois fixos (rad), já sem o viés da calibração, com σ = σ₁ₛ·√Δt.
 * A restrição é linear nas medidas: mesma solução de mínimos quadrados ponderados da AV1,
 *   ŷ = y − ΣAᵀ(AΣAᵀ)⁻¹Ay,
 * e o mesmo teste de medida com limiar de Šidák para localizar erro grosseiro (aqui, um rumo do GNSS
 * ruim numa curva ou parado). Medida eliminada não sai do vetor: recebe variância enorme e passa a ser
 * estimada pelas vizinhas e pelo giroscópio.
 *
 * Fixos sem rumo ou abaixo de [velocidadeMinimaMps] entram com rumo desconhecido (variância enorme):
 * parado, o GNSS não sabe para onde o aparelho aponta, e o giroscópio continua sabendo quanto girou.
 */
class ReconciliadorRumo(
    val calibracao: CalibracaoGiro,
    val velocidadeMinimaMps: Double = 0.8,
    val alfa: Double = 0.05,
    val maxEliminacoes: Int = 2,
    val maxLacunaGiroS: Double = 3.0
) {
    data class Resultado(
        val rumoMedidoRad: DoubleArray, val rumoReconciliadoRad: DoubleArray, val sigmaAntesRad: DoubleArray, val sigmaDepoisRad: DoubleArray,
        val giroRad: DoubleArray, val residuosAntesRad: DoubleArray, val gama: Double, val limiarGama: Double,
        val rumoConhecido: BooleanArray, val eliminadosGnss: List<Int>, val eliminadosGiro: List<Int>
    ) {
        val rmsResiduoAntesRad: Double get() = Estatistica.rms(residuosAntesRad)
    }

    /** Giro total interpolado no instante [t] (ns); null se [t] cai fora do registro ou numa lacuna maior que [maxLacunaGiroS]. */
    fun giroEm(giro: List<GiroCsv.Linha>, t: Long): Double? {
        if (giro.isEmpty() || t < giro.first().tempoNs || t > giro.last().tempoNs) return null
        var lo = 0; var hi = giro.size - 1
        while (hi - lo > 1) { val m = (lo + hi) / 2; if (giro[m].tempoNs <= t) lo = m else hi = m }
        val a = giro[lo]; val b = giro[hi]
        if (b.tempoNs == a.tempoNs) return a.giroTotalRad
        if ((b.tempoNs - a.tempoNs) / 1e9 > maxLacunaGiroS) return null
        return a.giroTotalRad + (b.giroTotalRad - a.giroTotalRad) * (t - a.tempoNs).toDouble() / (b.tempoNs - a.tempoNs)
    }

    fun reconciliar(janela: List<RegistroFix>, giro: List<GiroCsv.Linha>): Resultado? {
        val n = janela.size
        if (n < 3) return null
        val g0 = janela.map { giroEm(giro, it.tempoMonotonicoNs) ?: return null }
        val m = n - 1
        val conhecido = BooleanArray(n) { k -> janela[k].let { f -> f.rumoGraus != null && (f.acuraciaRumoGraus ?: 0.0) > 0 && (f.velocidadeMps ?: 0.0) >= velocidadeMinimaMps } }
        if (conhecido.count { it } < 2) return null
        val theta = DoubleArray(n) { k -> if (conhecido[k]) Math.toRadians(janela[k].rumoGraus!!) else 0.0 }
        val sigTheta = DoubleArray(n) { k -> if (conhecido[k]) Math.toRadians(janela[k].acuraciaRumoGraus!!) else DESCONHECIDO }
        val dt = DoubleArray(m) { k -> (janela[k + 1].tempoMonotonicoNs - janela[k].tempoMonotonicoNs) / 1e9 }
        val g = DoubleArray(m) { k -> g0[k + 1] - g0[k] - calibracao.viesRadS * dt[k] }
        val sigG = DoubleArray(m) { k -> calibracao.sigma(dt[k]).coerceAtLeast(1e-4) }
        // Resíduo com o salto 359° → 1° desfeito: a diferença de rumo é tomada no intervalo (−π, π].
        val r = DoubleArray(m) { k -> Orientacao.normalizar(theta[k + 1] - theta[k]) - g[k] }
        val variancia = DoubleArray(n + m) { j -> if (j < n) sigTheta[j] * sigTheta[j] else sigG[j - n] * sigG[j - n] }
        val a = Matriz.Construtor(m, n + m).apply { for (k in 0 until m) { this[k, k] = -1.0; this[k, k + 1] = 1.0; this[k, n + k] = -1.0 } }.construir()
        val at = a.transposta()
        val eliminadosGnss = ArrayList<Int>(); val eliminadosGiro = ArrayList<Int>()
        var gamaInicial = Double.NaN
        while (true) {
            val s = Matriz.Construtor(n + m, n + m).apply { for (j in 0 until n + m) this[j, j] = variancia[j] }.construir()
            val sat = s * at
            val vinv = (a * sat).inversa()
            val lambda = vinv * r
            val ajuste = sat * lambda
            val w = sat * vinv * sat.transposta()
            val gama = r.indices.sumOf { r[it] * lambda[it] }
            if (gamaInicial.isNaN()) gamaInicial = gama
            // Teste de medida só nas medidas ainda confiáveis.
            val limiar = Estatistica.limiarSidak(alfa, n + m)
            var jMax = -1; var zMax = 0.0
            for (j in 0 until n + m) {
                if (variancia[j] >= DESCONHECIDO * DESCONHECIDO * 0.5) continue
                val wjj = w[j, j]
                if (wjj <= 1e-15) continue
                val z = abs(ajuste[j]) / sqrt(wjj)
                if (z > zMax) { zMax = z; jMax = j }
            }
            if (jMax >= 0 && zMax > limiar && eliminadosGnss.size + eliminadosGiro.size < maxEliminacoes) {
                if (jMax < n) eliminadosGnss.add(jMax) else eliminadosGiro.add(jMax - n)
                variancia[jMax] = DESCONHECIDO * DESCONHECIDO
                continue
            }
            val thetaRec = DoubleArray(n) { k -> ((theta[k] - ajuste[k]) % (2 * PI) + 2 * PI) % (2 * PI) }
            val sigDepois = DoubleArray(n) { k -> sqrt((variancia[k] - w[k, k]).coerceAtLeast(0.0)) }
            return Resultado(theta, thetaRec, sigTheta, sigDepois, g, r, gamaInicial, Estatistica.quantilQuiQuadrado(1 - alfa, m),
                conhecido, eliminadosGnss.toList(), eliminadosGiro.toList())
        }
    }

    companion object {
        /** σ (rad) de uma medida desconhecida ou eliminada: grande o bastante para não pesar, pequeno o bastante para não perder precisão. */
        const val DESCONHECIDO = 100.0
    }
}

/**
 * Efeito do rumo reconciliado sobre a reconciliação de posição da AV1, nas mesmas janelas reais:
 * os fixos com rumo conhecido recebem θ̂ e σ̂ no lugar do rumo e da acurácia do GNSS.
 * @property eliminadosAntes, eliminadosDepois fixos retirados pelo detector da AV1 sem e com o rumo reconciliado.
 *   Nada foi injetado: toda eliminação aqui é falso alarme ou erro real do GNSS.
 */
data class AvaliacaoRumo(
    val janelas: Int, val janelasSemGiro: Int, val residuoRumoRmsGraus: Double, val gamaPorGrau: Double,
    val eliminadosGnss: Int, val eliminadosGiro: Int, val sigmaAntesMedianaGraus: Double, val sigmaDepoisMedianaGraus: Double,
    val ajusteMedioGraus: Double, val eliminadosAntes: Int, val eliminadosDepois: Int, val gamaPosicaoAntes: Double, val gamaPosicaoDepois: Double
) {
    companion object {
        fun avaliar(fixos: List<RegistroFix>, giro: List<GiroCsv.Linha>, calibracao: CalibracaoGiro, tamanho: Int = 10): AvaliacaoRumo {
            val rec = ReconciliadorRumo(calibracao)
            val detector = DetectorErroGrosseiro()
            val janelas = Janelas.disjuntas(fixos, tamanho).filterNot { Janelas.retida(it) }
            var semGiro = 0; var n = 0
            val residuos = ArrayList<Double>(); var gama = 0.0; var gl = 0
            var elG = 0; var elGiro = 0; val sigA = ArrayList<Double>(); val sigD = ArrayList<Double>(); val ajustes = ArrayList<Double>()
            var antes = 0; var depois = 0; var gA = 0.0; var gD = 0.0
            for (j in janelas) {
                val r = rec.reconciliar(j, giro)
                if (r == null) { semGiro++; continue }
                n++
                r.residuosAntesRad.forEach { residuos.add(Math.toDegrees(it)) }
                gama += r.gama; gl += r.residuosAntesRad.size
                elG += r.eliminadosGnss.size; elGiro += r.eliminadosGiro.size
                for (k in j.indices) if (r.rumoConhecido[k]) {
                    sigA.add(Math.toDegrees(r.sigmaAntesRad[k])); sigD.add(Math.toDegrees(r.sigmaDepoisRad[k]))
                    ajustes.add(abs(Math.toDegrees(Orientacao.normalizar(r.rumoReconciliadoRad[k] - r.rumoMedidoRad[k]))))
                }
                val nova = j.mapIndexed { k, f ->
                    if (r.rumoConhecido[k] && k !in r.eliminadosGnss && Math.toDegrees(r.sigmaDepoisRad[k]) < 90.0)
                        f.copy(rumoGraus = Math.toDegrees(r.rumoReconciliadoRad[k]) % 360.0, acuraciaRumoGraus = Math.toDegrees(r.sigmaDepoisRad[k]).coerceAtLeast(0.1))
                    else f
                }
                val da = detector.analisar(j); val dd = detector.analisar(nova)
                antes += da.eliminados.size; depois += dd.eliminados.size
                val glPosicao = (2 * (j.size - 1)).coerceAtLeast(1)
                gA += da.globalInicial / glPosicao; gD += dd.globalInicial / glPosicao
            }
            fun mediana(l: List<Double>) = if (l.isEmpty()) Double.NaN else l.sorted()[l.size / 2]
            return AvaliacaoRumo(n, semGiro, Estatistica.rms(residuos.toDoubleArray()), if (gl > 0) gama / gl else Double.NaN, elG, elGiro,
                mediana(sigA), mediana(sigD), if (ajustes.isEmpty()) Double.NaN else ajustes.average(), antes, depois,
                if (n > 0) gA / n else Double.NaN, if (n > 0) gD / n else Double.NaN)
        }
    }
}
