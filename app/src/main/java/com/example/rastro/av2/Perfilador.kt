package com.example.rastro.av2

import java.util.Locale
import java.util.Random
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Estatística de tempos em memória constante: média e desvio por Welford, mínimo, máximo
 * e percentis estimados sobre um reservatório de tamanho fixo (amostragem de reservatório
 * com gerador semeado, logo reprodutível). Não é segura para concorrência: quem usa protege.
 */
class EstatisticaTempo(capacidade: Int = 512, semente: Long = 20261020L) {
    init { require(capacidade > 0) }
    private val amostras = DoubleArray(capacidade)
    private val gerador = Random(semente)
    var n: Long = 0; private set
    var media: Double = 0.0; private set
    private var m2 = 0.0
    var minimo: Double = Double.NaN; private set
    var maximo: Double = Double.NaN; private set

    fun registrar(valor: Double) {
        n++
        val d = valor - media
        media += d / n
        m2 += d * (valor - media)
        if (n == 1L || valor < minimo) minimo = valor
        if (n == 1L || valor > maximo) maximo = valor
        if (n <= amostras.size) amostras[(n - 1).toInt()] = valor
        else {
            val j = (gerador.nextDouble() * n).toLong()
            if (j < amostras.size) amostras[j.toInt()] = valor
        }
    }

    /** Desvio padrão amostral (divisor n − 1); 0 com menos de duas amostras. */
    val desvio: Double get() = if (n < 2) 0.0 else sqrt(m2 / (n - 1))

    /** Percentil p em [0, 1] sobre o reservatório (exato enquanto n ≤ capacidade). */
    fun percentil(p: Double): Double {
        require(p in 0.0..1.0)
        val k = minOf(n, amostras.size.toLong()).toInt()
        if (k == 0) return Double.NaN
        val ordenado = amostras.copyOf(k).also { it.sort() }
        return ordenado[minOf(k - 1, ceil(p * k).toInt().coerceAtLeast(1) - 1)]
    }
}

/**
 * Resumo de uma tarefa periódica, em milissegundos.
 *
 * @property cMediaMs, cDesvioMs, cP95Ms, cP99Ms, cMaxMs tempo de execução Cᵢ (fim − início).
 * @property intervaloMedioMs média do intervalo entre inícios consecutivos (período efetivo).
 * @property jitterDesvioMs desvio padrão desse intervalo; [jitterMaxMs] maior |intervalo − período|.
 * @property respostaMaxMs maior tempo de resposta (fim − liberação), quando a liberação é conhecida.
 * @property prazosPerdidos quantas ativações terminaram depois do prazo.
 */
data class ResumoTarefa(
    val nome: String, val periodoMs: Double, val prazoMs: Double, val ativacoes: Long,
    val cMediaMs: Double, val cDesvioMs: Double, val cP95Ms: Double, val cP99Ms: Double, val cMaxMs: Double,
    val intervaloMedioMs: Double, val jitterDesvioMs: Double, val jitterMaxMs: Double,
    val respostaMaxMs: Double, val prazosPerdidos: Long
)

/**
 * Mede uma tarefa: [registrar] recebe a liberação (quando a tarefa deveria começar; para um
 * sensor é o carimbo da amostra), o início e o fim reais, todos no mesmo relógio monotônico em ns.
 * Sem liberação conhecida, o tempo de resposta é contado a partir do início.
 */
class MedidorTarefa(val nome: String, val periodoMs: Double, val prazoMs: Double) {
    private var execucao = EstatisticaTempo()
    private var intervalo = EstatisticaTempo()
    private var inicioAnteriorNs = 0L
    private var jitterMax = 0.0
    private var respostaMax = 0.0
    private var perdidos = 0L

    @Synchronized fun registrar(inicioNs: Long, fimNs: Long, liberacaoNs: Long = inicioNs) {
        execucao.registrar((fimNs - inicioNs) / 1e6)
        if (inicioAnteriorNs != 0L) {
            val dt = (inicioNs - inicioAnteriorNs) / 1e6
            intervalo.registrar(dt)
            val desvio = kotlin.math.abs(dt - periodoMs)
            if (desvio > jitterMax) jitterMax = desvio
        }
        inicioAnteriorNs = inicioNs
        val resposta = (fimNs - minOf(liberacaoNs, inicioNs)) / 1e6
        if (resposta > respostaMax) respostaMax = resposta
        if (resposta > prazoMs) perdidos++
    }

