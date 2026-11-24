package com.example.rastro.av2

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Estado de movimento a partir do acelerômetro: variância do módulo da aceleração em uma janela.
 * Parado, o módulo fica perto de g e quase não varia; andando, cada passo sacode o aparelho.
 * Memória constante: só guarda soma e soma dos quadrados da janela corrente.
 *
 * @param limiarVarianciaM2s4 acima disto a janela conta como "em movimento" (m²/s⁴). 0,15 separa
 *   aparelho sobre a mesa (≈ 0,001) de caminhada no bolso (≈ 1 a 10); é parâmetro, não medida.
 */
class DetectorMovimento(val limiarVarianciaM2s4: Double = 0.15, val minimoAmostras: Int = 20) {
    var ultimaVariancia: Double = Double.NaN; private set
    /** null enquanto não houve janela com amostras suficientes. */
    var emMovimento: Boolean? = null; private set

    /** Recebe os módulos |a| (m/s²) de uma janela (≈ 1 s) e devolve o estado, ou null se a janela é curta demais. */
    fun atualizar(modulos: DoubleArray): Boolean? {
        if (modulos.size < minimoAmostras) return emMovimento
        var s = 0.0; var s2 = 0.0
        for (m in modulos) { s += m; s2 += m * m }
        val media = s / modulos.size
        ultimaVariancia = (s2 / modulos.size - media * media).coerceAtLeast(0.0)
        emMovimento = ultimaVariancia > limiarVarianciaM2s4
        return emMovimento
    }
}

/**
 * Lugares recorrentes por agrupamento incremental ("líder"), em memória constante.
 *
 * Cada lugar é um centro (leste, norte) em metros num plano local. Uma observação parada a menos de
 * [raioM] do centro mais próximo pertence a ele e puxa o centro (média móvel); senão abre um lugar
 * novo; com os [maxLugares] ocupados, substitui o menos visitado recentemente. Nenhuma observação é
 * guardada: só os K centros, a contagem e a última visita.
 */
class AgrupadorLugares(val raioM: Double = 75.0, val maxLugares: Int = 16, val pesoMinimo: Double = 0.02) {
    init { require(raioM > 0 && maxLugares in 1..64) }
    private val leste = DoubleArray(maxLugares)
    private val norte = DoubleArray(maxLugares)
    private val visitas = LongArray(maxLugares)
    private val ultimaVisitaMs = LongArray(maxLugares)
    var quantidade = 0; private set

    /** Índice do lugar a que (lesteM, norteM) pertence, sem alterar nada; −1 se nenhum está dentro do raio. */
    fun consultar(lesteM: Double, norteM: Double): Int {
        var melhor = -1; var d2Melhor = raioM * raioM
        for (i in 0 until quantidade) {
            val de = lesteM - leste[i]; val dn = norteM - norte[i]
            val d2 = de * de + dn * dn
            if (d2 <= d2Melhor) { d2Melhor = d2; melhor = i }
        }
        return melhor
    }

    /** Atribui a observação a um lugar (criando ou reciclando se preciso) e devolve o índice. */
    fun observar(lesteM: Double, norteM: Double, tempoUtcMs: Long): Int {
        require(lesteM.isFinite() && norteM.isFinite())
        var i = consultar(lesteM, norteM)
        if (i >= 0) {
            visitas[i]++
            val peso = maxOf(1.0 / visitas[i], pesoMinimo)
            leste[i] += peso * (lesteM - leste[i]); norte[i] += peso * (norteM - norte[i])
        } else {
            i = if (quantidade < maxLugares) quantidade++ else (0 until maxLugares).minByOrNull { ultimaVisitaMs[it] }!!
            leste[i] = lesteM; norte[i] = norteM; visitas[i] = 1
        }
        ultimaVisitaMs[i] = tempoUtcMs
        return i
    }

    fun centro(i: Int): DoubleArray = doubleArrayOf(leste[i], norte[i])
    fun visitas(i: Int): Long = visitas[i]

    fun serializar(): String = (0 until quantidade).joinToString(";") {
        String.format(Locale.ROOT, "%.1f,%.1f,%d,%d", leste[it], norte[it], visitas[it], ultimaVisitaMs[it])
    }

    fun restaurar(texto: String) {
        quantidade = 0
        texto.split(';').filter { it.isNotBlank() }.take(maxLugares).forEach { item ->
            val c = item.split(',')
            if (c.size == 4) runCatching {
                leste[quantidade] = c[0].toDouble(); norte[quantidade] = c[1].toDouble()
                visitas[quantidade] = c[2].toLong(); ultimaVisitaMs[quantidade] = c[3].toLong(); quantidade++
            }
        }
    }
}

