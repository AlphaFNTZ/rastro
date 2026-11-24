package com.example.rastro.av2

import com.example.rastro.network.Mensagem
import com.example.rastro.network.TipoMensagem
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Diferença entre os relógios de dois nós, medida por troca de quatro carimbos (como no NTP):
 *   t0 = saída do pedido (relógio local)      t1 = chegada do pedido (relógio remoto)
 *   t2 = saída da resposta (relógio remoto)   t3 = chegada da resposta (relógio local)
 *   diferença = ((t1 − t0) + (t2 − t3)) / 2      atraso de ida e volta = (t3 − t0) − (t2 − t1)
 * Diferença > 0: o relógio remoto está adiantado. A fórmula supõe ida e volta de mesma duração; o erro
 * máximo é metade do atraso, por isso cada medida guarda o atraso e as de menor atraso valem mais.
 */
object SincroniaRelogio {
    data class Medida(val diferencaMs: Double, val atrasoMs: Double)

    @JvmStatic fun estimarDiferencaMs(t0: Long, t1: Long, t2: Long, t3: Long): Long = ((t1 - t0) + (t2 - t3)) / 2

    fun medir(t0: Long, t1: Long, t2: Long, t3: Long): Medida? {
        val atraso = (t3 - t0) - (t2 - t1)
        if (t3 < t0 || t2 < t1 || atraso < 0) return null
        return Medida(((t1 - t0) + (t2 - t3)) / 2.0, atraso.toDouble())
    }

    /**
     * Deriva: inclinação da reta diferença × tempo, por mínimos quadrados, em partes por milhão
     * (1 ppm = 1 µs de afastamento por segundo). Precisa de pelo menos 3 medidas e 60 s de intervalo.
     * @return (deriva em ppm, diferença média em ms, desvio padrão do resíduo em ms) ou null.
     */
    fun deriva(temposMs: LongArray, diferencasMs: DoubleArray): Triple<Double, Double, Double>? {
        val n = temposMs.size
        if (n < 3 || n != diferencasMs.size || temposMs.last() - temposMs.first() < 60_000) return null
        val t0 = temposMs.first()
        val mx = temposMs.sumOf { (it - t0).toDouble() } / n
        val my = diferencasMs.sum() / n
        var sxx = 0.0; var sxy = 0.0
        for (i in 0 until n) { val dx = (temposMs[i] - t0) - mx; sxx += dx * dx; sxy += dx * (diferencasMs[i] - my) }
        if (sxx <= 0) return null
        val b = sxy / sxx
        var sr = 0.0
        for (i in 0 until n) { val r = diferencasMs[i] - (my + b * ((temposMs[i] - t0) - mx)); sr += r * r }
        return Triple(b * 1e6, my, sqrt(sr / (n - 2).coerceAtLeast(1)))
    }
}

/**
 * Quadro de sincronia, trocado só entre vizinhos diretos (um salto), fora do roteamento por inundação.
 * Pedido:   "RLG1|P|seq|t0"            Resposta: "RLG1|R|seq|t0|t1|t2"
 * Os tempos são do relógio de parede (UTC, ms) de cada aparelho: é ele que carimba a emissão do SOS.
 */
sealed class QuadroRelogio {
    data class Pedido(val seq: Long, val t0: Long) : QuadroRelogio()
    data class Resposta(val seq: Long, val t0: Long, val t1: Long, val t2: Long) : QuadroRelogio()

    fun codificar(): ByteArray = when (this) {
        is Pedido -> "$MARCA|P|$seq|$t0"
        is Resposta -> "$MARCA|R|$seq|$t0|$t1|$t2"
    }.toByteArray(Charsets.US_ASCII)

    companion object {
        const val MARCA = "RLG1"
        const val MAX_BYTES = 96
        fun reconhece(bytes: ByteArray): Boolean = bytes.size in 8..MAX_BYTES &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'L'.code.toByte() && bytes[2] == 'G'.code.toByte() && bytes[3] == '1'.code.toByte() && bytes[4] == '|'.code.toByte()
        fun decodificar(bytes: ByteArray): QuadroRelogio? = runCatching {
            if (!reconhece(bytes)) return null
            val c = String(bytes, Charsets.US_ASCII).split('|')
            when {
                c.size == 4 && c[1] == "P" -> Pedido(c[2].toLong(), c[3].toLong())
                c.size == 6 && c[1] == "R" -> Resposta(c[2].toLong(), c[3].toLong(), c[4].toLong(), c[5].toLong())
                else -> null
            }
        }.getOrNull()
    }
}

