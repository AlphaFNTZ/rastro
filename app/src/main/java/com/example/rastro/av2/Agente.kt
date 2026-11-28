package com.example.rastro.av2

import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Perfil de operação do nó: quanto o rádio procura vizinhos e de quanto em quanto tempo o GNSS amostra. */
enum class PerfilRadio(val fracaoBusca: Double, val buscaLigadaS: Int, val cicloS: Int, val periodoGnssS: Int) {
    /** Busca 10 s a cada 120 s; GNSS a cada 30 s. */
    ECONOMICO(10.0 / 120.0, 10, 120, 30),
    /** Busca 20 s a cada 60 s; GNSS a cada 5 s. */
    NORMAL(20.0 / 60.0, 20, 60, 5),
    /** Busca contínua; GNSS a cada 1 s (o que a reconciliação da AV1 exige). */
    INTENSO(1.0, 60, 60, 1);

    /** O mais econômico dos dois: é assim que os limites térmico e de bateria restringem o agente. */
    fun limitadoA(teto: PerfilRadio): PerfilRadio = if (teto.ordinal < ordinal) teto else this
}

/**
 * O que o agente percebe em um ciclo. Tudo vem das camadas 1 e 2; nada vem de fora do aparelho.
 *
 * @property emMovimento do acelerômetro; null = desconhecido.
 * @property pContato probabilidade de contato prevista pela camada 2 para o contexto atual.
 * @property amostrasPredicao quantas observações sustentam [pContato].
 * @property vizinhos nós conectados agora.
 * @property idadeFixoS idade do último fixo GNSS, em segundos; null sem fixo.
 */
data class Percepcao(
    val tempoUtcMs: Long, val emMovimento: Boolean?, val bateriaPct: Int?, val temperaturaC: Double?,
    val pContato: Double, val amostrasPredicao: Long, val vizinhos: Int, val idadeFixoS: Double?, val perfilAtual: PerfilRadio
) {
    /** Estado em JSON, como vai no prompt do modelo e no registro de decisões. */
    fun json(): String = "{" + listOf(
        "\"em_movimento\":" + (emMovimento?.toString() ?: "null"),
        "\"bateria_pct\":" + (bateriaPct?.toString() ?: "null"),
        "\"temperatura_c\":" + (temperaturaC?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "null"),
        "\"p_contato\":" + String.format(Locale.ROOT, "%.2f", pContato),
        "\"amostras_predicao\":$amostrasPredicao", "\"vizinhos\":$vizinhos",
        "\"idade_fixo_s\":" + (idadeFixoS?.let { String.format(Locale.ROOT, "%.0f", it) } ?: "null"),
        "\"perfil_atual\":\"${perfilAtual.name}\"").joinToString(",") + "}"
}

/** Catálogo de ferramentas: o único caminho pelo qual um motor (regras ou modelo) age sobre o sistema. */
enum class Ferramenta(val nome: String, val descricao: String, val esquema: String) {
    DEFINIR_PERFIL("definir_perfil_radio", "Escolhe o perfil de busca do rádio e de amostragem do GNSS.",
        """{"perfil": "ECONOMICO" | "NORMAL" | "INTENSO", "motivo": texto curto}"""),
    MANTER("manter_configuracao", "Mantém o perfil atual.", """{"motivo": texto curto}"""),
    EVIDENCIA_INSUFICIENTE("declarar_evidencia_insuficiente", "Abstém-se: os dados não sustentam uma decisão.", """{"motivo": texto curto}""");

    companion object { fun porNome(n: String) = entries.firstOrNull { it.nome == n } }
}

/** Uma chamada de ferramenta já validada. [perfil] só existe em DEFINIR_PERFIL. */
data class Chamada(val ferramenta: Ferramenta, val perfil: PerfilRadio?, val motivo: String) {
    fun json(): String = """{"ferramenta":"${ferramenta.nome}","argumentos":{""" +
        (perfil?.let { "\"perfil\":\"${it.name}\"," } ?: "") + "\"motivo\":\"" + motivo.replace("\\", " ").replace("\"", "'") + "\"}}"
}

/** Um motor de decisão é uma peça trocável: recebe a percepção e devolve TEXTO, que pode vir malformado. */
interface Motor {
    val nome: String
    fun decidir(p: Percepcao): String
    /** Interrompe a decisão em andamento, se o motor souber; o agente chama quando o orçamento estoura. */
    fun cancelar() {}
    fun fechar() {}
}

