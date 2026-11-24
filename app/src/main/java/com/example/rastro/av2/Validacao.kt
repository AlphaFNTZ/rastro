package com.example.rastro.av2

import com.example.rastro.av1.DetectorErroGrosseiro
import com.example.rastro.av1.RegistroFix
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * As quatro métricas do ensaio cego, iguais para os dois motores e calculadas sobre os MESMOS dados retidos.
 *
 * @property contatosAproveitados fração do tempo de contato disponível em que o nó estaria conectado.
 *   Modelo: havendo vizinho ao alcance, a chance de descobri-lo em um intervalo é a fração de busca do
 *   perfil em vigor; depois de descoberto, o enlace se mantém sem busca até o vizinho sair. Com q a
 *   probabilidade de estar conectado, q ← q + (1 − q)·fração a cada intervalo com contato e q ← 0 sem
 *   contato; a métrica é Σ q / Σ contato. 1 = não perdeu nenhum instante de encontro.
 * @property energiaRelativa fração média de busca do rádio (1 = busca contínua o tempo todo). Menor é melhor.
 * @property taxaAbstencao fração das decisões em que o motor declarou evidência insuficiente.
 * @property latenciaP95Ms percentil 95 do tempo de decisão, em ms.
 * Complementos exigidos pela capacidade 8: [taxaInvalida] e [recuos].
 */
data class MetricasEnsaio(
    val motor: String, val decisoes: Int, val contatosAproveitados: Double, val energiaRelativa: Double,
    val taxaAbstencao: Double, val latenciaP95Ms: Double, val latenciaMediaMs: Double,
    val taxaInvalida: Double, val recuos: Int
) {
    /** Contatos aproveitados por unidade de energia: resume o compromisso entre as duas primeiras métricas. */
    val eficiencia: Double get() = if (energiaRelativa > 0) contatosAproveitados / energiaRelativa else Double.NaN
}

object Validacao {
    /**
     * Critério fixado em 19/11/2026, ANTES da coleta (D-37): o modelo agrega se a eficiência for ao menos 5% maior que a
     * das regras e os contatos aproveitados não caírem mais de 5 pontos percentuais. Latência e saída inválida são o custo:
     * entram na resposta, não no critério.
     */
    fun modeloAgrega(regras: MetricasEnsaio, modelo: MetricasEnsaio): Boolean =
        modelo.eficiencia > regras.eficiencia * 1.05 && modelo.contatosAproveitados >= regras.contatosAproveitados - 0.05
}

/**
 * Ensaio cego: reproduz as observações retidas pelo agente e mede as quatro métricas.
 * A previsão de contato de cada instante vem de um aprendiz treinado SÓ com os dias de treino e
 * congelado; o agente não vê o campo "vizinhos" do intervalo que está decidindo (ele decide o perfil
 * do PRÓXIMO intervalo com o que viu até o anterior).
 */
object EnsaioCego {
    data class Passo(val observacao: Observacao, val percepcao: Percepcao, val decisao: Decisao)