/** Estado da sincronia com UM vizinho: melhor estimativa corrente e contagem. Memória constante por vizinho. */
class RelogioVizinho {
    var medidas = 0L; private set
    var diferencaMs = Double.NaN; private set
    var atrasoMs = Double.NaN; private set
    /** Filtro: a medida de menor atraso domina; as outras entram com peso pequeno para acompanhar a deriva. */
    fun registrar(m: SincroniaRelogio.Medida) {
        medidas++
        if (diferencaMs.isNaN() || m.atrasoMs <= atrasoMs) { diferencaMs = m.diferencaMs; atrasoMs = m.atrasoMs }
        else { diferencaMs += 0.1 * (m.diferencaMs - diferencaMs); atrasoMs += 0.05 * (m.atrasoMs - atrasoMs) }
    }
}

object RelogioCsv {
    const val CABECALHO = "tempo_utc_ms,no,diferenca_ms,atraso_ms"
    data class Linha(val tempoUtcMs: Long, val no: String, val diferencaMs: Double, val atrasoMs: Double)
    fun linha(tempoUtcMs: Long, no: String, m: SincroniaRelogio.Medida): String =
        String.format(Locale.ROOT, "%d,%s,%.1f,%.1f", tempoUtcMs, no.take(8), m.diferencaMs, m.atrasoMs)
    fun ler(texto: String): List<Linha> = texto.lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("tempo_utc_ms") }
        .mapNotNull { l -> l.split(',').takeIf { it.size == 4 }?.let { c -> runCatching { Linha(c[0].toLong(), c[1], c[2].toDouble(), c[3].toDouble()) }.getOrNull() } }
        .toList()
}

/** Uma chegada de SOS a este nó: a mesma mensagem pode chegar por mais de um vizinho. */
data class ObservacaoSos(
    val sosId: String, val origem: String, val nomeOrigem: String?, val via: String, val recebidoLocalMs: Long,
    val emitidoOrigemMs: Long?, val diferencaRelogioMs: Double?, val latitude: Double?, val longitude: Double?, val precisaoM: Double?
) {
    /** Emissão no relógio LOCAL: o carimbo da origem menos a diferença medida (origem − local). Sem medida, fica o carimbo cru. */
    val emitidoCorrigidoMs: Long? get() = emitidoOrigemMs?.let { it - (diferencaRelogioMs ?: 0.0).toLong() }
}

/**
 * Alerta único que resume todas as observações do mesmo evento.
 * @property mensagens identificadores de SOS distintos reunidos (a pessoa pode apertar mais de uma vez).
 * @property vias nós que entregaram alguma cópia a este nó.
 * @property latitude, longitude posição fundida: média das posições distintas ponderada por 1/σ².
 * @property precisaoM raio de 68% da posição fundida, 1/√(Σ 1/σ²) convertido de volta para raio.
 * @property relogioCorrigido true se a emissão foi corrigida pela diferença de relógio medida.
 */
data class AlertaFundido(
    val numero: Int, val origem: String, val nomeOrigem: String?, val primeiraEmissaoMs: Long?, val ultimaEmissaoMs: Long?,
    val primeiroRecebimentoMs: Long, val observacoes: Int, val mensagens: Set<String>, val vias: Set<String>,
    val latitude: Double?, val longitude: Double?, val precisaoM: Double?, val relogioCorrigido: Boolean
)

/**
 * Funde as chegadas de SOS em alertas. Duas observações pertencem ao mesmo evento se vêm da mesma
 * origem e as emissões, já no relógio local, distam até [janelaMs]; sem carimbo de emissão vale o
 * instante de recebimento. Não é consenso bizantino: uma origem que mente sobre si mesma não é detectada.
 * Guarda no máximo [capacidade] alertas (os mais antigos saem).
 */
class FusorSos(val janelaMs: Long = 120_000, val capacidade: Int = 32, val precisaoPadraoM: Double = 50.0) {
    private class Acumulado(val numero: Int, val origem: String) {
        var nome: String? = null
        var primeira: Long? = null; var ultima: Long? = null
        var primeiroRecebimento = Long.MAX_VALUE
        var observacoes = 0
        val mensagens = LinkedHashSet<String>(); val vias = LinkedHashSet<String>()
        val posicoes = LinkedHashMap<String, DoubleArray>()
        var corrigido = false
        fun referencia(): Long = ultima ?: primeiroRecebimento
    }
    private val alertas = ArrayDeque<Acumulado>()
    private var proximo = 1