/**
 * Motor determinístico: o piso de comportamento e a referência de comparação. Quatro saídas:
 * INTENSO, NORMAL, ECONOMICO e a abstenção. A abstenção é por LIMIAR (poucas amostras e sensores
 * mudos), não por predição conforme: não há garantia de cobertura.
 */
class RuleEngine(
    val bateriaCriticaPct: Int = 15, val pAlto: Double = 0.6, val pBaixo: Double = 0.2,
    val minimoAmostras: Long = 10, val idadeFixoMaxS: Double = 120.0
) : Motor {
    override val nome = "regras"
    fun chamada(p: Percepcao): Chamada {
        val semSensores = p.emMovimento == null && (p.idadeFixoS == null || p.idadeFixoS > idadeFixoMaxS)
        return when {
            p.bateriaPct != null && p.bateriaPct <= bateriaCriticaPct ->
                Chamada(Ferramenta.DEFINIR_PERFIL, PerfilRadio.ECONOMICO, "bateria em ${p.bateriaPct}%")
            p.amostrasPredicao < minimoAmostras && semSensores ->
                Chamada(Ferramenta.EVIDENCIA_INSUFICIENTE, null, "predicao com ${p.amostrasPredicao} amostras e sensores sem leitura recente")
            p.vizinhos > 0 -> Chamada(Ferramenta.DEFINIR_PERFIL, PerfilRadio.NORMAL, "ja em contato com ${p.vizinhos} no(s)")
            p.emMovimento == true -> Chamada(Ferramenta.DEFINIR_PERFIL, PerfilRadio.INTENSO, "em movimento: vizinhanca muda")
            p.amostrasPredicao >= minimoAmostras && p.pContato >= pAlto ->
                Chamada(Ferramenta.DEFINIR_PERFIL, PerfilRadio.INTENSO, "contato provavel neste lugar e horario")
            p.amostrasPredicao >= minimoAmostras && p.pContato <= pBaixo && p.emMovimento == false ->
                Chamada(Ferramenta.DEFINIR_PERFIL, PerfilRadio.ECONOMICO, "parado e contato improvavel")
            else -> Chamada(Ferramenta.DEFINIR_PERFIL, PerfilRadio.NORMAL, "sem indicio forte")
        }
    }
    override fun decidir(p: Percepcao): String = chamada(p).json()
}

/** Leitor mínimo de JSON (objetos, textos, números, true/false/null), para não acrescentar dependência. */
object JsonMinimo {
    class Erro(m: String) : Exception(m)

    fun objeto(texto: String): Map<String, Any?> {
        val l = Leitor(texto)
        val v = l.valor()
        l.espacos()
        if (l.i != texto.length) throw Erro("sobra depois do objeto")
        @Suppress("UNCHECKED_CAST")
        return v as? Map<String, Any?> ?: throw Erro("não é um objeto")
    }

    private class Leitor(val s: String) {
        var i = 0
        fun espacos() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun valor(): Any? {
            espacos()
            if (i >= s.length) throw Erro("fim inesperado")
            return when (val c = s[i]) {
                '{' -> objeto()
                '[' -> lista()
                '"' -> texto()
                else -> if (c == '-' || c.isDigit()) numero() else literal()
            }
        }
        fun objeto(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++; espacos()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                espacos()
                if (i >= s.length || s[i] != '"') throw Erro("chave esperada")
                val k = texto(); espacos()
                if (i >= s.length || s[i] != ':') throw Erro("':' esperado")
                i++
                m[k] = valor(); espacos()
                if (i >= s.length) throw Erro("objeto não fechado")
                if (s[i] == ',') { i++; continue }
                if (s[i] == '}') { i++; return m }
                throw Erro("',' ou '}' esperado")
            }
        }
        fun lista(): List<Any?> {
            val l = ArrayList<Any?>()
            i++; espacos()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                l.add(valor()); espacos()
                if (i >= s.length) throw Erro("lista não fechada")
                if (s[i] == ',') { i++; continue }
                if (s[i] == ']') { i++; return l }
                throw Erro("',' ou ']' esperado")
            }
        }
        fun texto(): String {
            val b = StringBuilder(); i++
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> { if (i >= s.length) throw Erro("escape incompleto"); when (val e = s[i++]) {
                        'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                        'u' -> { if (i + 4 > s.length) throw Erro("\\u incompleto"); b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> b.append(e) } }
                    else -> b.append(c)
                }
            }
            throw Erro("texto não fechado")
        }
        fun numero(): Double {
            val ini = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(ini, i).toDoubleOrNull() ?: throw Erro("número inválido")
        }
        fun literal(): Any? = when {
            s.startsWith("true", i) -> { i += 4; true }
            s.startsWith("false", i) -> { i += 5; false }
            s.startsWith("null", i) -> { i += 4; null }
            else -> throw Erro("valor inesperado em $i")
        }
    }
}

