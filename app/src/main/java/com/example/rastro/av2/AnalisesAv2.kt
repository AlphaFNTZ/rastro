package com.example.rastro.av2

import com.example.rastro.av1.Estatistica
import com.example.rastro.av1.Reconciliador
import com.example.rastro.av1.RegistroFix
import com.example.rastro.av1.SaidaEvidencias.data
import com.example.rastro.av1.SaidaEvidencias.f
import com.example.rastro.av1.SaidaEvidencias.pct
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Gráfico SVG mínimo (linhas, pontos e barras de erro), sem dependência. Cores fixas e legíveis em impressão. */
class GraficoSvg(val titulo: String, val rotuloX: String, val rotuloY: String, val largura: Int = 720, val altura: Int = 400) {
    data class Serie(val nome: String, val x: DoubleArray, val y: DoubleArray, val cor: String, val linha: Boolean = true, val pontos: Boolean = false,
                     val erro: DoubleArray? = null, val degraus: Boolean = false, val tracejada: Boolean = false)
    private val series = ArrayList<Serie>()
    var xMin: Double? = null; var xMax: Double? = null; var yMin: Double? = null; var yMax: Double? = null
    var rotulosX: Map<Double, String>? = null

    fun serie(s: Serie) = apply { series.add(s) }

    fun svg(): String {
        val ml = 70.0; val mr = 20.0; val mt = 46.0; val mb = 70.0
        val w = largura - ml - mr; val h = altura - mt - mb
        val xs = series.flatMap { it.x.toList() }.filter { it.isFinite() }; val ys = series.flatMap { s -> s.y.indices.flatMap { i -> listOf(s.y[i] - (s.erro?.get(i) ?: 0.0), s.y[i] + (s.erro?.get(i) ?: 0.0)) } }.filter { it.isFinite() }
        val x0 = xMin ?: xs.minOrNull() ?: 0.0; val x1 = (xMax ?: xs.maxOrNull() ?: 1.0).let { if (it == x0) x0 + 1 else it }
        val y0r = yMin ?: ys.minOrNull() ?: 0.0; val y1r = (yMax ?: ys.maxOrNull() ?: 1.0).let { if (it == y0r) y0r + 1 else it }
        val (y0, y1, passo) = escala(y0r, y1r)
        fun px(x: Double) = ml + (x - x0) / (x1 - x0) * w
        fun py(y: Double) = mt + (y1 - y) / (y1 - y0) * h
        val sb = StringBuilder()
        sb.append("""<svg xmlns="http://www.w3.org/2000/svg" width="$largura" height="$altura" viewBox="0 0 $largura $altura" font-family="Helvetica, Arial, sans-serif">""")
        sb.append("""<rect width="100%" height="100%" fill="white"/>""")
        sb.append("""<text x="${largura / 2}" y="24" text-anchor="middle" font-size="15" font-weight="bold">${esc(titulo)}</text>""")
        var yt = y0
        while (yt <= y1 + passo * 1e-9) {
            sb.append("""<line x1="$ml" y1="${n(py(yt))}" x2="${ml + w}" y2="${n(py(yt))}" stroke="#e0e0e0"/>""")
            sb.append("""<text x="${ml - 6}" y="${n(py(yt) + 4)}" text-anchor="end" font-size="11">${fmt(yt, passo)}</text>""")
            yt += passo
        }
        val rx = rotulosX
        if (rx != null) rx.forEach { (x, t) -> sb.append("""<text x="${n(px(x))}" y="${n(mt + h + 16)}" text-anchor="middle" font-size="11">${esc(t)}</text>""") }
        else { val (a, b, p) = escala(x0, x1); var xt = a; while (xt <= b + p * 1e-9) { if (xt >= x0 - p * 1e-9 && xt <= x1 + p * 1e-9) sb.append("""<text x="${n(px(xt))}" y="${n(mt + h + 16)}" text-anchor="middle" font-size="11">${fmt(xt, p)}</text>"""); xt += p } }
        sb.append("""<rect x="$ml" y="$mt" width="$w" height="$h" fill="none" stroke="#333"/>""")
        sb.append("""<text x="${ml + w / 2}" y="${altura - 30}" text-anchor="middle" font-size="12">${esc(rotuloX)}</text>""")
        sb.append("""<text transform="translate(16 ${mt + h / 2}) rotate(-90)" text-anchor="middle" font-size="12">${esc(rotuloY)}</text>""")
        series.forEachIndexed { k, s ->
            val pts = s.x.indices.filter { s.x[it].isFinite() && s.y[it].isFinite() }
            if (s.linha && pts.size > 1) {
                // Um ponto não finito interrompe a linha: o trecho seguinte começa um novo subcaminho.
                val d = StringBuilder(); var novo = true
                s.x.indices.forEach { j ->
                    if (!s.x[j].isFinite() || !s.y[j].isFinite()) { novo = true; return@forEach }
                    if (novo) { d.append(" M${n(px(s.x[j]))},${n(py(s.y[j]))}"); novo = false }
                    else if (s.degraus) d.append(" H${n(px(s.x[j]))} V${n(py(s.y[j]))}") else d.append(" L${n(px(s.x[j]))},${n(py(s.y[j]))}")
                }
                sb.append("""<path d="$d" fill="none" stroke="${s.cor}" stroke-width="1.8"${if (s.tracejada) " stroke-dasharray=\"6 4\"" else ""}/>""")
            }
            if (s.pontos) pts.forEach { j -> sb.append("""<circle cx="${n(px(s.x[j]))}" cy="${n(py(s.y[j]))}" r="3.2" fill="${s.cor}"/>""") }
            s.erro?.let { e -> pts.forEach { j ->
                val a = py(s.y[j] - e[j]); val b = py(s.y[j] + e[j]); val x = px(s.x[j])
                sb.append("""<line x1="${n(x)}" y1="${n(a)}" x2="${n(x)}" y2="${n(b)}" stroke="${s.cor}" stroke-width="1.5"/><line x1="${n(x - 5)}" y1="${n(a)}" x2="${n(x + 5)}" y2="${n(a)}" stroke="${s.cor}"/><line x1="${n(x - 5)}" y1="${n(b)}" x2="${n(x + 5)}" y2="${n(b)}" stroke="${s.cor}"/>""")
            } }
            sb.append("""<rect x="${ml + 8}" y="${mt + 8 + k * 18}" width="12" height="12" fill="${s.cor}"/><text x="${ml + 26}" y="${mt + 18 + k * 18}" font-size="11">${esc(s.nome)}</text>""")
        }
        sb.append("</svg>\n")
        return sb.toString()
    }

