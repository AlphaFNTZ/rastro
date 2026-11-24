package com.example.rastro.av2

import com.example.rastro.av1.DetectorErroGrosseiro
import com.example.rastro.av1.Janelas
import com.example.rastro.av1.ProjecaoLocal
import com.example.rastro.av1.RegistroFix
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Limites configuráveis de proteção do aparelho. */
data class LimitesAparelho(
    /** Temperatura da bateria (°C) a partir da qual a taxa recua. */
    val temperaturaReduzC: Double = 40.0,
    /** Temperatura (°C) a partir da qual a inferência é pausada. */
    val temperaturaPausaC: Double = 45.0,
    /** Histerese (°C): só volta ao nível anterior depois de esfriar isto abaixo do limite. */
    val histereseC: Double = 2.0,
    /** Bateria (%) abaixo da qual a inferência é pausada e o perfil fica no econômico. */
    val bateriaMinimaPct: Int = 15,
    /** Núcleos que os ensaios de carga e de speedup podem ocupar. */
    val nucleosMaximos: Int = 4
) {
    init { require(temperaturaPausaC > temperaturaReduzC && histereseC > 0 && bateriaMinimaPct in 0..100 && nucleosMaximos >= 1) }
}

enum class NivelTermico(val teto: PerfilRadio, val inferenciaPermitida: Boolean) {
    NORMAL(PerfilRadio.INTENSO, true), REDUZIDO(PerfilRadio.NORMAL, true), PAUSADO(PerfilRadio.ECONOMICO, false)
}

/**
 * Malha térmica: a grandeza física (temperatura da bateria) realimenta a taxa de amostragem e de busca.
 * Lei de controle: liga-desliga em três níveis com histerese.
 *   T ≥ pausa             → PAUSADO  (teto ECONOMICO, GNSS a cada 30 s, inferência pausada)
 *   T ≥ reduz             → REDUZIDO (teto NORMAL, GNSS a cada 5 s)
 *   T ≤ limite − histerese → sobe um nível de volta
 * A histerese evita que o sistema fique alternando quando a temperatura oscila em torno do limite.
 */
class ControleTermico(@Volatile var limites: LimitesAparelho = LimitesAparelho()) {
    @Volatile var nivel = NivelTermico.NORMAL; private set
    var transicoes = 0L; private set

    @Synchronized fun atualizar(temperaturaC: Double?): NivelTermico {
        if (temperaturaC == null || !temperaturaC.isFinite()) return nivel
        val l = limites
        val novo = when (nivel) {
            NivelTermico.NORMAL -> when {
                temperaturaC >= l.temperaturaPausaC -> NivelTermico.PAUSADO
                temperaturaC >= l.temperaturaReduzC -> NivelTermico.REDUZIDO
                else -> NivelTermico.NORMAL
            }
            NivelTermico.REDUZIDO -> when {
                temperaturaC >= l.temperaturaPausaC -> NivelTermico.PAUSADO
                temperaturaC <= l.temperaturaReduzC - l.histereseC -> NivelTermico.NORMAL
                else -> NivelTermico.REDUZIDO
            }
            NivelTermico.PAUSADO -> when {
                temperaturaC <= l.temperaturaReduzC - l.histereseC -> NivelTermico.NORMAL
                temperaturaC <= l.temperaturaPausaC - l.histereseC -> NivelTermico.REDUZIDO
                else -> NivelTermico.PAUSADO
            }
        }
        if (novo != nivel) { nivel = novo; transicoes++ }
        return nivel
    }

    /** Perfil efetivamente aplicado: o pedido pelo agente, limitado pela temperatura e pela bateria. */
    fun aplicar(pedido: PerfilRadio, bateriaPct: Int?): PerfilRadio {
        val porBateria = if (bateriaPct != null && bateriaPct <= limites.bateriaMinimaPct) PerfilRadio.ECONOMICO else PerfilRadio.INTENSO
        return pedido.limitadoA(nivel.teto).limitadoA(porBateria)
    }