/** Contexto discreto de uma observação: lugar (ou "em trânsito"), faixa horária e tipo de dia. */
data class Contexto(val lugar: Int, val faixa: Int, val fimDeSemana: Boolean)

/** @property p probabilidade prevista de contato; @property amostras quantas observações sustentam a previsão; @property nivel de onde veio (0 = célula, 1 = faixa e dia, 2 = global). */
data class Previsao(val p: Double, val amostras: Long, val nivel: Int)

/**
 * Padrão recorrente de encontros de rede, aprendido online em memória constante.
 *
 * Tabela fixa de (lugares + 1 "em trânsito") × [FAIXAS] faixas de 4 h × 2 tipos de dia. Cada célula
 * guarda a probabilidade de haver pelo menos um vizinho conectado, atualizada a cada observação por
 *   p ← p + η·(x − p),   η = max(1/n, [etaMinimo])
 * com x = 1 se houve contato e 0 se não, n o número de observações da célula. Enquanto n é pequeno
 * isto é a média; depois vira média móvel exponencial, que esquece o passado distante.
 * Com menos de [minimoAmostras] na célula, a previsão recua para a faixa e o dia, e depois para o global.
 */
class ModeloEncontros(val maxLugares: Int = 16, val etaMinimo: Double = 0.05, val minimoAmostras: Int = 5) {
    private val linhas = maxLugares + 1
    private val p = DoubleArray(linhas * FAIXAS * 2)
    private val n = LongArray(linhas * FAIXAS * 2)
    private val pFaixa = DoubleArray(FAIXAS * 2)
    private val nFaixa = LongArray(FAIXAS * 2)
    var pGlobal = 0.0; private set
    var nGlobal = 0L; private set

    private fun linha(lugar: Int) = if (lugar in 0 until maxLugares) lugar else maxLugares
    private fun indice(c: Contexto) = (linha(c.lugar) * FAIXAS + c.faixa) * 2 + if (c.fimDeSemana) 1 else 0
    private fun indiceFaixa(c: Contexto) = c.faixa * 2 + if (c.fimDeSemana) 1 else 0

    fun prever(c: Contexto): Previsao {
        val i = indice(c)
        if (n[i] >= minimoAmostras) return Previsao(p[i], n[i], 0)
        val f = indiceFaixa(c)
        if (nFaixa[f] >= minimoAmostras) return Previsao(pFaixa[f], nFaixa[f], 1)
        return Previsao(pGlobal, nGlobal, 2)
    }

    fun atualizar(c: Contexto, contato: Boolean) {
        val x = if (contato) 1.0 else 0.0
        val i = indice(c); n[i]++; p[i] += maxOf(1.0 / n[i], etaMinimo) * (x - p[i])
        val f = indiceFaixa(c); nFaixa[f]++; pFaixa[f] += maxOf(1.0 / nFaixa[f], etaMinimo) * (x - pFaixa[f])
        nGlobal++; pGlobal += maxOf(1.0 / nGlobal, etaMinimo / 5) * (x - pGlobal)
    }

    /** Células com pelo menos [minimo] observações, da maior para a menor probabilidade: o padrão descoberto. */
    fun celulas(minimo: Int = minimoAmostras): List<Triple<Contexto, Double, Long>> = buildList {
        for (l in 0 until linhas) for (f in 0 until FAIXAS) for (d in 0..1) {
            val i = (l * FAIXAS + f) * 2 + d
            if (n[i] >= minimo) add(Triple(Contexto(if (l == maxLugares) EM_TRANSITO else l, f, d == 1), p[i], n[i]))
        }
    }.sortedByDescending { it.second }

    /** Número de valores guardados: não depende de quantas observações já passaram. */
    val tamanhoEstado: Int get() = p.size + n.size + pFaixa.size + nFaixa.size + 2

    fun serializar(): String = buildString {
        append("ME1|").append(maxLugares).append('|')
        append(String.format(Locale.ROOT, "%.6f,%d", pGlobal, nGlobal)).append('|')
        append(pFaixa.indices.joinToString(";") { String.format(Locale.ROOT, "%.6f,%d", pFaixa[it], nFaixa[it]) }).append('|')
        append(p.indices.joinToString(";") { String.format(Locale.ROOT, "%.6f,%d", p[it], n[it]) })
    }