    companion object {
        fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        private fun n(v: Double) = String.format(Locale.ROOT, "%.1f", v)
        private fun fmt(v: Double, passo: Double): String = if (passo >= 1) String.format(Locale.ROOT, "%.0f", v) else if (passo >= 0.1) String.format(Locale.ROOT, "%.1f", v) else String.format(Locale.ROOT, "%.2f", v)
        /** Escala "redonda": passo 1, 2 ou 5 × 10^k com ~5 divisões. */
        fun escala(a: Double, b: Double): Triple<Double, Double, Double> {
            val bruto = (b - a) / 5
            val p10 = Math.pow(10.0, floor(Math.log10(bruto)))
            val passo = listOf(1.0, 2.0, 5.0, 10.0).map { it * p10 }.first { it >= bruto }
            return Triple(floor(a / passo) * passo, ceil(b / passo) * passo, passo)
        }
    }
}

/**
 * As análises da AV2, de registro a Markdown. Entrada: os CSV que o aplicativo grava (e os decifrados pela
 * exportação). Saída: as tabelas e figuras exigidas em 10.3 do roteiro, com a origem de cada número.
 */
object AnalisesAv2 {
    private fun r(v: Double, c: Int = 2) = f(v, c)

    // ------------------------------------------------------------------ capacidade 6
    fun tarefas(linhas: List<TarefasCsv.Linha>, origem: String): String = buildString {
        if (linhas.isEmpty()) { appendLine("Sem medidas de tarefas."); return@buildString }
        val porCarga = linhas.groupBy { it.carga }
        for ((carga, l) in porCarga) {
            val ultimo = l.groupBy { it.tempoUtcMs }.maxByOrNull { it.key }!!.value
            appendLine("**Carga: $carga** (medido em ${data(ultimo.first().tempoUtcMs)}, $origem)")
            appendLine()
            appendLine("| Tarefa | T (ms) | D (ms) | Ativações | C média ± dp (ms) | C p99 (ms) | C máx (ms) | Jitter dp (ms) | Jitter máx (ms) | R máx medido (ms) | Prazos perdidos |")
            appendLine("|---|---|---|---|---|---|---|---|---|---|---|")
            ultimo.sortedBy { it.resumo.periodoMs }.forEach { t -> val x = t.resumo
                appendLine("| ${x.nome} | ${r(x.periodoMs, 0)} | ${r(x.prazoMs, 0)} | ${x.ativacoes} | ${r(x.cMediaMs, 3)} ± ${r(x.cDesvioMs, 3)} | ${r(x.cP99Ms, 3)} | ${r(x.cMaxMs, 3)} | ${r(x.jitterDesvioMs, 2)} | ${r(x.jitterMaxMs, 2)} | ${r(x.respostaMaxMs, 2)} | ${x.prazosPerdidos} |")
            }
            val a = AnaliseEscalonabilidade.analisar(ultimo.map { TarefaRm(it.resumo.nome, it.resumo.periodoMs, it.resumo.prazoMs, it.resumo.cMaxMs) },
                grupos = AnaliseEscalonabilidade.GRUPOS_APLICATIVO)
            appendLine()
            appendLine("Tempo de resposta calculado por prioridade fixa (Rate Monotonic, período menor = prioridade maior), num processador, com o C **máximo** medido. " +
                "Tarefas que dividem uma thread não se interrompem: controle térmico, agente, relógio da frota e aprendizado (\"rastro-av2\"); fixo GNSS e presença (thread principal). " +
                "Cada uma pode esperar a de menor prioridade da mesma thread que já começou (bloqueio B).")
            appendLine()
            appendLine("| Prioridade | Tarefa | C máx (ms) | B (ms) | T = D (ms) | R calculado (ms) | R ≤ D? |")
            appendLine("|---|---|---|---|---|---|---|")
            a.respostas.forEach { appendLine("| ${it.prioridade} | ${it.tarefa.nome} | ${r(it.tarefa.cMs, 3)} | ${r(it.bloqueioMs, 3)} | ${r(it.tarefa.periodoMs, 0)} | ${r(it.respostaMs, 3)} | ${if (it.escalonavel) "sim" else "**não**"} |") }
            appendLine()
            appendLine("Utilização U = Σ Cᵢ/Tᵢ = ${r(a.utilizacao, 4)}; limite de Liu e Layland para ${a.respostas.size} tarefas: ${r(a.limiteLiuLayland, 3)}. " +
                "**Conclusão: o conjunto ${if (a.escalonavel) "é escalonável" else "NÃO é escalonável"}** pela análise de tempo de resposta. " +
                "Prazos perdidos medidos: ${ultimo.sumOf { it.resumo.prazosPerdidos }}.")
            appendLine()
        }
    }

    // ------------------------------------------------------------------ capacidade 7
    data class ResultadoAprendizado(val markdown: String, val svg: String)

