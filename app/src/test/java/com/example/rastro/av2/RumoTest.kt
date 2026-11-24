package com.example.rastro.av2

import com.example.rastro.av1.RegistroFix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

/** Dados SINTÉTICOS: rumo verdadeiro conhecido, GNSS e giroscópio com ruído declarado. */
private object SinteticoRumo {
    const val T0 = 5_000_000_000L

    /** Giroscópio parado: incrementos de 1 s com viés e ruído conhecidos. */
    fun parado(n: Int, semente: Long, viesRadS: Double, sigma1s: Double): List<GiroCsv.Linha> {
        val rnd = Random(semente)
        var total = 0.0
        return (0 until n).map { k ->
            if (k > 0) total += viesRadS + rnd.nextGaussian() * sigma1s
            GiroCsv.Linha(T0 + k * 1_000_000_000L, total, Double.NaN, 50, 3, false)
        }
    }

    /**
     * Caminhada de [n] fixos a 1 Hz com curvas: rumo verdadeiro θ(t) = θ0 + 25°·sen(t/8). O GNSS mede θ com σ = [sigmaGnssGraus];
     * o giroscópio integra o mesmo θ com viés e ruído. Devolve (fixos, giro, rumo verdadeiro em graus).
     */
    fun caminhada(n: Int, semente: Long, sigmaGnssGraus: Double = 8.0, viesRadS: Double = 0.002, sigma1s: Double = 0.004): Triple<List<RegistroFix>, List<GiroCsv.Linha>, DoubleArray> {
        val rnd = Random(semente)
        val verdade = DoubleArray(n) { k -> (120.0 + 25.0 * kotlin.math.sin(k / 8.0) + 360) % 360 }
        val fixos = (0 until n).map { k ->
            val medido = ((verdade[k] + rnd.nextGaussian() * sigmaGnssGraus) % 360 + 360) % 360
            RegistroFix(T0 + k * 1_000_000_000L, 1_790_000_000_000L + k * 1000L, -21.2266 + k * 1e-5, -44.9789, 4.0, 1.4, 0.2, medido, sigmaGnssGraus, "gps")
        }
        // Giro a cada 1 s, defasado meio segundo dos fixos (como no aparelho), interpolado do rumo verdadeiro.
        var total = 0.0
        val giro = ArrayList<GiroCsv.Linha>()
        for (k in 0..n) {
            val t = k - 0.5
            val alvo = Math.toRadians(120.0 + 25.0 * kotlin.math.sin(t / 8.0))
            if (k == 0) total = alvo else total = total + (alvo - Math.toRadians(120.0 + 25.0 * kotlin.math.sin((t - 1) / 8.0))) + viesRadS + rnd.nextGaussian() * sigma1s
            giro.add(GiroCsv.Linha(T0 - 500_000_000L + k * 1_000_000_000L, total, Double.NaN, 50, 3, true))
        }
        return Triple(fixos, giro, verdade)
    }
}

class RumoTest {
    @Test fun `calibracao estatica recupera vies e ruido`() {
        val c = CalibracaoGiro.calibrar(SinteticoRumo.parado(600, 1, viesRadS = 0.003, sigma1s = 0.002))
        assertNotNull(c)
        assertEquals(0.003, c!!.viesRadS, 0.0003)
        assertEquals(0.002, c.sigma1sRad, 0.0002)
        assertEquals(599, c.amostras)
        assertEquals(0.002 * kotlin.math.sqrt(4.0), c.sigma(4.0), 0.0003)
        // Em movimento não serve para calibrar.
        assertNull(CalibracaoGiro.calibrar(SinteticoRumo.parado(100, 1, 0.0, 0.002).map { it.copy(emMovimento = true) }))
    }

    @Test fun `csv do giro - ida e volta`() {
        val l = GiroCsv.Linha(123_456_789L, -1.234567, 0.5, 49, 3, null)
        val lido = GiroCsv.ler(GiroCsv.CABECALHO + "\n" + GiroCsv.linha(l) + "\n").single()
        assertEquals(l.tempoNs, lido.tempoNs); assertEquals(l.giroTotalRad, lido.giroTotalRad, 1e-6); assertNull(lido.emMovimento)
        assertTrue(GiroCsv.ler(GiroCsv.linha(l.copy(rumoMagneticoRad = Double.NaN))).single().rumoMagneticoRad.isNaN())
    }