    fun restaurar(texto: String): Boolean = runCatching {
        val c = texto.split('|')
        require(c.size == 5 && c[0] == "ME1" && c[1].toInt() == maxLugares)
        val g = c[2].split(','); val faixas = c[3].split(';'); val celulas = c[4].split(';')
        require(faixas.size == pFaixa.size && celulas.size == p.size)
        pGlobal = g[0].toDouble(); nGlobal = g[1].toLong()
        faixas.forEachIndexed { i, s -> s.split(',').let { pFaixa[i] = it[0].toDouble(); nFaixa[i] = it[1].toLong() } }
        celulas.forEachIndexed { i, s -> s.split(',').let { p[i] = it[0].toDouble(); n[i] = it[1].toLong() } }
        true
    }.getOrDefault(false)

    companion object {
        const val FAIXAS = 6
        const val EM_TRANSITO = -1
        val FUSO: ZoneId = ZoneId.of("America/Sao_Paulo")
        fun faixa(tempoUtcMs: Long): Int = Instant.ofEpochMilli(tempoUtcMs).atZone(FUSO).hour / (24 / FAIXAS)
        fun fimDeSemana(tempoUtcMs: Long): Boolean =
            Instant.ofEpochMilli(tempoUtcMs).atZone(FUSO).dayOfWeek.let { it == DayOfWeek.SATURDAY || it == DayOfWeek.SUNDAY }
        fun rotuloFaixa(f: Int): String = String.format(Locale.ROOT, "%02d–%02d h", f * 4, f * 4 + 4)
    }
}

/**
 * Uma observação do nó, uma por intervalo (60 s): é a unidade do aprendizado e dos ensaios da AV2.
 *
 * @property tempoUtcMs fim do intervalo.
 * @property lesteM, norteM posição num plano local ANÔNIMO (origem e rotação secretas do aparelho,
 *   ver [PlanoAnonimo]); null sem fixo recente.
 * @property raio68M acurácia do fixo usado, em metros.
 * @property emMovimento estado do [DetectorMovimento] no intervalo; null se desconhecido.
 * @property vizinhos nós conectados no fim do intervalo. Contato = vizinhos > 0.
 * @property bateriaPct, temperaturaC bateria (% e °C).
 * @property radioContinuo true se a busca do rádio esteve contínua no intervalo: só então a
 *   ausência de vizinhos é uma observação válida de "sem contato".
 */
data class Observacao(
    val tempoUtcMs: Long, val lesteM: Double?, val norteM: Double?, val raio68M: Double?,
    val emMovimento: Boolean?, val vizinhos: Int, val bateriaPct: Int?, val temperaturaC: Double?,
    val radioContinuo: Boolean
) {
    val contato: Boolean get() = vizinhos > 0
    val temPosicao: Boolean get() = lesteM != null && norteM != null
}

object ObservacaoCsv {
    const val CABECALHO = "tempo_utc_ms,leste_m,norte_m,raio68_m,em_movimento,vizinhos,bateria_pct,temperatura_c,radio_continuo"
    fun linha(o: Observacao): String = listOf(o.tempoUtcMs.toString(), d(o.lesteM), d(o.norteM), d(o.raio68M),
        o.emMovimento?.let { if (it) "1" else "0" } ?: "", o.vizinhos.toString(), o.bateriaPct?.toString() ?: "",
        d(o.temperaturaC), if (o.radioContinuo) "1" else "0").joinToString(",")
    fun ler(texto: String): List<Observacao> = texto.lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("tempo_utc_ms") }
        .mapNotNull { l ->
            val c = l.split(',')
            if (c.size != 9) null else runCatching {
                Observacao(c[0].toLong(), c[1].toDoubleOrNull(), c[2].toDoubleOrNull(), c[3].toDoubleOrNull(),
                    when (c[4]) { "1" -> true; "0" -> false; else -> null }, c[5].toInt(), c[6].toIntOrNull(), c[7].toDoubleOrNull(), c[8] == "1")
            }.getOrNull()
        }.toList()
    private fun d(v: Double?) = v?.let { String.format(Locale.ROOT, "%.1f", it) } ?: ""
}

/**
 * Camada 2 completa: junta lugares e encontros. [observar] devolve a previsão feita ANTES de usar a
 * observação para aprender (avaliação honesta: prever, depois conferir).
 */
class Aprendiz(val lugares: AgrupadorLugares = AgrupadorLugares(), val encontros: ModeloEncontros = ModeloEncontros(lugares.maxLugares)) {
    /** Contexto da observação. Em movimento ou sem posição conta como "em trânsito"; [aprender] decide se cria lugar. */
    fun contexto(o: Observacao, aprender: Boolean): Contexto {
        val lugar = if (o.temPosicao && o.emMovimento != true) {
            if (aprender) lugares.observar(o.lesteM!!, o.norteM!!, o.tempoUtcMs) else lugares.consultar(o.lesteM!!, o.norteM!!)
        } else ModeloEncontros.EM_TRANSITO
        return Contexto(lugar, ModeloEncontros.faixa(o.tempoUtcMs), ModeloEncontros.fimDeSemana(o.tempoUtcMs))
    }