    fun inferenciaPermitida(bateriaPct: Int?): Boolean = nivel.inferenciaPermitida && (bateriaPct == null || bateriaPct > limites.bateriaMinimaPct)
}

/**
 * Uma linha do registro de controle (a cada 10 s): a evidência da malha térmica, da energia, da
 * memória e do tráfego. Nenhum campo é dado pessoal.
 *
 * @property correnteUa corrente instantânea da bateria em µA (negativa = descarregando, na maioria dos aparelhos).
 * @property tensaoMv tensão da bateria em mV. Potência = |corrente| × tensão.
 * @property heapKib memória Java em uso pelo app, em KiB.
 * @property txBytes, rxBytes bytes enviados e recebidos pelo app por redes IP desde o início do aparelho
 *   (TrafficStats do próprio UID). O Nearby trafega pelo Google Play Services e não entra aqui.
 */
data class RegistroControle(
    val tempoUtcMs: Long, val temperaturaC: Double?, val bateriaPct: Int?, val correnteUa: Long?, val tensaoMv: Int?,
    val nivelTermico: NivelTermico, val agenteAtivo: Boolean, val perfilPedido: PerfilRadio, val perfilAplicado: PerfilRadio,
    val periodoGnssS: Int, val fracaoBusca: Double, val inferenciaPermitida: Boolean, val heapKib: Long, val txBytes: Long, val rxBytes: Long
) {
    /** Potência instantânea em watts, ou null sem corrente e tensão. */
    val potenciaW: Double? get() = if (correnteUa != null && tensaoMv != null) kotlin.math.abs(correnteUa) / 1e6 * tensaoMv / 1e3 else null
}

object ControleCsv {
    const val CABECALHO = "tempo_utc_ms,temperatura_c,bateria_pct,corrente_ua,tensao_mv,nivel_termico,agente_ativo,perfil_pedido,perfil_aplicado," +
        "periodo_gnss_s,fracao_busca,inferencia_permitida,heap_kib,tx_bytes,rx_bytes"
    fun linha(r: RegistroControle): String = listOf(r.tempoUtcMs.toString(), r.temperaturaC?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "",
        r.bateriaPct?.toString() ?: "", r.correnteUa?.toString() ?: "", r.tensaoMv?.toString() ?: "", r.nivelTermico.name, if (r.agenteAtivo) "1" else "0",
        r.perfilPedido.name, r.perfilAplicado.name, r.periodoGnssS.toString(), String.format(Locale.ROOT, "%.3f", r.fracaoBusca),
        if (r.inferenciaPermitida) "1" else "0", r.heapKib.toString(), r.txBytes.toString(), r.rxBytes.toString()).joinToString(",")
    fun ler(texto: String): List<RegistroControle> = texto.lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("tempo_utc_ms") }
        .mapNotNull { l -> l.split(',').takeIf { it.size == 15 }?.let { c -> runCatching {
            RegistroControle(c[0].toLong(), c[1].toDoubleOrNull(), c[2].toIntOrNull(), c[3].toLongOrNull(), c[4].toIntOrNull(), NivelTermico.valueOf(c[5]),
                c[6] == "1", PerfilRadio.valueOf(c[7]), PerfilRadio.valueOf(c[8]), c[9].toInt(), c[10].toDouble(), c[11] == "1", c[12].toLong(), c[13].toLong(), c[14].toLong())
        }.getOrNull() } }.toList()
}

/** Geometria da seta: tudo em radianos, ângulos a partir do norte no sentido horário. */
object Orientacao {
    const val RAIO_TERRA_M = 6_371_008.8

    /** Reduz um ângulo a (−π, π]. */
    fun normalizar(a: Double): Double {
        var x = a % (2 * PI)
        if (x > PI) x -= 2 * PI
        if (x <= -PI) x += 2 * PI
        return x
    }