    fun aprendizado(obs: List<Observacao>, corteUtcMs: Long, dataCongelamento: String): ResultadoAprendizado {
        val todas = obs.distinctBy { it.tempoUtcMs }.sortedBy { it.tempoUtcMs }
        val treino = todas.filter { it.tempoUtcMs < corteUtcMs }; val retido = todas.filter { it.tempoUtcMs >= corteUtcMs }
        val aprendiz = Aprendiz()
        // Memória constante: tamanho do estado depois de cada dia de treino.
        val tamanhos = ArrayList<Triple<Long, Int, Int>>()
        fun diaBrt(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(ModeloEncontros.FUSO).toLocalDate()
        treino.forEachIndexed { i, o ->
            aprendiz.observar(o)
            // Retrato ao fim de cada dia (fuso de Brasília).
            if (i == treino.lastIndex || diaBrt(treino[i + 1].tempoUtcMs) != diaBrt(o.tempoUtcMs))
                tamanhos.add(Triple(o.tempoUtcMs, aprendiz.encontros.tamanhoEstado, aprendiz.serializar().length))
        }
        val res = AvaliacaoPredicao.avaliar(treino, retido)
        // Curva da previsão no primeiro dia retido.
        val primeiroDia = retido.filter { it.radioContinuo }.let { r -> if (r.isEmpty()) r else r.filter { it.tempoUtcMs - r.first().tempoUtcMs < 86_400_000L } }
        val g = GraficoSvg("Previsão de contato num dia retido (o modelo não viu este dia)", "hora do dia (BRT)", "probabilidade / contato observado")
        g.yMin = 0.0; g.yMax = 1.0
        if (primeiroDia.isNotEmpty()) {
            val h = DoubleArray(primeiroDia.size) { horaDoDia(primeiroDia[it].tempoUtcMs) }
            g.serie(GraficoSvg.Serie("previsto", h, DoubleArray(primeiroDia.size) { aprendiz.prever(primeiroDia[it]).p }, "#1f5fa8"))
            g.serie(GraficoSvg.Serie("contato observado (1) ou não (0)", h, DoubleArray(primeiroDia.size) { if (primeiroDia[it].contato) 1.0 else 0.0 }, "#c62828", linha = false, pontos = true))
            g.xMin = 0.0; g.xMax = 24.0
        }
        val md = buildString {
            appendLine("Separação congelada em **$dataCongelamento** (arquivo `corte.txt`, comitado antes de rodar esta avaliação): treino até ${data(corteUtcMs - 1)}, retido a partir de ${data(corteUtcMs)}.")
            appendLine()
            appendLine("| | Treino | Retido |")
            appendLine("|---|---|---|")
            appendLine("| Observações (1 por minuto) | ${treino.size} | ${retido.size} |")
            appendLine("| Válidas (rádio em busca contínua) | ${res.observacoesTreino} | ${res.observacoesRetidas} |")
            appendLine("| Frequência de contato | ${pct(res.frequenciaTreino)} | ${pct(res.frequenciaRetida)} |")
            appendLine("| Período | ${data(treino.firstOrNull()?.tempoUtcMs)} a ${data(treino.lastOrNull()?.tempoUtcMs)} | ${data(retido.firstOrNull()?.tempoUtcMs)} a ${data(retido.lastOrNull()?.tempoUtcMs)} |")
            appendLine()
            appendLine("**Padrão recorrente descoberto** (lugares por agrupamento incremental, raio de ${r(aprendiz.lugares.raioM, 0)} m; ${res.lugares} lugar(es)):")
            appendLine()
            appendLine("| Lugar | Faixa | Dia | P(contato) | Observações |")
            appendLine("|---|---|---|---|---|")
            aprendiz.encontros.celulas().take(10).forEach { (c, p, n) ->
                appendLine("| ${if (c.lugar < 0) "em trânsito" else "lugar ${c.lugar + 1}"} | ${ModeloEncontros.rotuloFaixa(c.faixa)} | ${if (c.fimDeSemana) "fim de semana" else "dia útil"} | ${pct(p)} | $n |")
            }
            appendLine()
            appendLine("**Predição nos dados retidos** (prevê antes de ver cada observação; o modelo fica congelado):")
            appendLine()
            appendLine("| Métrica | Modelo aprendido | Linha de base (frequência do treino) |")
            appendLine("|---|---|---|")
            appendLine("| Brier (menor é melhor; 0,25 = moeda) | ${r(res.brier, 4)} | ${r(res.brierBase, 4)} |")
            appendLine("| Acurácia com corte em 0,5 | ${pct(res.acuracia)} | ${pct(res.acuraciaBase)} |")
            appendLine()
            appendLine("Ganho sobre a linha de base (Brier skill score): **${if (res.ganho.isNaN()) "—" else pct(res.ganho)}**.")
            appendLine()
            appendLine("**Memória constante:** o estado tem ${res.tamanhoEstado} valores do começo ao fim (tabela de tamanho fixo). Tamanho serializado ao fim de cada dia de treino:")
            appendLine()
            appendLine("| Dia | Observações até aqui | Valores no estado | Bytes serializados |")
            appendLine("|---|---|---|---|")
            var acumuladas = 0
            tamanhos.forEach { (t, v, b) -> acumuladas = treino.count { it.tempoUtcMs <= t }; appendLine("| ${data(t).take(10)} | $acumuladas | $v | $b |") }
        }
        return ResultadoAprendizado(md, g.svg())
    }

    private fun horaDoDia(utcMs: Long): Double {
        val z = java.time.Instant.ofEpochMilli(utcMs).atZone(ModeloEncontros.FUSO)
        return z.hour + z.minute / 60.0
    }

    // ------------------------------------------------------------------ capacidade 8
    data class LinhaDecisaoMarcada(val linha: DecisaoCsv.Linha, val injetada: Boolean)

    fun lerDecisoesMarcadas(texto: String): List<LinhaDecisaoMarcada> {
        val saida = ArrayList<LinhaDecisaoMarcada>(); var marcar = false
        texto.lineSequence().forEach { l ->
            when {
                l.startsWith("# injetada") -> marcar = true
                l.startsWith("#") || l.startsWith("tempo_utc_ms") || l.isBlank() -> {}
                else -> { DecisaoCsv.ler(l).firstOrNull()?.let { saida.add(LinhaDecisaoMarcada(it, marcar)) }; marcar = false }
            }
        }
        return saida
    }

    fun catalogo(): String = buildString {
        appendLine("**Catálogo de ferramentas** (o único caminho pelo qual um motor age; a saída de qualquer motor passa pelo mesmo validador):")
        appendLine()
        appendLine("| Ferramenta | O que faz | Argumentos |")
        appendLine("|---|---|---|")
        Ferramenta.entries.forEach { appendLine("| `${it.nome}` | ${it.descricao} | `${it.esquema}` |") }
        appendLine()
    }

    fun agente(decisoes: List<LinhaDecisaoMarcada>, origem: String, comCatalogo: Boolean = true): String = buildString {
        if (comCatalogo) append(catalogo())
        if (decisoes.isEmpty()) { appendLine("Sem decisões registradas."); return@buildString }
        val porMotor = decisoes.filter { !it.injetada }.groupBy { if (it.linha.origem == OrigemDecisao.REGRAS) "regras (sem modelo)" else "com modelo carregado" }
        appendLine("Decisões registradas ($origem):")
        appendLine()
        appendLine("| Situação | Decisões | Pelo modelo | Saída inválida | Estouro de tempo | Exceção | Modelo ocupado | Abstenções | Latência p50 (ms) | p95 (ms) | máx (ms) |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|")
        for ((rot, l) in porMotor) {
            val lat = l.map { it.linha.latenciaMs }.sorted()
            fun q(p: Double) = if (lat.isEmpty()) Double.NaN else lat[min(lat.size - 1, (p * lat.size).toInt())]
            appendLine("| $rot | ${l.size} | ${l.count { it.linha.origem == OrigemDecisao.MODELO }} | ${l.count { it.linha.origem == OrigemDecisao.RECUO_INVALIDA }} | " +
                "${l.count { it.linha.origem == OrigemDecisao.RECUO_TEMPO }} | ${l.count { it.linha.origem == OrigemDecisao.RECUO_EXCECAO }} | ${l.count { it.linha.origem == OrigemDecisao.RECUO_OCUPADO }} | " +
                "${l.count { it.linha.abstencao }} | ${r(q(0.5), 0)} | ${r(q(0.95), 0)} | ${r(lat.lastOrNull() ?: Double.NaN, 0)} |")
        }
        val respondeu = decisoes.count { it.linha.origem == OrigemDecisao.MODELO || it.linha.origem == OrigemDecisao.RECUO_INVALIDA }
        val invalidas = decisoes.count { it.linha.origem == OrigemDecisao.RECUO_INVALIDA }
        appendLine()
        appendLine("**Taxa de saída inválida do modelo:** $invalidas de $respondeu respostas dentro do orçamento = ${if (respondeu > 0) pct(invalidas.toDouble() / respondeu) else "—"}" +
            (if (respondeu < 100) " (**menos de 100 decisões: o roteiro pede pelo menos 100**)" else "") + ".")
        appendLine()
        val exemplos = decisoes.filter { it.linha.origem != OrigemDecisao.MODELO && it.linha.origem != OrigemDecisao.REGRAS }.take(4) +
            decisoes.filter { it.linha.abstencao }.take(2)
        if (exemplos.isNotEmpty()) {
            appendLine("Trechos do registro mostrando o recuo seguro e a abstenção:")
            appendLine()
            appendLine("```")
            exemplos.distinct().forEach { e -> val l = e.linha
                appendLine("${data(l.tempoUtcMs)} ${l.origem} motor=${l.motor} ferramenta=${l.ferramenta} perfil=${l.perfil} ${r(l.latenciaMs, 0)} ms" +
                    (if (l.motivoRecuo.isNotBlank()) " recuo=\"${l.motivoRecuo}\"" else "") + (if (e.injetada) " [percepção injetada]" else "") +
                    (l.bruto?.let { " saída=\"${it.replace('\n', ' ').take(120)}\"" } ?: ""))
            }
            appendLine("```")
        }
    }

    // ------------------------------------------------------------------ capacidade 9
    fun relogio(linhas: List<RelogioCsv.Linha>, origem: String): String = buildString {
        if (linhas.isEmpty()) { appendLine("Sem trocas de relógio registradas."); return@buildString }
        appendLine("Diferença de relógio medida por troca de quatro carimbos a cada 30 s ($origem). Diferença > 0: o vizinho está adiantado.")
        appendLine()
        appendLine("| Vizinho | Medidas | Período | Diferença mediana (ms) | Atraso de ida e volta mediano (ms) | Incerteza (atraso/2, ms) | Deriva (ppm) | Desvio do ajuste (ms) |")
        appendLine("|---|---|---|---|---|---|---|---|")
        linhas.groupBy { it.no }.forEach { (no, l0) ->
            val l = l0.sortedBy { it.tempoUtcMs }
            val dif = l.map { it.diferencaMs }.sorted(); val atr = l.map { it.atrasoMs }.sorted()
            val der = SincroniaRelogio.deriva(l.map { it.tempoUtcMs }.toLongArray(), l.map { it.diferencaMs }.toDoubleArray())
            appendLine("| $no | ${l.size} | ${data(l.first().tempoUtcMs)} a ${data(l.last().tempoUtcMs).takeLast(8)} | ${r(dif[dif.size / 2], 1)} | ${r(atr[atr.size / 2], 1)} | ${r(atr[atr.size / 2] / 2, 1)} | " +
                "${der?.let { r(it.first, 1) } ?: "— (precisa de ≥ 3 medidas em ≥ 60 s)"} | ${der?.let { r(it.third, 1) } ?: "—"} |")
        }
    }

    fun fusao(linhas: List<FusaoCsv.Linha>, origem: String): String = buildString {
        if (linhas.isEmpty()) { appendLine("Sem SOS recebidos."); return@buildString }
        appendLine("**Antes da fusão:** cada chegada de SOS a este nó ($origem).")
        appendLine()
        appendLine("| Recebido (BRT) | SOS | Origem | Via | Emitido (relógio da origem) | Diferença de relógio (ms) | Emitido corrigido | Alerta |")
        appendLine("|---|---|---|---|---|---|---|---|")
        linhas.forEach { appendLine("| ${data(it.recebidoLocalMs)} | ${it.sos} | ${it.origem} | ${it.via} | ${data(it.emitidoOrigemMs)} | ${it.diferencaRelogioMs?.let { d -> r(d, 0) } ?: "não medida"} | ${data(it.emitidoCorrigidoMs)} | ${it.alerta} |") }
        appendLine()
        appendLine("**Depois da fusão:** ${linhas.size} chegada(s) viraram ${linhas.map { it.alerta }.distinct().size} alerta(s).")
        appendLine()
        appendLine("| Alerta | Chegadas | SOS distintos | Vias |")
        appendLine("|---|---|---|---|")
        linhas.groupBy { it.alerta }.forEach { (a, l) -> val u = l.last(); appendLine("| $a | ${u.observacoes} | ${u.mensagens} | ${u.vias} |") }
    }

    fun cifra(arquivoCifrado: String, linhaCifrada: String, linhaClara: String): String = buildString {
        appendLine("Amostra de `$arquivoCifrado` (primeira linha de dados). No disco, Base64 de IV (12 bytes) ‖ texto cifrado ‖ etiqueta GCM (16 bytes):")
        appendLine()
        appendLine("```")
        appendLine(linhaCifrada)
        appendLine("```")
        appendLine()
        appendLine("A mesma linha decifrada pela exportação do aplicativo (chave no AndroidKeyStore, não exportável):")
        appendLine()
        appendLine("```")
        appendLine(linhaClara)
        appendLine("```")
    }

    // ------------------------------------------------------------------ capacidade 10
    fun ensaioCego(m: List<MetricasEnsaio>, cabecalho: String, regrasNaJvm: MetricasEnsaio?): String = buildString {
        appendLine("Ensaio cego nos dados retidos ($cabecalho). As quatro métricas são as mesmas para os dois motores:")
        appendLine()
        appendLine("| Motor | Decisões | Contatos aproveitados ↑ | Energia relativa do rádio ↓ | Taxa de abstenção | Latência p95 (ms) ↓ | Saída inválida | Recuos |")
        appendLine("|---|---|---|---|---|---|---|---|")
        m.forEach { appendLine("| ${it.motor} | ${it.decisoes} | ${pct(it.contatosAproveitados)} | ${pct(it.energiaRelativa)} | ${pct(it.taxaAbstencao)} | ${r(it.latenciaP95Ms, 0)} | ${if (it.taxaInvalida.isNaN()) "—" else pct(it.taxaInvalida)} | ${it.recuos} |") }
        appendLine("| busca contínua (referência, sem agente) | — | 100% | 100% | — | — | — | — |")
        regrasNaJvm?.let {
            appendLine()
            appendLine("Reprodutibilidade: o mesmo ensaio do motor de regras refeito no computador (JVM), com os mesmos dados retidos, dá contatos ${pct(it.contatosAproveitados)}, " +
                "energia ${pct(it.energiaRelativa)} e abstenção ${pct(it.taxaAbstencao)} em ${it.decisoes} decisões (a latência é do computador e não se compara).")
        }
        val reg = m.firstOrNull { it.motor == "regras" }; val mod = m.firstOrNull { it.motor != "regras" }
        appendLine()
        if (reg != null && mod != null) {
            appendLine("**O modelo agregou alguma coisa?** Eficiência (contatos aproveitados por unidade de energia): regras ${r(reg.eficiencia, 2)}, modelo ${r(mod.eficiencia, 2)}; " +
                "contatos ${pct(reg.contatosAproveitados)} × ${pct(mod.contatosAproveitados)}; energia ${pct(reg.energiaRelativa)} × ${pct(mod.energiaRelativa)}; " +
                "latência p95 ${r(reg.latenciaP95Ms, 0)} ms × ${r(mod.latenciaP95Ms, 0)} ms. " +
                "Critério fixado em 19/11/2026, antes da coleta (D-37): o modelo agrega se a eficiência for ao menos 5% maior que a das regras " +
                "SEM perder mais de 5 pontos percentuais de contatos aproveitados. " +
                // As regras decidem em microssegundos: abaixo de 1 ms, a razão entre as latências não diz nada.
                (if (reg.latenciaP95Ms < 1.0) "a latência p95 de ${r(mod.latenciaP95Ms, 0)} ms, contra menos de 1 ms das regras"
                 else "${r(mod.latenciaP95Ms / reg.latenciaP95Ms, 0)} vezes a latência p95").let { custo ->
                    if (Validacao.modeloAgrega(reg, mod)) "**Por esse critério, nestes dados o modelo agregou**, ao custo de $custo."
                    else "**Por esse critério, nestes dados o modelo não agregou**, e custou $custo."
                })
        } else appendLine("Sem o motor com modelo neste ensaio: a comparação fica entre as regras e a busca contínua (teto do nível Bom no item 8, seção 6.7 do roteiro).")
    }

    data class ResultadoSpeedup(val markdown: String, val svg: String)

    fun speedup(medidas: Map<String, List<MedidaSpeedup>>): ResultadoSpeedup {
        val g = GraficoSvg("Speedup da reconciliação em lote (média ± desvio de 5 repetições)", "threads", "speedup S(n) = T(1) / T(n)")
        g.xMin = 0.5; g.yMin = 0.0
        val cores = listOf("#1f5fa8", "#c62828", "#2e7d32", "#6a1b9a")
        val md = StringBuilder()
        md.appendLine("| Aparelho | Threads | Tempo médio (ms) | Desvio (ms) | Speedup | Desvio do speedup | Fração paralelizável por esta configuração |")
        md.appendLine("|---|---|---|---|---|---|---|")
        var k = 0
        for ((amb, l) in medidas) {
            val base = l.firstOrNull { it.threads == 1 } ?: continue
            val s = l.map { base.mediaMs / it.mediaMs }
            // Propagação do desvio: S = T1/Tn → σS/S = √((σ1/T1)² + (σn/Tn)²).
            val ds = l.mapIndexed { i, m -> s[i] * sqrt(sq(base.desvioMs / base.mediaMs) + sq(m.desvioMs / m.mediaMs)) }
            val fr = Amdahl.ajustar(l.map { it.threads }.toIntArray(), s.toDoubleArray())
            l.forEachIndexed { i, m -> md.appendLine("| $amb | ${m.threads} | ${r(m.mediaMs, 1)} | ${r(m.desvioMs, 1)} | ${r(s[i], 2)} | ${r(ds[i], 2)} | ${if (m.threads > 1) r(Amdahl.fracao(s[i], m.threads), 2) else "—"} |") }
            md.appendLine("| $amb | ajuste | | | | | **f = ${r(fr, 2)}** (mínimos quadrados em 1/S) |")
            val cor = cores[k++ % cores.size]
            g.serie(GraficoSvg.Serie("$amb: medido", l.map { it.threads.toDouble() }.toDoubleArray(), s.toDoubleArray(), cor, linha = false, pontos = true, erro = ds.toDoubleArray()))
            val xs = DoubleArray(40) { 1 + it * (l.maxOf { m -> m.threads } - 1) / 39.0 }
            g.serie(GraficoSvg.Serie("$amb: Amdahl f = ${r(fr, 2)}", xs, DoubleArray(xs.size) { 1.0 / ((1 - fr) + fr / xs[it]) }, cor, tracejada = true))
        }
        val maxN = medidas.values.flatten().maxOfOrNull { it.threads } ?: 4
        g.serie(GraficoSvg.Serie("ideal S = n", doubleArrayOf(1.0, maxN.toDouble()), doubleArrayOf(1.0, maxN.toDouble()), "#999999", tracejada = true))
        g.xMax = maxN + 0.5
        return ResultadoSpeedup(md.toString(), g.svg())
    }

    // ------------------------------------------------------------------ requisitos não funcionais
    data class ResultadoControle(val termicaMd: String, val termicaSvg: String, val energiaMd: String, val memoriaMd: String, val trafegoMd: String)

    fun controle(l0: List<RegistroControle>, origem: String): ResultadoControle {
        val l = l0.sortedBy { it.tempoUtcMs }
        if (l.size < 2) return ResultadoControle("Sem registro de controle.", "", "", "", "")
        val t0 = l.first().tempoUtcMs
        val minutos = DoubleArray(l.size) { (l[it].tempoUtcMs - t0) / 60_000.0 }
        val g = GraficoSvg("Malha térmica: temperatura da bateria e período do GNSS que ela reconfigura", "minutos desde o início", "°C  /  período do GNSS (s)")
        g.serie(GraficoSvg.Serie("temperatura da bateria (°C)", minutos, DoubleArray(l.size) { l[it].temperaturaC ?: Double.NaN }, "#c62828"))
        g.serie(GraficoSvg.Serie("período do GNSS aplicado (s)", minutos, DoubleArray(l.size) { l[it].periodoGnssS.toDouble() }, "#1f5fa8", degraus = true))
        g.serie(GraficoSvg.Serie("busca do rádio × 30 (fração)", minutos, DoubleArray(l.size) { l[it].fracaoBusca * 30 }, "#2e7d32", degraus = true, tracejada = true))
        val transicoes = l.zipWithNext().filter { (a, b) -> a.nivelTermico != b.nivelTermico }
        val termica = buildString {
            appendLine("Registro de controle a cada 10 s ($origem): ${l.size} linhas de ${data(l.first().tempoUtcMs)} a ${data(l.last().tempoUtcMs)}.")
            appendLine()
            appendLine("Temperatura da bateria: mín ${r(l.mapNotNull { it.temperaturaC }.minOrNull() ?: Double.NaN, 1)} °C, máx ${r(l.mapNotNull { it.temperaturaC }.maxOrNull() ?: Double.NaN, 1)} °C. " +
                "Transições do nível térmico: ${transicoes.size}.")
            if (transicoes.isNotEmpty()) {
                appendLine()
                appendLine("| Instante | Temperatura | Nível antes → depois | Perfil aplicado | GNSS (s) | Inferência |")
                appendLine("|---|---|---|---|---|---|")
                transicoes.take(12).forEach { (a, b) -> appendLine("| ${data(b.tempoUtcMs)} | ${r(b.temperaturaC ?: Double.NaN, 1)} °C | ${a.nivelTermico} → ${b.nivelTermico} | ${b.perfilAplicado} | ${b.periodoGnssS} | ${if (b.inferenciaPermitida) "permitida" else "pausada"} |") }
            }
        }
        val horas = (l.last().tempoUtcMs - t0) / 3_600_000.0
        val pot = l.mapNotNull { it.potenciaW }
        val bat0 = l.firstNotNullOfOrNull { it.bateriaPct }; val bat1 = l.lastOrNull { it.bateriaPct != null }?.bateriaPct
        val energia = buildString {
            appendLine("Sessão de ${r(horas * 60, 1)} min ($origem). Bateria ${bat0 ?: "?"}% → ${bat1 ?: "?"}%: " +
                (if (bat0 != null && bat1 != null && horas > 0) "**${r((bat0 - bat1) / horas, 1)} %/h**" else "—") + ".")
            if (pot.isNotEmpty()) {
                val media = pot.average()
                appendLine()
                appendLine("Potência do aparelho inteiro (corrente × tensão da bateria): média ${r(media, 2)} W, desvio ${r(Estatistica.desvioPadrao(pot.toDoubleArray()), 2)} W, ${pot.size} leituras. " +
                    "Energia por ciclo, estimada como potência média × período: ${r(media * 1.0, 2)} J por ciclo de 1 s (aquisição), ${r(media * 30, 1)} J por ciclo de 30 s do agente. " +
                    "A potência é do aparelho todo (tela, rádios e outros apps), não só do Rastro.")
            } else appendLine("\nO aparelho não informou corrente da bateria: sem potência medida.")
        }
        val heap = l.map { it.heapKib.toDouble() }
        val inclinacao = if (l.size >= 3) {
            val x = l.map { (it.tempoUtcMs - t0) / 3_600_000.0 }; val mx = x.average(); val my = heap.average()
            x.indices.sumOf { (x[it] - mx) * (heap[it] - my) } / x.indices.sumOf { (x[it] - mx) * (x[it] - mx) }.coerceAtLeast(1e-9)
        } else Double.NaN
        val memoria = "Memória Java do aplicativo ($origem): mín ${r(heap.min(), 0)} KiB, mediana ${r(heap.sorted()[heap.size / 2], 0)} KiB, máx ${r(heap.max(), 0)} KiB em ${r(horas, 1)} h; " +
            "tendência linear ${r(inclinacao, 0)} KiB/h (o coletor de lixo faz a memória oscilar; crescimento linear apareceria como tendência positiva sustentada)."
        val tx = l.last().txBytes - l.first().txBytes; val rx = l.last().rxBytes - l.first().rxBytes
        val trafego = "Tráfego IP do próprio aplicativo (TrafficStats do UID) durante ${r(horas * 60, 0)} min ($origem): **$tx bytes enviados e $rx bytes recebidos**. " +
            "O Nearby trafega pelo Google Play Services (outro UID) e fica fora desta conta; o conteúdo dele são as mensagens da malha, cifradas no chat."
        return ResultadoControle(termica, g.svg(), energia, memoria, trafego)
    }

    // ------------------------------------------------------------------ IMU: rumo e calibração
    fun calibracaoGiro(c: CalibracaoGiro, origem: String): ResultadoSpeedup {
        val bins = 31; val lim = 4 * c.sigma1sRad
        val h = IntArray(bins)
        c.incrementos1s.forEach { v -> val i = ((v + lim) / (2 * lim) * bins).toInt(); if (i in 0 until bins) h[i]++ }
        val larg = 2 * lim / bins
        val centros = DoubleArray(bins) { Math.toDegrees(-lim + (it + 0.5) * larg) }
        val dens = DoubleArray(bins) { h[it] / (c.incrementos1s.size * Math.toDegrees(larg)) }
        val sdg = Math.toDegrees(c.sigma1sRad)
        val curva = DoubleArray(bins) { exp(-0.5 * sq(centros[it] / sdg)) / (sdg * sqrt(2 * Math.PI)) }
        val g = GraficoSvg("Giroscópio parado: incremento de 1 s (sem o viés) contra a curva normal", "incremento de rumo em 1 s (graus)", "densidade (1/grau)")
        g.yMin = 0.0
        g.serie(GraficoSvg.Serie("medido (${c.amostras} incrementos)", centros, dens, "#1f5fa8", linha = true, degraus = true))
        g.serie(GraficoSvg.Serie("normal com o mesmo desvio", centros, curva, "#c62828", tracejada = true))
        val md = "Calibração estática do giroscópio ($origem): ${c.amostras} incrementos de ~1 s com o aparelho parado. Viés ${r(Math.toDegrees(c.viesRadS) * 3600, 1)} °/h " +
            "(${String.format(Locale.ROOT, "%.2e", c.viesRadS)} rad/s), retirado antes da reconciliação; σ₁ₛ = ${r(sdg, 4)}° por √s. " +
            "Num intervalo de Δt segundos o giro integrado tem σ = σ₁ₛ·√Δt. A figura compara o histograma com a normal de mesmo desvio: é a hipótese de ruído branco que a covariância usa."
        return ResultadoSpeedup(md, g.svg())
    }

    fun rumo(a: AvaliacaoRumo, origem: String): String = buildString {
        appendLine("Restrição θ(k+1) − θ(k) − Δψₖ = 0 entre o rumo do GNSS e o giro do giroscópio ($origem), em ${a.janelas} janelas de 10 fixos " +
            "(${a.janelasSemGiro} janela(s) sem giroscópio no intervalo ficaram de fora).")
        appendLine()
        appendLine("| Medida | Valor |")
        appendLine("|---|---|")
        appendLine("| RMS do resíduo de rumo antes da reconciliação | ${r(a.residuoRumoRmsGraus, 1)}° |")
        appendLine("| γ médio por grau de liberdade (≈ 1 se as variâncias são honestas) | ${r(a.gamaPorGrau, 2)} |")
        appendLine("| Rumos do GNSS eliminados como erro grosseiro | ${a.eliminadosGnss} |")
        appendLine("| Incrementos do giroscópio eliminados | ${a.eliminadosGiro} |")
        appendLine("| σ do rumo: GNSS (mediana) → reconciliado (mediana) | ${r(a.sigmaAntesMedianaGraus, 1)}° → ${r(a.sigmaDepoisMedianaGraus, 1)}° |")
        appendLine("| Ajuste médio do rumo | ${r(a.ajusteMedioGraus, 1)}° |")
        appendLine("| Fixos eliminados pela reconciliação de posição da AV1: rumo do GNSS → rumo reconciliado | ${a.eliminadosAntes} → ${a.eliminadosDepois} |")
        appendLine("| γ/m da reconciliação de posição: rumo do GNSS → rumo reconciliado | ${r(a.gamaPosicaoAntes, 2)} → ${r(a.gamaPosicaoDepois, 2)} |")
        appendLine()
        appendLine("Nada foi injetado nesta caminhada: as eliminações da reconciliação de posição são falsos alarmes ou erros reais do GNSS (na AV1, 17 apareceram nas curvas e nas saídas do repouso).")
    }

    // ------------------------------------------------------------------ reconciliação contra a curva normal
    /**
     * Resposta à pergunta da Apresentação I. Se a covariância montada com a acurácia do receptor estiver certa, o resíduo
     * normalizado de cada medida, zⱼ = aⱼ/√Wⱼⱼ, segue a normal padrão, e γ/m tem média 1. Usa o z ANTES da eliminação: a massa
     * central mostra se a acurácia informada é otimista ou pessimista; a cauda além do limiar é o que o detector retira.
     */
    fun normalReconciliacao(janelas: List<List<RegistroFix>>, origem: String): ResultadoSpeedup {
        val zs = ArrayList<Double>(); val gamas = ArrayList<Double>()
        janelas.forEach { j ->
            val rec = runCatching { Reconciliador.reconciliar(j) }.getOrNull() ?: return@forEach
            rec.zMedidas.indices.forEach { k -> val z = rec.zMedidas[k]; if (z > 0 && z.isFinite()) zs.add(if (rec.ajustes[k] < 0) -z else z) }
            gamas.add(rec.estatisticaGlobal / rec.grausLiberdade)
        }
        val g = GraficoSvg("Resíduo normalizado da reconciliação contra a normal padrão", "z = a / √W (adimensional)", "densidade")
        if (zs.isEmpty()) return ResultadoSpeedup("Sem janelas reconciliáveis em $origem.", g.svg())
        val lim = 5.0; val larg = 0.25; val bins = (2 * lim / larg).toInt()
        val h = IntArray(bins); var fora = 0
        zs.forEach { z -> val i = floor((z + lim) / larg).toInt(); if (i in 0 until bins) h[i]++ else fora++ }
        val centros = DoubleArray(bins) { -lim + (it + 0.5) * larg }
        val dens = DoubleArray(bins) { h[it] / (zs.size * larg) }
        val ordenados = zs.sorted()
        val mediana = ordenados[ordenados.size / 2]
        val mad = zs.map { abs(it - mediana) }.sorted()[zs.size / 2]
        val sRobusto = 1.4826 * mad
        val sAmostra = Estatistica.desvioPadrao(zs.toDoubleArray())
        val normal = DoubleArray(bins) { exp(-0.5 * sq(centros[it])) / sqrt(2 * Math.PI) }
        val ajustada = DoubleArray(bins) { exp(-0.5 * sq(centros[it] / sRobusto)) / (sRobusto * sqrt(2 * Math.PI)) }
        val zCrit = Estatistica.limiarSidak(0.05, 40)
        val topo = (dens.maxOrNull() ?: 0.4) * 0.75   // abaixo da legenda
        // Degraus sobre as bordas das classes: cada nível vai da borda esquerda à direita da sua classe.
        val bordas = DoubleArray(bins + 1) { -lim + it * larg }; val niveis = DoubleArray(bins + 1) { dens[min(it, bins - 1)] }
        g.yMin = 0.0; g.xMin = -lim; g.xMax = lim
        g.serie(GraficoSvg.Serie("medido (${zs.size} medidas, ${gamas.size} janelas)", bordas, niveis, "#1f5fa8", degraus = true))
        g.serie(GraficoSvg.Serie("normal padrão N(0, 1)", centros, normal, "#c62828", tracejada = true))
        g.serie(GraficoSvg.Serie("normal com o desvio robusto medido", centros, ajustada, "#0D9F6E", tracejada = true))
        g.serie(GraficoSvg.Serie("limiar de Šidák (±${r(zCrit, 1)})", doubleArrayOf(-zCrit, -zCrit, Double.NaN, zCrit, zCrit), doubleArrayOf(0.0, topo, Double.NaN, 0.0, topo), "#5F6375", tracejada = true))
        val acima196 = zs.count { abs(it) > 1.96 }.toDouble() / zs.size
        val acimaCrit = zs.count { abs(it) > zCrit }.toDouble() / zs.size
        val md = buildString {
            appendLine("Reconciliação de posição da AV1 em ${gamas.size} janelas de 10 fixos ($origem), sem nada injetado. " +
                "Para cada medida, z = a/√W, com a o ajuste (medida menos reconciliada) e W a variância desse ajuste, que vem da covariância Σ montada com a acurácia do receptor.")
            appendLine()
            appendLine("| Medida | Esperado se Σ estiver certa | Medido |")
            appendLine("|---|---|---|")
            appendLine("| Desvio robusto de z (1.4826 × mediana dos desvios absolutos) | 1 | ${r(sRobusto, 2)} |")
            appendLine("| Desvio-padrão amostral de z (sensível à cauda) | 1 | ${r(sAmostra, 2)} |")
            appendLine("| Fração com abs(z) > 1.96 | 5% | ${pct(acima196)} |")
            appendLine("| Fração com abs(z) acima do limiar de Šidák (${r(zCrit, 2)}) | ${r((1 - Math.pow(1 - 0.05, 1.0 / 40)) * 100, 2)}% | ${r(acimaCrit * 100, 2)}% |")
            appendLine("| γ/m médio por janela | 1 | ${r(gamas.average(), 2)} |")
            appendLine("| Medidas com abs(z) > 5 (fora do gráfico) | — | $fora |")
            appendLine()
            appendLine("Leitura: desvio robusto acima de 1 quer dizer que as medidas violam a restrição mais do que a acurácia informada prevê (o receptor é otimista); " +
                "abaixo de 1, menos do que ela prevê. Uma causa conhecida para ficar abaixo de 1: o erro do GNSS é correlacionado no tempo, a acurácia informada descreve o erro " +
                "absoluto, e a restrição compara fixos consecutivos, em que a parte lenta do erro se cancela. " +
                "Os z de uma mesma janela são correlacionados (nas pontas, as quatro medidas do fixo têm o mesmo z): o histograma é um diagnóstico, não um teste de independência.")
        }
        return ResultadoSpeedup(md, g.svg())
    }

    private fun sq(x: Double) = x * x
}