/**
 * Valida a saída de um motor contra o catálogo. Um modelo compacto costuma cercar o JSON de texto
 * solto: extrai-se o trecho entre a primeira '{' e a última '}' e só então se valida. Nada do que o
 * motor escreve age no sistema sem passar por aqui.
 */
object ValidadorSaida {
    sealed class Resultado {
        data class Valida(val chamada: Chamada) : Resultado()
        data class Invalida(val motivo: String) : Resultado()
    }

    fun validar(bruto: String?): Resultado {
        if (bruto.isNullOrBlank()) return Resultado.Invalida("saída vazia")
        val a = bruto.indexOf('{'); val b = bruto.lastIndexOf('}')
        if (a < 0 || b <= a) return Resultado.Invalida("sem objeto JSON")
        val obj = try { JsonMinimo.objeto(bruto.substring(a, b + 1)) } catch (e: JsonMinimo.Erro) { return Resultado.Invalida("JSON malformado: ${e.message}") }
        val nome = obj["ferramenta"] as? String ?: return Resultado.Invalida("campo 'ferramenta' ausente")
        val ferramenta = Ferramenta.porNome(nome) ?: return Resultado.Invalida("ferramenta desconhecida: $nome")
        val args = obj["argumentos"] as? Map<*, *> ?: emptyMap<String, Any?>()
        val motivo = (args["motivo"] as? String)?.take(120) ?: ""
        if (ferramenta != Ferramenta.DEFINIR_PERFIL) return Resultado.Valida(Chamada(ferramenta, null, motivo))
        val perfil = (args["perfil"] as? String)?.let { p -> PerfilRadio.entries.firstOrNull { it.name == p.trim().uppercase(Locale.ROOT) } }
            ?: return Resultado.Invalida("perfil ausente ou fora do catálogo")
        return Resultado.Valida(Chamada(ferramenta, perfil, motivo))
    }
}

/** De onde veio a chamada que o agente aplicou neste ciclo. */
enum class OrigemDecisao { MODELO, REGRAS, RECUO_TEMPO, RECUO_INVALIDA, RECUO_EXCECAO, RECUO_OCUPADO }

/**
 * Resultado de um ciclo do agente.
 * @property chamada o que foi aplicado (sempre válido).
 * @property perfil perfil resultante: o pedido, ou o atual em "manter", ou o perfil seguro na abstenção.
 * @property latenciaMs tempo do ciclo, incluindo a espera pelo modelo.
 * @property bruto o que o motor principal escreveu (truncado), para auditoria; null se ele não respondeu.
 */
data class Decisao(
    val tempoUtcMs: Long, val origem: OrigemDecisao, val motor: String, val chamada: Chamada, val perfil: PerfilRadio,
    val latenciaMs: Double, val bruto: String?, val motivoRecuo: String?
) {
    val abstencao: Boolean get() = chamada.ferramenta == Ferramenta.EVIDENCIA_INSUFICIENTE
}

/** Contadores do agente; memória constante. */
data class EstatisticaAgente(
    val decisoes: Long = 0, val peloModelo: Long = 0, val saidasModelo: Long = 0, val saidasInvalidas: Long = 0,
    val estourosDeTempo: Long = 0, val excecoes: Long = 0, val ocupado: Long = 0, val abstencoes: Long = 0
) {
    /** Taxa de saída inválida do modelo, sobre as vezes em que ele respondeu a tempo. */
    val taxaInvalida: Double get() = if (saidasModelo == 0L) Double.NaN else saidasInvalidas.toDouble() / saidasModelo
}