    /** Executa [bloco] medindo início e fim com [relogioNs]. Exceções passam, mas a medição é registrada. */
    inline fun <T> medir(relogioNs: () -> Long, liberacaoNs: Long? = null, bloco: () -> T): T {
        val t0 = relogioNs()
        try { return bloco() } finally { registrar(t0, relogioNs(), liberacaoNs ?: t0) }
    }

    /** Zera as estatísticas (início de um ensaio); a tarefa continua registrada. */
    @Synchronized fun reiniciar() {
        execucao = EstatisticaTempo(); intervalo = EstatisticaTempo()
        inicioAnteriorNs = 0L; jitterMax = 0.0; respostaMax = 0.0; perdidos = 0L
    }

    @Synchronized fun resumo() = ResumoTarefa(nome, periodoMs, prazoMs, execucao.n,
        execucao.media, execucao.desvio, execucao.percentil(0.95), execucao.percentil(0.99),
        if (execucao.n == 0L) 0.0 else execucao.maximo,
        if (intervalo.n == 0L) Double.NaN else intervalo.media, intervalo.desvio, jitterMax, respostaMax, perdidos)
}

/** Registro das tarefas periódicas do nó. A lista de tarefas é fixa depois da partida: memória constante. */
/**
 * Grade de liberação de uma tarefa de taxa fixa, no relógio do próprio executor: o
 * `ScheduledThreadPoolExecutor` agenda pelo `System.nanoTime()`, que para quando o aparelho suspende.
 * A k-ésima ativação foi liberada em base + k·T. Contar a liberação com um relógio que anda durante a
 * suspensão (`SystemClock.elapsedRealtimeNanos()`) somava um atraso falso a cada suspensão, que nunca
 * mais saía (relatório da AV2, seção 7).
 */
class GradeTaxaFixa(private val baseNs: Long, private val periodoNs: Long) {
    private var k = 0L

    /** Liberação nominal da próxima ativação: chame uma vez por ativação, na thread da tarefa. */
    @Synchronized fun proxima(): Long = baseNs + (k++) * periodoNs
}

class Perfilador {
    private val tarefas = LinkedHashMap<String, MedidorTarefa>()
    @Synchronized fun tarefa(nome: String, periodoMs: Double, prazoMs: Double = periodoMs): MedidorTarefa =
        tarefas.getOrPut(nome) { MedidorTarefa(nome, periodoMs, prazoMs) }
    @Synchronized fun resumo(): List<ResumoTarefa> = tarefas.values.map { it.resumo() }
    @Synchronized fun reiniciar() = tarefas.values.forEach { it.reiniciar() }
}

/** CSV das tarefas medidas: uma linha por tarefa e por condição de carga. */
object TarefasCsv {
    const val CABECALHO = "tempo_utc_ms,carga,tarefa,periodo_ms,prazo_ms,ativacoes,c_media_ms,c_desvio_ms,c_p95_ms,c_p99_ms,c_max_ms," +
        "intervalo_medio_ms,jitter_desvio_ms,jitter_max_ms,resposta_max_ms,prazos_perdidos"

    data class Linha(val tempoUtcMs: Long, val carga: String, val resumo: ResumoTarefa)

    fun linha(tempoUtcMs: Long, carga: String, r: ResumoTarefa): String = listOf(tempoUtcMs.toString(), carga, r.nome,
        f(r.periodoMs), f(r.prazoMs), r.ativacoes.toString(), f(r.cMediaMs), f(r.cDesvioMs), f(r.cP95Ms), f(r.cP99Ms), f(r.cMaxMs),
        f(r.intervaloMedioMs), f(r.jitterDesvioMs), f(r.jitterMaxMs), f(r.respostaMaxMs), r.prazosPerdidos.toString()).joinToString(",")