    @Test fun `interpolacao do giro e lacuna`() {
        val g = listOf(GiroCsv.Linha(0, 0.0, Double.NaN, 1, 0, null), GiroCsv.Linha(1_000_000_000, 1.0, Double.NaN, 1, 0, null),
            GiroCsv.Linha(10_000_000_000, 2.0, Double.NaN, 1, 0, null))
        val r = ReconciliadorRumo(CalibracaoGiro(30, 0.0, 0.01, DoubleArray(0)))
        assertEquals(0.25, r.giroEm(g, 250_000_000)!!, 1e-12)
        assertNull(r.giroEm(g, 5_000_000_000)) // lacuna de 9 s
        assertNull(r.giroEm(g, -1))
    }

    @Test fun `reconciliar aproxima o rumo da verdade e o residuo passa no teste global`() {
        val (fixos, giro, verdade) = SinteticoRumo.caminhada(200, 7)
        val cal = CalibracaoGiro(600, 0.002, 0.004, DoubleArray(0))
        val rec = ReconciliadorRumo(cal)
        var erroAntes = 0.0; var erroDepois = 0.0; var n = 0; var rejeicoes = 0; var janelas = 0
        for (i in 0 until 190 step 10) {
            val r = rec.reconciliar(fixos.subList(i, i + 10), giro) ?: continue
            janelas++
            if (r.gama > r.limiarGama) rejeicoes++
            for (k in 0 until 10) {
                erroAntes += sq(dif(fixos[i + k].rumoGraus!!, verdade[i + k])); erroDepois += sq(dif(Math.toDegrees(r.rumoReconciliadoRad[k]), verdade[i + k])); n++
                assertTrue(r.sigmaDepoisRad[k] < r.sigmaAntesRad[k])
            }
        }
        assertEquals(19, janelas)
        val rmsAntes = kotlin.math.sqrt(erroAntes / n); val rmsDepois = kotlin.math.sqrt(erroDepois / n)
        assertTrue("RMS antes $rmsAntes, depois $rmsDepois", rmsDepois < 0.6 * rmsAntes)
        assertTrue("rejeições $rejeicoes", rejeicoes <= 3) // α = 5%: poucas janelas boas rejeitadas
    }

    @Test fun `rumo grosseiramente errado do GNSS e detectado e localizado`() {
        val (fixos, giro, verdade) = SinteticoRumo.caminhada(40, 3, sigmaGnssGraus = 5.0)
        val janela = fixos.subList(10, 20).toMutableList()
        janela[4] = janela[4].copy(rumoGraus = (janela[4].rumoGraus!! + 90.0) % 360) // 90° errado no interior
        val r = ReconciliadorRumo(CalibracaoGiro(600, 0.002, 0.004, DoubleArray(0))).reconciliar(janela, giro)!!
        assertTrue(r.gama > r.limiarGama)
        assertEquals(listOf(4), r.eliminadosGnss)
        assertTrue(abs(dif(Math.toDegrees(r.rumoReconciliadoRad[4]), verdade[14])) < 10.0)
    }

    @Test fun `parado o GNSS nao sabe o rumo e o giroscopio continua`() {
        val (fixos, giro, verdade) = SinteticoRumo.caminhada(30, 5)
        val janela = fixos.subList(0, 10).mapIndexed { k, f -> if (k in 3..5) f.copy(velocidadeMps = 0.1) else f }
        val r = ReconciliadorRumo(CalibracaoGiro(600, 0.002, 0.004, DoubleArray(0))).reconciliar(janela, giro)!!
        assertTrue(!r.rumoConhecido[4])
        assertTrue(abs(dif(Math.toDegrees(r.rumoReconciliadoRad[4]), verdade[4])) < 10.0)
        // Sem giroscópio no intervalo, não reconcilia.
        assertNull(ReconciliadorRumo(CalibracaoGiro(600, 0.0, 0.004, DoubleArray(0))).reconciliar(janela, giro.take(3)))
    }

    private fun dif(a: Double, b: Double) = Math.toDegrees(Orientacao.normalizar(Math.toRadians(a - b)))
    private fun sq(x: Double) = x * x
}