    fun prever(o: Observacao): Previsao = encontros.prever(contexto(o, aprender = false))

    fun observar(o: Observacao): Previsao {
        val c = contexto(o, aprender = true)
        val antes = encontros.prever(c)
        if (o.radioContinuo) encontros.atualizar(c, o.contato)
        return antes
    }

    fun serializar(): String = lugares.serializar() + "\n" + encontros.serializar()
    fun restaurar(texto: String): Boolean {
        val l = texto.split('\n')
        if (l.size < 2) return false
        lugares.restaurar(l[0])
        return encontros.restaurar(l[1])
    }
}

/**
 * Avaliação da predição em dados retidos.
 * @property brier média de (p − x)²: 0 é perfeito; prever sempre 0,5 dá 0,25.
 * @property brierBase o mesmo para a linha de base, que prevê sempre a frequência de contato do treino.
 * @property acuracia fração de acertos com corte em 0,5; [acuraciaBase] idem para a linha de base.
 */
data class ResultadoPredicao(
    val observacoesTreino: Int, val observacoesRetidas: Int, val frequenciaTreino: Double, val frequenciaRetida: Double,
    val brier: Double, val brierBase: Double, val acuracia: Double, val acuraciaBase: Double,
    val lugares: Int, val tamanhoEstado: Int
) {
    /** Ganho relativo sobre a linha de base (Brier skill score): > 0 significa que o padrão aprendido ajuda. */
    val ganho: Double get() = if (brierBase > 0) 1 - brier / brierBase else Double.NaN
}

object AvaliacaoPredicao {
    /**
     * Treina em [treino] (ordem temporal) e avalia em [retido] com o modelo congelado.
     * Só entram observações com rádio contínuo (as outras não dizem se havia contato).
     */
    fun avaliar(treino: List<Observacao>, retido: List<Observacao>, aprendiz: Aprendiz = Aprendiz()): ResultadoPredicao {
        val t = treino.filter { it.radioContinuo }.sortedBy { it.tempoUtcMs }
        val r = retido.filter { it.radioContinuo }.sortedBy { it.tempoUtcMs }
        t.forEach { aprendiz.observar(it) }
        val base = if (t.isEmpty()) 0.5 else t.count { it.contato }.toDouble() / t.size
        var sb = 0.0; var sbBase = 0.0; var ac = 0; var acBase = 0
        for (o in r) {
            val x = if (o.contato) 1.0 else 0.0
            val p = aprendiz.prever(o).p
            sb += (p - x) * (p - x); sbBase += (base - x) * (base - x)
            if ((p >= 0.5) == o.contato) ac++
            if ((base >= 0.5) == o.contato) acBase++
        }
        val n = r.size.coerceAtLeast(1)
        return ResultadoPredicao(t.size, r.size, base, if (r.isEmpty()) Double.NaN else r.count { it.contato }.toDouble() / r.size,
            sb / n, sbBase / n, ac.toDouble() / n, acBase.toDouble() / n, aprendiz.lugares.quantidade, aprendiz.encontros.tamanhoEstado)
    }
}

/**
 * Plano local anônimo: leste/norte em metros a partir de uma origem e de uma rotação que só o
 * aparelho conhece. O agrupamento depende só de distâncias, que a translação e a rotação preservam;
 * quem lê o registro exportado não recupera latitude e longitude.
 */
class PlanoAnonimo(val latitudeOrigem: Double, val longitudeOrigem: Double, val rotacaoRad: Double) {
    private val cosLat = kotlin.math.cos(Math.toRadians(latitudeOrigem))
    private val c = kotlin.math.cos(rotacaoRad); private val s = kotlin.math.sin(rotacaoRad)
    fun paraPlano(latitude: Double, longitude: Double): DoubleArray {
        val e = RAIO_TERRA_M * Math.toRadians(longitude - longitudeOrigem) * cosLat
        val n = RAIO_TERRA_M * Math.toRadians(latitude - latitudeOrigem)
        return doubleArrayOf(c * e - s * n, s * e + c * n)
    }
    companion object {
        const val RAIO_TERRA_M = 6_371_008.8
        fun distancia(a: DoubleArray, b: DoubleArray): Double = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]))
        fun quaseIgual(a: Double, b: Double, tol: Double = 1e-6) = abs(a - b) <= tol
    }
}