    fun executar(retido: List<Observacao>, aprendizCongelado: Aprendiz, agente: Agente, maximo: Int = Int.MAX_VALUE,
                 aoPasso: ((Passo) -> Unit)? = null): MetricasEnsaio {
        val obs = retido.filter { it.radioContinuo }.sortedBy { it.tempoUtcMs }
        val passo = maxOf(1, obs.size / maximo.coerceAtLeast(1))
        var perfil = PerfilRadio.NORMAL
        var contatoTotal = 0.0; var contatoVisto = 0.0; var energia = 0.0; var abst = 0; var n = 0; var recuos = 0
        val lat = EstatisticaTempo(1024)
        val antes = agente.estatistica
        var anterior: Observacao? = null
        var q = 0.0 // probabilidade de já estar conectado ao vizinho presente
        var i = 0
        while (i < obs.size && n < maximo) {
            val o = obs[i]
            val prev = aprendizCongelado.prever(o)
            // O agente só conhece o movimento do intervalo ANTERIOR, e só enxerga vizinhos que já teria descoberto.
            val p = Percepcao(o.tempoUtcMs, anterior?.emMovimento, o.bateriaPct, o.temperaturaC, prev.p, prev.amostras,
                if (q >= 0.5) anterior?.vizinhos ?: 0 else 0, if (o.temPosicao) 0.0 else null, perfil)
            val d = agente.ciclo(p)
            perfil = d.perfil
            n++
            energia += perfil.fracaoBusca
            if (o.contato) { q += (1 - q) * perfil.fracaoBusca; contatoTotal += 1.0; contatoVisto += q } else q = 0.0
            if (d.abstencao) abst++
            if (d.origem != OrigemDecisao.MODELO && d.origem != OrigemDecisao.REGRAS) recuos++
            lat.registrar(d.latenciaMs)
            aoPasso?.invoke(Passo(o, p, d))
            anterior = o
            i += passo
        }
        val e = agente.estatistica
        val saidas = e.saidasModelo - antes.saidasModelo
        val invalidas = e.saidasInvalidas - antes.saidasInvalidas
        return MetricasEnsaio(agente.motorAtual, n, if (contatoTotal > 0) contatoVisto / contatoTotal else Double.NaN,
            if (n > 0) energia / n else Double.NaN, if (n > 0) abst.toDouble() / n else Double.NaN,
            lat.percentil(0.95), lat.media, if (saidas > 0) invalidas.toDouble() / saidas else Double.NaN, recuos)
    }
}

object EnsaioCegoCsv {
    const val CABECALHO = "motor,decisoes,contatos_aproveitados,energia_relativa,taxa_abstencao,latencia_p95_ms,latencia_media_ms,taxa_invalida,recuos"
    fun linha(m: MetricasEnsaio): String = String.format(Locale.ROOT, "%s,%d,%.4f,%.4f,%.4f,%.2f,%.2f,%s,%d", m.motor.replace(',', ' '), m.decisoes,
        m.contatosAproveitados, m.energiaRelativa, m.taxaAbstencao, m.latenciaP95Ms, m.latenciaMediaMs,
        if (m.taxaInvalida.isNaN()) "" else String.format(Locale.ROOT, "%.4f", m.taxaInvalida), m.recuos)
    fun ler(texto: String): List<MetricasEnsaio> = texto.lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("motor,") }
        .mapNotNull { l -> l.split(',').takeIf { it.size == 9 }?.let { c -> runCatching {
            MetricasEnsaio(c[0], c[1].toInt(), c[2].toDouble(), c[3].toDouble(), c[4].toDouble(), c[5].toDouble(), c[6].toDouble(), c[7].toDoubleOrNull() ?: Double.NaN, c[8].toInt())
        }.getOrNull() } }.toList()
}

/**
 * Lei de Amdahl: com fração paralelizável f, o speedup em n threads é S(n) = 1 / ((1 − f) + f/n).
 * Invertendo para uma medida: f = (1 − 1/S) / (1 − 1/n).
 */
object Amdahl {
    fun speedup(f: Double, n: Int): Double = 1.0 / ((1 - f) + f / n)
    fun fracao(speedup: Double, n: Int): Double = if (n <= 1 || speedup <= 0) Double.NaN else (1 - 1 / speedup) / (1 - 1.0 / n)

    /**
     * Fração paralelizável que melhor explica os speedups medidos, por mínimos quadrados em 1/S:
     * 1/S(n) = 1 − f·(1 − 1/n) é linear em f. Entradas com n = 1 não informam e são ignoradas.
     */
    fun ajustar(threads: IntArray, speedups: DoubleArray): Double {
        var num = 0.0; var den = 0.0
        for (i in threads.indices) {
            if (threads[i] <= 1 || !(speedups[i] > 0)) continue
            val x = 1 - 1.0 / threads[i]
            num += x * (1 - 1 / speedups[i]); den += x * x
        }
        return if (den > 0) (num / den).coerceIn(0.0, 1.0) else Double.NaN
    }
}