    @Synchronized fun observar(o: ObservacaoSos): AlertaFundido {
        val instante = o.emitidoCorrigidoMs ?: o.recebidoLocalMs
        var a = alertas.lastOrNull { it.origem == o.origem && (o.sosId in it.mensagens || abs(instante - it.referencia()) <= janelaMs) }
        if (a == null) {
            a = Acumulado(proximo++, o.origem)
            if (alertas.size == capacidade) alertas.removeFirst()
            alertas.addLast(a)
        }
        a.nome = o.nomeOrigem ?: a.nome
        a.observacoes++
        a.mensagens.add(o.sosId); a.vias.add(o.via)
        a.primeiroRecebimento = minOf(a.primeiroRecebimento, o.recebidoLocalMs)
        o.emitidoCorrigidoMs?.let { e -> a.primeira = minOf(a.primeira ?: e, e); a.ultima = maxOf(a.ultima ?: e, e) }
        if (o.diferencaRelogioMs != null) a.corrigido = true
        // Uma posição por mensagem: cópias da mesma mensagem carregam a MESMA medida e não contam duas vezes.
        if (o.latitude != null && o.longitude != null && o.sosId !in a.posicoes) {
            a.posicoes[o.sosId] = doubleArrayOf(o.latitude, o.longitude, (o.precisaoM ?: precisaoPadraoM).coerceAtLeast(1.0))
        }
        return resumo(a)
    }

    @Synchronized fun alertas(): List<AlertaFundido> = alertas.map(::resumo)

    private fun resumo(a: Acumulado): AlertaFundido {
        var sw = 0.0; var lat = 0.0; var lon = 0.0
        for (p in a.posicoes.values) { val w = 1.0 / (p[2] * p[2]); sw += w; lat += w * p[0]; lon += w * p[1] }
        val tem = sw > 0
        return AlertaFundido(a.numero, a.origem, a.nome, a.primeira, a.ultima, a.primeiroRecebimento, a.observacoes,
            a.mensagens.toSet(), a.vias.toSet(), if (tem) lat / sw else null, if (tem) lon / sw else null,
            if (tem) sqrt(1.0 / sw) else null, a.corrigido)
    }

    companion object {
        fun observacao(m: Mensagem, via: String, recebidoLocalMs: Long, diferencaRelogioMs: Double?): ObservacaoSos {
            require(m.tipo == TipoMensagem.SOS_MANUAL)
            return ObservacaoSos(m.id, m.origem, m.nomeOrigem, via, recebidoLocalMs, m.emitidoEmEpochMs, diferencaRelogioMs,
                m.localizacao?.latitude, m.localizacao?.longitude, m.localizacao?.precisaoMetros)
        }
    }
}

object FusaoCsv {
    const val CABECALHO = "recebido_local_ms,sos,origem,via,emitido_origem_ms,diferenca_relogio_ms,emitido_corrigido_ms,alerta,observacoes_no_alerta,mensagens_no_alerta,vias_no_alerta"
    data class Linha(val recebidoLocalMs: Long, val sos: String, val origem: String, val via: String, val emitidoOrigemMs: Long?,
                     val diferencaRelogioMs: Double?, val emitidoCorrigidoMs: Long?, val alerta: Int, val observacoes: Int, val mensagens: Int, val vias: Int)
    fun linha(o: ObservacaoSos, a: AlertaFundido): String = listOf(o.recebidoLocalMs.toString(), o.sosId.take(8), o.origem.take(8), o.via.take(8),
        o.emitidoOrigemMs?.toString() ?: "", o.diferencaRelogioMs?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "",
        o.emitidoCorrigidoMs?.toString() ?: "", a.numero.toString(), a.observacoes.toString(), a.mensagens.size.toString(), a.vias.size.toString()).joinToString(",")
    fun ler(texto: String): List<Linha> = texto.lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("recebido_local_ms") }
        .mapNotNull { l -> l.split(',').takeIf { it.size == 11 }?.let { c -> runCatching {
            Linha(c[0].toLong(), c[1], c[2], c[3], c[4].toLongOrNull(), c[5].toDoubleOrNull(), c[6].toLongOrNull(), c[7].toInt(), c[8].toInt(), c[9].toInt(), c[10].toInt())
        }.getOrNull() } }.toList()
}