/**
 * O agente é este laço, não o modelo. Em cada ciclo: percebe, pede uma decisão ao motor principal
 * (se houver) dentro do orçamento de latência, valida a saída e, em qualquer falha (tempo, exceção,
 * saída inválida, modelo ainda ocupado), recua para o [RuleEngine]. Nunca propaga exceção.
 *
 * Estourado o orçamento, o laço segue adiante e pede ao motor que cancele a inferência
 * ([Motor.cancelar]); um motor que não sabe cancelar termina sozinho, ocupando processador, e até lá
 * os ciclos recuam ("ocupado"). O modelo local também tem a resposta limitada em tokens.
 *
 * @param orcamentoMs prazo para o motor principal responder.
 * @param perfilSeguro perfil adotado na abstenção: NORMAL não perde contato nem esgota a bateria.
 */
class Agente(
    private val regras: RuleEngine = RuleEngine(),
    val orcamentoMs: Long = 8_000,
    val perfilSeguro: PerfilRadio = PerfilRadio.NORMAL,
    private val relogioNs: () -> Long = System::nanoTime
) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "rastro-inferencia").apply { isDaemon = true } }
    @Volatile private var principal: Motor? = null
    @Volatile private var pendente: Future<String>? = null
    @Volatile var estatistica = EstatisticaAgente(); private set
    val latencia = EstatisticaTempo(256)

    /** Nome do motor em uso: o principal, ou "regras" quando não há modelo. */
    val motorAtual: String get() = principal?.nome ?: regras.nome

    /** Troca o motor principal em execução. null remove o modelo: o sistema segue só com as regras. */
    fun trocarMotor(novo: Motor?) {
        val antigo = principal
        principal = novo
        if (antigo != null && antigo !== novo) runCatching { antigo.fechar() }
    }

    /** [permitirModelo] = false força as regras neste ciclo (inferência pausada por temperatura ou bateria). */
    @Synchronized fun ciclo(p: Percepcao, permitirModelo: Boolean = true): Decisao {
        val t0 = relogioNs()
        var origem = OrigemDecisao.REGRAS
        var bruto: String? = null
        var motivo: String? = null
        var chamada: Chamada? = null
        var e = estatistica
        val motor = if (permitirModelo) principal else null
        if (motor != null) {
            val anterior = pendente
            if (anterior != null && !anterior.isDone) {
                runCatching { motor.cancelar() }
                origem = OrigemDecisao.RECUO_OCUPADO; motivo = "inferência anterior ainda em execução"; e = e.copy(ocupado = e.ocupado + 1)
            } else try {
                val futuro = executor.submit<String> { motor.decidir(p) }
                pendente = futuro
                bruto = futuro.get(orcamentoMs, TimeUnit.MILLISECONDS)
                e = e.copy(saidasModelo = e.saidasModelo + 1)
                when (val r = ValidadorSaida.validar(bruto)) {
                    is ValidadorSaida.Resultado.Valida -> { chamada = r.chamada; origem = OrigemDecisao.MODELO; e = e.copy(peloModelo = e.peloModelo + 1) }
                    is ValidadorSaida.Resultado.Invalida -> { origem = OrigemDecisao.RECUO_INVALIDA; motivo = r.motivo; e = e.copy(saidasInvalidas = e.saidasInvalidas + 1) }
                }
            } catch (x: TimeoutException) {
                runCatching { motor.cancelar() }
                origem = OrigemDecisao.RECUO_TEMPO; motivo = "orçamento de $orcamentoMs ms estourado; inferência cancelada"
                e = e.copy(estourosDeTempo = e.estourosDeTempo + 1)
            } catch (x: InterruptedException) {
                Thread.currentThread().interrupt(); origem = OrigemDecisao.RECUO_EXCECAO; motivo = "interrompido"; e = e.copy(excecoes = e.excecoes + 1)
            } catch (x: Throwable) {
                origem = OrigemDecisao.RECUO_EXCECAO; motivo = (x.cause ?: x).javaClass.simpleName + ": " + ((x.cause ?: x).message ?: ""); e = e.copy(excecoes = e.excecoes + 1)
            }
        }
        val final = chamada ?: regras.chamada(p)
        val perfil = when (final.ferramenta) {
            Ferramenta.DEFINIR_PERFIL -> final.perfil ?: perfilSeguro
            Ferramenta.MANTER -> p.perfilAtual
            Ferramenta.EVIDENCIA_INSUFICIENTE -> perfilSeguro
        }
        val ms = (relogioNs() - t0) / 1e6
        latencia.registrar(ms)
        estatistica = e.copy(decisoes = e.decisoes + 1, abstencoes = e.abstencoes + if (final.ferramenta == Ferramenta.EVIDENCIA_INSUFICIENTE) 1 else 0)
        return Decisao(p.tempoUtcMs, origem, if (origem == OrigemDecisao.MODELO) motor!!.nome else regras.nome, final, perfil, ms, bruto?.take(300), motivo)
    }

    /** Encerra o laço. Com [fecharMotor] = false o motor principal é só solto (ele pertence a outro agente). */
    fun fechar(fecharMotor: Boolean = true) { if (fecharMotor) trocarMotor(null) else principal = null; executor.shutdownNow() }

    companion object {
        /**
         * As respostas válidas escritas por extenso, geradas pelo mesmo código que o validador aceita: o
         * modelo copia o formato e os nomes exatos em vez de inventá-los (no aparelho, em 28/11, o modelo
         * escreveu "define_perfil_radio").
         */
        fun respostasValidas(): List<String> =
            PerfilRadio.entries.map { Chamada(Ferramenta.DEFINIR_PERFIL, it, "texto curto").json() } +
                Chamada(Ferramenta.MANTER, null, "texto curto").json() +
                Chamada(Ferramenta.EVIDENCIA_INSUFICIENTE, null, "texto curto").json()

        /** Instrução do modelo: o catálogo e as respostas válidas, uma por linha. */
        fun instrucao(): String = buildString {
            appendLine("Voce controla o radio de um no de rede mesh que precisa economizar bateria sem perder contatos.")
            appendLine("Ferramentas:")
            Ferramenta.entries.forEach { appendLine("- ${it.nome}: ${it.descricao}") }
            appendLine("ECONOMICO gasta menos e encontra menos; NORMAL fica no meio; INTENSO encontra mais e gasta mais.")
            appendLine("Se os dados forem insuficientes, use declarar_evidencia_insuficiente.")
            appendLine("Responda com exatamente UMA destas linhas, a que serve ao estado, trocando \"texto curto\" pelo motivo, sem nenhum texto antes ou depois:")
            append(respostasValidas().joinToString("\n"))
        }
        fun pergunta(p: Percepcao): String = "Estado: ${p.json()}\nJSON:"
    }
}