/** Tempos de uma configuração do ensaio de speedup: [repeticoes] execuções com [threads] threads. */
data class MedidaSpeedup(val threads: Int, val temposMs: DoubleArray) {
    val mediaMs: Double get() = temposMs.average()
    val desvioMs: Double get() = if (temposMs.size < 2) 0.0 else sqrt(temposMs.sumOf { (it - mediaMs) * (it - mediaMs) } / (temposMs.size - 1))
    override fun equals(other: Any?) = other is MedidaSpeedup && other.threads == threads && other.temposMs.contentEquals(temposMs)
    override fun hashCode() = threads * 31 + temposMs.contentHashCode()
}

/**
 * Ensaio de speedup sobre uma carga do próprio sistema: reconciliar e testar erro grosseiro em muitas
 * janelas, repartidas entre n threads. A parte serial (ler, cortar em janelas, somar o resultado) fica
 * fora das threads de propósito: é ela que a Lei de Amdahl expõe.
 */
object EnsaioSpeedup {
    /** Uma execução: devolve (tempo em ms, soma de verificação). A soma é a mesma para qualquer n: o resultado não depende da paralelização. */
    fun executar(janelas: List<List<RegistroFix>>, threads: Int, voltas: Int = 1, relogioNs: () -> Long = System::nanoTime): Pair<Double, Double> {
        require(threads >= 1 && janelas.isNotEmpty())
        val t0 = relogioNs()
        // Parte serial: preparar a lista de trabalho.
        val trabalho = ArrayList<List<RegistroFix>>(janelas.size * voltas)
        repeat(voltas) { trabalho.addAll(janelas) }
        val pool = Executors.newFixedThreadPool(threads) { Thread(it, "rastro-speedup") }
        val soma: Double
        try {
            val partes = (0 until threads).map { k ->
                pool.submit(Callable {
                    val detector = DetectorErroGrosseiro()
                    var s = 0.0
                    var i = k
                    while (i < trabalho.size) { s += detector.analisar(trabalho[i]).final.rmsResiduoAntesM; i += threads }
                    s
                })
            }
            // Parte serial: agregar na ordem das partes.
            soma = partes.sumOf { it.get() }
        } finally { pool.shutdownNow() }
        return Pair((relogioNs() - t0) / 1e6, soma)
    }

    fun medir(janelas: List<List<RegistroFix>>, configuracoes: List<Int>, repeticoes: Int = 5, voltas: Int = 1): List<MedidaSpeedup> {
        executar(janelas, 1, voltas) // aquecimento: a primeira execução paga a compilação JIT e não conta
        return configuracoes.map { n -> MedidaSpeedup(n, DoubleArray(repeticoes) { executar(janelas, n, voltas).first }) }
    }
}

object SpeedupCsv {
    const val CABECALHO = "ambiente,threads,repeticao,tempo_ms"
    fun linhas(ambiente: String, medidas: List<MedidaSpeedup>): List<String> = medidas.flatMap { m ->
        m.temposMs.mapIndexed { i, t -> String.format(Locale.ROOT, "%s,%d,%d,%.3f", ambiente.replace(',', ' '), m.threads, i + 1, t) }
    }
    /** Agrupa por ambiente. */
    fun ler(texto: String): Map<String, List<MedidaSpeedup>> {
        val bruto = LinkedHashMap<String, LinkedHashMap<Int, ArrayList<Double>>>()
        texto.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("ambiente,") }.forEach { l ->
            val c = l.split(',')
            if (c.size == 4) runCatching { bruto.getOrPut(c[0]) { LinkedHashMap() }.getOrPut(c[1].toInt()) { ArrayList() }.add(c[3].toDouble()) }
        }
        return bruto.mapValues { (_, v) -> v.map { MedidaSpeedup(it.key, it.value.toDoubleArray()) }.sortedBy { it.threads } }
    }
}