    fun ler(texto: String): List<Linha> = texto.lines().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("tempo_utc_ms") }
        .mapNotNull { l ->
            val c = l.split(',')
            if (c.size != 16) return@mapNotNull null
            runCatching {
                Linha(c[0].toLong(), c[1], ResumoTarefa(c[2], c[3].toDouble(), c[4].toDouble(), c[5].toLong(), c[6].toDouble(), c[7].toDouble(),
                    c[8].toDouble(), c[9].toDouble(), c[10].toDouble(), c[11].toDouble(), c[12].toDouble(), c[13].toDouble(), c[14].toDouble(), c[15].toLong()))
            }.getOrNull()
        }

    private fun f(v: Double) = if (v.isNaN()) "NaN" else String.format(Locale.ROOT, "%.4f", v)
}

/** Tarefa para a análise de prioridade fixa: período T, prazo D ≤ T e tempo de execução C (use o pior medido). */
data class TarefaRm(val nome: String, val periodoMs: Double, val prazoMs: Double, val cMs: Double) {
    init { require(periodoMs > 0 && prazoMs > 0 && cMs >= 0) { "tarefa inválida: $nome" } }
}

data class RespostaRm(val tarefa: TarefaRm, val prioridade: Int, val respostaMs: Double, val escalonavel: Boolean, val bloqueioMs: Double = 0.0)

/**
 * @property utilizacao U = Σ Cᵢ/Tᵢ.
 * @property limiteLiuLayland n·(2^(1/n) − 1): se U ≤ limite, o conjunto é escalonável (condição suficiente).
 * @property respostas tempo de resposta de cada tarefa, da maior prioridade para a menor.
 */
data class AnaliseRm(val utilizacao: Double, val limiteLiuLayland: Double, val respostas: List<RespostaRm>) {
    val escalonavel: Boolean get() = respostas.all { it.escalonavel }
}

/**
 * Análise de escalonabilidade por prioridade fixa, Rate Monotonic (período menor, prioridade maior),
 * em UM processador. Tempo de resposta pela recorrência de Burns e Wellings:
 *   Rᵢ = Cᵢ + B + Σ_{j ∈ hp(i)} ⌈Rᵢ/Tⱼ⌉·Cⱼ
 * onde Cᵢ é o tempo de execução da tarefa i, B o maior bloqueio por região crítica, hp(i) as tarefas
 * de prioridade maior e Tⱼ o período delas. Itera a partir de Rᵢ = Cᵢ até convergir ou passar do prazo.
 *
 * [grupos]: conjuntos de tarefas que dividem uma thread e não se interrompem. Para elas, o bloqueio da tarefa i é o
 * maior C das tarefas de prioridade MENOR no mesmo grupo: a de menor prioridade pode já ter começado.
 */
object AnaliseEscalonabilidade {
    /**
     * Tarefas periódicas do aplicativo que dividem uma thread: o executor "rastro-av2" e a thread principal
     * (o fixo GNSS chega pelo LocationManager e a presença é um Handler, os dois na thread principal).
     */
    val GRUPOS_APLICATIVO: List<Set<String>> = listOf(
        setOf("controle-termico", "agente", "relogio-frota", "aprendizado"),
        setOf("fixo-gnss", "presenca-malha"))

    fun analisar(tarefas: List<TarefaRm>, bloqueioMs: Double = 0.0, grupos: List<Set<String>> = emptyList()): AnaliseRm {
        require(tarefas.isNotEmpty())
        val ordem = tarefas.sortedWith(compareBy<TarefaRm> { it.periodoMs }.thenBy { it.nome })
        val u = ordem.sumOf { it.cMs / it.periodoMs }
        val n = ordem.size
        val respostas = ordem.mapIndexed { i, t ->
            val menores = ordem.drop(i + 1)
            val b = bloqueioMs + (grupos.filter { t.nome in it }.flatMap { g -> menores.filter { it.nome in g } }.maxOfOrNull { it.cMs } ?: 0.0)
            var r = t.cMs + b
            var ok = true
            while (true) {
                val novo = t.cMs + b + ordem.subList(0, i).sumOf { ceil(r / it.periodoMs) * it.cMs }
                if (novo > t.prazoMs) { r = novo; ok = false; break }
                if (novo <= r + 1e-9) { r = novo; break }
                r = novo
            }
            RespostaRm(t, i + 1, r, ok, b)
        }
        return AnaliseRm(u, n * (2.0.pow(1.0 / n) - 1), respostas)
    }
}