object DecisaoCsv {
    const val CABECALHO = "tempo_utc_ms,origem,motor,ferramenta,perfil,latencia_ms,abstencao,motivo_recuo,percepcao,bruto_b64"
    fun linha(d: Decisao, p: Percepcao): String = listOf(d.tempoUtcMs.toString(), d.origem.name, d.motor, d.chamada.ferramenta.nome, d.perfil.name,
        String.format(Locale.ROOT, "%.2f", d.latenciaMs), if (d.abstencao) "1" else "0", limpo(d.motivoRecuo), limpo(p.json().replace(',', ';')),
        d.bruto?.let { java.util.Base64.getEncoder().encodeToString(it.toByteArray(Charsets.UTF_8)) } ?: "").joinToString(",")

    data class Linha(val tempoUtcMs: Long, val origem: OrigemDecisao, val motor: String, val ferramenta: String, val perfil: PerfilRadio,
                     val latenciaMs: Double, val abstencao: Boolean, val motivoRecuo: String, val bruto: String?)

    fun ler(texto: String): List<Linha> = texto.lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("tempo_utc_ms") }
        .mapNotNull { l ->
            val c = l.split(',')
            if (c.size != 10) null else runCatching {
                Linha(c[0].toLong(), OrigemDecisao.valueOf(c[1]), c[2], c[3], PerfilRadio.valueOf(c[4]), c[5].toDouble(), c[6] == "1", c[7],
                    c[9].takeIf { it.isNotEmpty() }?.let { String(java.util.Base64.getDecoder().decode(it), Charsets.UTF_8) })
            }.getOrNull()
        }.toList()
    private fun limpo(s: String?) = (s ?: "").replace(',', ';').replace('\n', ' ').replace('\r', ' ')
}