    /** Azimute inicial do ponto 1 para o ponto 2 (graus de entrada, radianos de saída, em [0, 2π)). */
    fun azimute(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val f1 = Math.toRadians(lat1); val f2 = Math.toRadians(lat2); val dl = Math.toRadians(lon2 - lon1)
        val a = atan2(sin(dl) * cos(f2), cos(f1) * sin(f2) - sin(f1) * cos(f2) * cos(dl))
        return (a + 2 * PI) % (2 * PI)
    }

    /** Distância em metros pela fórmula de haversine. */
    fun distanciaM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val f1 = Math.toRadians(lat1); val f2 = Math.toRadians(lat2)
        val df = f2 - f1; val dl = Math.toRadians(lon2 - lon1)
        val h = sin(df / 2) * sin(df / 2) + cos(f1) * cos(f2) * sin(dl / 2) * sin(dl / 2)
        return 2 * RAIO_TERRA_M * atan2(sqrt(h), sqrt(1 - h))
    }

    /**
     * Ângulo da seta na tela: α = β − ψ, com β o azimute até o alvo e ψ o rumo VERDADEIRO do aparelho
     * (rumo magnético do sensor + declinação magnética local). α = 0 aponta para o topo do aparelho.
     */
    fun anguloSeta(azimuteAlvoRad: Double, rumoMagneticoRad: Double, declinacaoRad: Double): Double =
        normalizar(azimuteAlvoRad - (rumoMagneticoRad + declinacaoRad))

    /**
     * Rumo magnético (rad, a partir do norte, horário) a partir da matriz de rotação 3×3 em ordem de
     * linhas que o Android devolve para o vetor de rotação: é o azimute de SensorManager.getOrientation.
     */
    fun rumoDaMatriz(r: FloatArray): Double = atan2(r[1].toDouble(), r[4].toDouble())

    /** Taxa de giro em torno da vertical (rad/s): projeção da velocidade angular do giroscópio no eixo "para cima" (3ª linha da matriz). */
    fun giroVertical(r: FloatArray, wx: Double, wy: Double, wz: Double): Double = r[6] * wx + r[7] * wy + r[8] * wz
}

/**
 * Posição que vai no SOS: a reconciliada, não o fixo bruto. Usa a última janela contínua de fixos GPS
 * (capacidade 2): passa o detector de erro grosseiro e devolve a posição reconciliada do fixo mais
 * recente que sobreviveu. Sem janela contínua (GNSS lento ou recém-ligado), devolve null e o SOS leva o fixo bruto.
 */
object PosicaoParaSos {
    data class Resultado(val latitude: Double, val longitude: Double, val tempoUtcMs: Long, val fixosUsados: Int, val eliminados: Int, val ajusteM: Double)

    fun calcular(fixos: List<RegistroFix>, tamanho: Int = 10, detector: DetectorErroGrosseiro = DetectorErroGrosseiro()): Resultado? {
        val trecho = Janelas.trechos(fixos).lastOrNull() ?: return null
        if (trecho.size < 4) return null
        val janela = trecho.takeLast(tamanho)
        if (Janelas.retida(janela)) return null
        val r = try { detector.analisar(janela) } catch (e: RuntimeException) { return null }
        val k = r.indicesMantidos.size - 1
        if (k < 0) return null
        val original = janela[r.indicesMantidos[k]]
        val proj: ProjecaoLocal = r.final.medidas.projecao
        val rec = r.final.posicaoReconciliada(k); val med = r.final.posicaoMedida(k)
        val geo = proj.paraGeografica(rec[0], rec[1])
        val ajuste = sqrt((rec[0] - med[0]) * (rec[0] - med[0]) + (rec[1] - med[1]) * (rec[1] - med[1]))
        return Resultado(geo[0], geo[1], original.tempoUtcMs, r.indicesMantidos.size, r.eliminados.size, ajuste)
    }
}
