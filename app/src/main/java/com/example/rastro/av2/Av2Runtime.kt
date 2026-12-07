package com.example.rastro.av2

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.example.rastro.av1.Janelas
import com.example.rastro.av1.RegistroFix
import com.example.rastro.av1.RegistroFixCsv
import com.example.rastro.network.Mensagem
import com.example.rastro.s2.LeituraImu
import com.example.rastro.sensors.OrientacaoSource
import java.io.File
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/** Retrato do estado da AV2 para o painel. Imutável: a tela lê sem trancar nada. */
data class EstadoAv2(
    val ativo: Boolean = false, val agenteAtivo: Boolean = false, val motor: String = "regras", val modelo: String = "nenhum arquivo .litertlm encontrado",
    val perfilPedido: PerfilRadio = PerfilRadio.INTENSO, val perfilAplicado: PerfilRadio = PerfilRadio.INTENSO,
    val nivelTermico: NivelTermico = NivelTermico.NORMAL, val limites: LimitesAparelho = LimitesAparelho(),
    val temperaturaC: Double? = null, val bateriaPct: Int? = null, val potenciaW: Double? = null, val heapKib: Long = 0,
    val ultimaDecisao: Decisao? = null, val ultimaPercepcao: Percepcao? = null, val estatistica: EstatisticaAgente = EstatisticaAgente(),
    val modoColeta: Boolean = false, val periodoGnssS: Int = 1,
    val lugares: Int = 0, val previsao: Previsao? = null, val observacoes: Long = 0, val padrao: List<String> = emptyList(),
    val emMovimento: Boolean? = null, val rumoMagneticoRad: Double = Double.NaN, val sensores: String = "",
    val relogios: List<String> = emptyList(), val alertas: List<AlertaFundido> = emptyList(), val observacoesSos: Int = 0,
    val tarefas: List<ResumoTarefa> = emptyList(), val cifrando: Boolean = false, val amostraCifrada: String = "", val amostraClara: String = "",
    val erro: String? = null
)

/**
 * Camadas 2 e 3 da AV2 dentro do serviço: aprende os encontros, decide o perfil do rádio, protege o
 * aparelho (malha térmica), mede as tarefas, sincroniza relógios e funde SOS. O [RastroService] só
 * repassa eventos; nada aqui toca a rede IP.
 *
 * Threads: os eventos chegam da thread principal e do consumidor IMU; as tarefas periódicas rodam em
 * "rastro-av2" (uma thread, taxa fixa); os ensaios, em "rastro-ensaio". O estado compartilhado é
 * protegido por [lock] ou é imutável e publicado por referência volátil.
 */
class Av2Runtime(private val context: Context, private val ponte: Ponte) {
    interface Ponte {
        /** Aplica o perfil ao rádio e o período ao GNSS. Chamado na thread principal. */
        fun aplicarPerfil(perfil: PerfilRadio, periodoGnssS: Int)
        /** Envia um quadro de relógio a um vizinho direto. Chamado na thread principal. */
        fun enviarQuadroRelogio(endpointId: String, bytes: ByteArray)
    }
    data class VizinhoRef(val endpointId: String, val no: String, val nome: String)

    val perfilador = Perfilador()
    val medidorImu = perfilador.tarefa("aquisicao-acelerometro", 20.0)
    val medidorGiro = perfilador.tarefa("aquisicao-giroscopio", 20.0)
    val medidorConsumidor = perfilador.tarefa("consumidor-imu", 1000.0)
    val medidorRegistro = perfilador.tarefa("registro-1hz", 1000.0)
    val medidorGnss = perfilador.tarefa("fixo-gnss", 1000.0)
    val medidorPresenca = perfilador.tarefa("presenca-malha", 5000.0)
    private val medidorControle = perfilador.tarefa("controle-termico", PERIODO_CONTROLE_MS.toDouble())
    private val medidorAgente = perfilador.tarefa("agente", PERIODO_AGENTE_MS.toDouble())
    private val medidorAprendizado = perfilador.tarefa("aprendizado", PERIODO_OBSERVACAO_MS.toDouble())
    private val medidorRelogio = perfilador.tarefa("relogio-frota", PERIODO_RELOGIO_MS.toDouble())
    /** Instante (relógio monotônico) em que o executor "rastro-av2" foi criado: origem da grade de liberações. */
    @Volatile private var grades: Map<MedidorTarefa, GradeTaxaFixa> = emptyMap()

    private val prefs = context.getSharedPreferences("rastro-av2", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val termico = ControleTermico(lerLimites())
    private val agente = Agente()
    private val aprendiz = Aprendiz()
    private val fusor = FusorSos()
    private val movimento = DetectorMovimento()
    val orientacao = OrientacaoSource(context, medidorGiro)
    private val relogios = LinkedHashMap<String, RelogioVizinho>()
    private val pedidosRelogio = LinkedHashMap<Long, Long>()
    private val ultimosFixos = ArrayDeque<RegistroFix>()
    private val ensaio = Executors.newSingleThreadExecutor { Thread(it, "rastro-ensaio") }
    private val ensaioEmCurso = AtomicBoolean(false)
    private var periodica: ScheduledExecutorService? = null
    private var cofre: Cofre? = null
    private var plano: PlanoAnonimo? = null
    private var obs: EscritorRegistro? = null
    private var controle: EscritorRegistro? = null
    private var decisoes: EscritorRegistro? = null
    private var relogio: EscritorRegistro? = null
    private var fusao: EscritorRegistro? = null
    private var giro: EscritorRegistro? = null
    private var carimbo = ""
    @Volatile private var vizinhos: List<VizinhoRef> = emptyList()
    @Volatile private var ultimoFixo: RegistroFix? = null
    @Volatile private var ultimoFixoMs = 0L
    @Volatile private var perfilPedido = PerfilRadio.INTENSO
    @Volatile private var perfilAplicado = PerfilRadio.INTENSO
    @Volatile private var periodoGnssAplicado = 1
    private var wakeLockColeta: android.os.PowerManager.WakeLock? = null
    @Volatile private var motorLocal: Motor? = null
    @Volatile private var statusModelo = "nenhum arquivo .litertlm encontrado"
    @Volatile private var ultimaDecisao: Decisao? = null
    @Volatile private var ultimaPercepcao: Percepcao? = null
    @Volatile private var ultimaPrevisao: Previsao? = null
    @Volatile private var bateria: IntArray? = null
    @Volatile private var temperatura: Double? = null
    @Volatile private var rumo = Double.NaN
    @Volatile private var erro: String? = null
    private var segundosMovimento = 0; private var segundosTotal = 0
    private var radioContinuoNoIntervalo = true
    private var totalObservacoes = 0L
    private var seqRelogio = 0L
    private var observacoesSos = 0
    private var amostraCifrada = ""; private var amostraClara = ""
    @Volatile var estado = EstadoAv2(); private set
    @Volatile var ativo = false; private set

    var agenteAtivo: Boolean
        get() = prefs.getBoolean("agente_ativo", false)
        set(v) { prefs.edit().putBoolean("agente_ativo", v).apply(); if (!v) pedir(PerfilRadio.INTENSO); publicar() }
    var modeloLigado: Boolean
        get() = prefs.getBoolean("modelo_ligado", true)
        set(v) { prefs.edit().putBoolean("modelo_ligado", v).apply(); if (v) carregarModelo() else desligarModelo() }
    var cifrar: Boolean
        get() = prefs.getBoolean("cifrar", true)
        set(v) { prefs.edit().putBoolean("cifrar", v).apply() }
    /**
     * Modo de coleta (dias de dados para a capacidade 7): GNSS a cada [PERIODO_GNSS_COLETA_S] s, rádio em
     * busca contínua (cada intervalo é uma observação válida de contato ou ausência de contato) e um wake
     * lock renovado a cada 10 min, para o nó continuar observando com a tela bloqueada.
     */
    var modoColeta: Boolean
        get() = prefs.getBoolean("modo_coleta", false)
        set(v) { prefs.edit().putBoolean("modo_coleta", v).apply(); publicar() }
    var limites: LimitesAparelho
        get() = termico.limites
        set(v) {
            termico.limites = v
            prefs.edit().putFloat("temp_reduz", v.temperaturaReduzC.toFloat()).putFloat("temp_pausa", v.temperaturaPausaC.toFloat())
                .putInt("bateria_min", v.bateriaMinimaPct).putInt("nucleos", v.nucleosMaximos).apply()
            publicar()
        }

    private fun lerLimites(): LimitesAparelho = runCatching {
        val p = LimitesAparelho()
        LimitesAparelho(prefs.getFloat("temp_reduz", p.temperaturaReduzC.toFloat()).toDouble(), prefs.getFloat("temp_pausa", p.temperaturaPausaC.toFloat()).toDouble(),
            p.histereseC, prefs.getInt("bateria_min", p.bateriaMinimaPct), prefs.getInt("nucleos", p.nucleosMaximos))
    }.getOrDefault(LimitesAparelho())

    /** Cofre dos registros, ou null se a cifra está desligada. Com a cifra ligada e o Keystore indisponível, lança. */
    fun cofreRegistros(): Cofre? = if (cifrar) CofreAndroid.obter() else null

    fun iniciar() {
        synchronized(lock) {
            if (ativo) return
            erro = null
            carimbo = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
            val dir = ArquivosAv2.pastaRegistros(context)
            cofre = try { cofreRegistros() } catch (e: CofreException) { erro = "Cifra indisponível; observações NÃO serão gravadas (${e.message})"; null }
            if (!cifrar || cofre != null) obs = EscritorRegistro(dir, "observacoes_$carimbo.csv", ObservacaoCsv.CABECALHO, cofre)
            controle = EscritorRegistro(dir, "controle_$carimbo.csv", ControleCsv.CABECALHO, null)
            decisoes = EscritorRegistro(dir, "decisoes_$carimbo.csv", DecisaoCsv.CABECALHO, null)
            relogio = EscritorRegistro(dir, "relogio_$carimbo.csv", RelogioCsv.CABECALHO, null)
            // Quem pediu socorro e quando é dado pessoal: a fusão também vai cifrada (sem cofre, não grava).
            if (!cifrar || cofre != null) fusao = EscritorRegistro(dir, "fusao_$carimbo.csv", FusaoCsv.CABECALHO, cofre)
            giro = EscritorRegistro(dir, "giro_$carimbo.csv", GiroCsv.CABECALHO, null)
            restaurarAprendizado()
            segundosMovimento = 0; segundosTotal = 0; radioContinuoNoIntervalo = true
            ativo = true
            val g0 = System.nanoTime(); val ms = 1_000_000L
            grades = mapOf(
                medidorControle to GradeTaxaFixa(g0 + 2_000 * ms, PERIODO_CONTROLE_MS * ms),
                medidorAgente to GradeTaxaFixa(g0 + 15_000 * ms, PERIODO_AGENTE_MS * ms),
                medidorAprendizado to GradeTaxaFixa(g0 + PERIODO_OBSERVACAO_MS * ms, PERIODO_OBSERVACAO_MS * ms),
                medidorRelogio to GradeTaxaFixa(g0 + 10_000 * ms, PERIODO_RELOGIO_MS * ms))
            periodica = Executors.newSingleThreadScheduledExecutor { Thread(it, "rastro-av2") }.also { e ->
                e.scheduleAtFixedRate({ protegido(medidorControle) { cicloControle() } }, 2_000, PERIODO_CONTROLE_MS, TimeUnit.MILLISECONDS)
                e.scheduleAtFixedRate({ protegido(medidorAgente) { cicloAgente() } }, 15_000, PERIODO_AGENTE_MS, TimeUnit.MILLISECONDS)
                e.scheduleAtFixedRate({ protegido(medidorAprendizado) { cicloObservacao() } }, PERIODO_OBSERVACAO_MS, PERIODO_OBSERVACAO_MS, TimeUnit.MILLISECONDS)
                e.scheduleAtFixedRate({ protegido(medidorRelogio) { cicloRelogio() } }, 10_000, PERIODO_RELOGIO_MS, TimeUnit.MILLISECONDS)
            }
        }
        orientacao.iniciar()
        if (modeloLigado) carregarModelo()
        cofre?.let { c -> ensaio.execute { val n = runCatching { ArquivosAv2.cifrarPendentes(context, c) }.getOrDefault(0); if (n > 0) erro = null } }
        publicar()
    }

    fun parar() {
        val executor: ScheduledExecutorService?
        synchronized(lock) {
            if (!ativo) return
            ativo = false
            executor = periodica; periodica = null
        }
        executor?.shutdown()
        try { executor?.awaitTermination(2, TimeUnit.SECONDS) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
        orientacao.parar()
        segurarCpu(false)
        runCatching { gravarTarefas("normal") }
        synchronized(lock) {
            salvarAprendizado()
            listOf(obs, controle, decisoes, relogio, fusao, giro).forEach { it?.fechar() }
            obs = null; controle = null; decisoes = null; relogio = null; fusao = null; giro = null
            relogios.clear(); pedidosRelogio.clear()
        }
        perfilPedido = PerfilRadio.INTENSO; perfilAplicado = PerfilRadio.INTENSO; periodoGnssAplicado = 1
        publicar()
    }

    /** Wake lock do modo de coleta: tempo máximo de 15 min, renovado a cada ciclo de controle; se o app morrer, ele expira. */
    private fun segurarCpu(sim: Boolean) {
        synchronized(lock) {
            if (sim) {
                val w = wakeLockColeta ?: context.getSystemService(android.os.PowerManager::class.java)
                    ?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "rastro:coleta")?.also { it.setReferenceCounted(false) }
                wakeLockColeta = w
                w?.acquire(15 * 60 * 1000L)
            } else {
                wakeLockColeta?.let { if (it.isHeld) it.release() }
                wakeLockColeta = null
            }
        }
    }

    /** Encerramento definitivo (serviço destruído): libera o modelo e as threads. */
    fun destruir() { parar(); agente.fechar(); ensaio.shutdownNow() }

    /**
     * Executa um ciclo sem deixar exceção escapar e o mede. A liberação nominal é a k-ésima da grade da
     * taxa fixa (criação do executor + atraso inicial + k períodos), no relógio do próprio executor
     * (System.nanoTime, que para na suspensão): se outra tarefa da mesma thread atrasou o início, o atraso
     * entra no tempo de resposta medido; o tempo em que o aparelho ficou suspenso, não.
     */
    private inline fun protegido(medidor: MedidorTarefa, bloco: () -> Unit) {
        val t0 = System.nanoTime()
        try { bloco() } catch (e: Throwable) { erro = "${e.javaClass.simpleName}: ${e.message}" }
        medidor.registrar(t0, System.nanoTime(), grades[medidor]?.proxima() ?: t0)
    }

    // ---------------------------------------------------------------- eventos vindos do serviço

    /** Lote de 1 s do acelerômetro (thread do consumidor): estado de movimento e registro do giroscópio. */
    fun aoLoteImu(lote: List<LeituraImu>) {
        if (!ativo) return
        val modulos = DoubleArray(lote.size) { val l = lote[it]; sqrt(l.acelX * l.acelX + l.acelY * l.acelY + l.acelZ * l.acelZ) }
        val mov = movimento.atualizar(modulos)
        val o = orientacao.ler()
        rumo = o.rumoMagneticoRad
        synchronized(lock) {
            segundosTotal++
            if (mov == true) segundosMovimento++
            if (o.tempoGiroNs > 0) giro?.escrever(GiroCsv.linha(GiroCsv.Linha(o.tempoGiroNs, o.giroTotalRad, o.rumoMagneticoRad, o.amostrasGiro, o.acuracia, mov)))
        }
    }

    /** Fixo do GNSS (thread principal). */
    fun aoFixo(fixo: RegistroFix) {
        ultimoFixo = fixo; ultimoFixoMs = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (fixo.provedor == "gps") { ultimosFixos.addLast(fixo); while (ultimosFixos.size > 12) ultimosFixos.removeFirst() }
            if (plano == null) plano = carregarPlano(fixo)
        }
    }

    fun aoVizinhos(conectados: List<VizinhoRef>) { vizinhos = conectados }

    /** Posição reconciliada para o SOS, ou null se não há janela contínua recente (o SOS segue com o fixo bruto). */
    fun posicaoParaSos(): PosicaoParaSos.Resultado? {
        val fixos = synchronized(lock) { ultimosFixos.toList() }
        val ultimo = fixos.lastOrNull() ?: return null
        if (SystemClock.elapsedRealtimeNanos() - ultimo.tempoMonotonicoNs > 10_000_000_000L) return null
        return runCatching { PosicaoParaSos.calcular(fixos) }.getOrNull()
    }

    /** Chegada de um SOS (primeira cópia ou duplicada por outro vizinho). [viaNo] é o nó que entregou. */
    fun aoSos(mensagem: Mensagem, viaNo: String): AlertaFundido {
        val diferenca = synchronized(lock) { relogios[mensagem.origem]?.takeIf { it.medidas > 0 }?.diferencaMs }
        val o = FusorSos.observacao(mensagem, viaNo, System.currentTimeMillis(), diferenca)
        val alerta = fusor.observar(o)
        synchronized(lock) { observacoesSos++; fusao?.escrever(FusaoCsv.linha(o, alerta)) }
        publicar()
        return alerta
    }

    /** Quadro de relógio de um vizinho direto (thread principal). */
    fun aoQuadroRelogio(endpointId: String, bytes: ByteArray) {
        val chegada = System.currentTimeMillis()
        when (val q = QuadroRelogio.decodificar(bytes) ?: return) {
            is QuadroRelogio.Pedido -> ponte.enviarQuadroRelogio(endpointId, QuadroRelogio.Resposta(q.seq, q.t0, chegada, System.currentTimeMillis()).codificar())
            is QuadroRelogio.Resposta -> {
                val no = vizinhos.firstOrNull { it.endpointId == endpointId }?.no ?: return
                synchronized(lock) {
                    if (pedidosRelogio.remove(q.seq) != q.t0) return
                    val m = SincroniaRelogio.medir(q.t0, q.t1, q.t2, chegada) ?: return
                    relogios.getOrPut(no) { RelogioVizinho() }.registrar(m)
                    while (relogios.size > 32) relogios.remove(relogios.keys.first())
                    relogio?.escrever(RelogioCsv.linha(chegada, no, m))
                }
            }
        }
    }

    // ---------------------------------------------------------------- tarefas periódicas

    private fun lerBateria(): RegistroBateria {
        val bm = context.getSystemService(BatteryManager::class.java)
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        val corrente = bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)?.takeIf { it != Long.MIN_VALUE && it != 0L }
        val intent = try { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (e: RuntimeException) { null }
        val temp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.div(10.0)
        val tensao = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)?.takeIf { it > 0 }
        return RegistroBateria(pct, temp, corrente, tensao)
    }
    private data class RegistroBateria(val pct: Int?, val temperaturaC: Double?, val correnteUa: Long?, val tensaoMv: Int?)

    /** A cada 10 s: lê a planta (bateria), atualiza a malha térmica, aplica o perfil e registra. */
    private fun cicloControle() {
        val b = lerBateria()
        temperatura = b.temperaturaC; bateria = b.pct?.let { intArrayOf(it) }
        val nivel = termico.atualizar(b.temperaturaC)
        val ag = agenteAtivo
        val aplicado = if (ag) termico.aplicar(perfilPedido, b.pct) else PerfilRadio.INTENSO.limitadoA(nivel.teto)
        val coleta = modoColeta
        val periodoGnss = if (coleta) maxOf(aplicado.periodoGnssS, PERIODO_GNSS_COLETA_S) else aplicado.periodoGnssS
        segurarCpu(coleta)
        if (aplicado != perfilAplicado || periodoGnss != periodoGnssAplicado) {
            perfilAplicado = aplicado; periodoGnssAplicado = periodoGnss
            main.post { if (ativo) ponte.aplicarPerfil(aplicado, periodoGnss) }
        }
        val rt = Runtime.getRuntime()
        val uid = Process.myUid()
        val linha = RegistroControle(System.currentTimeMillis(), b.temperaturaC, b.pct, b.correnteUa, b.tensaoMv, nivel, ag, perfilPedido, aplicado,
            periodoGnss, aplicado.fracaoBusca, termico.inferenciaPermitida(b.pct), (rt.totalMemory() - rt.freeMemory()) / 1024,
            TrafficStats.getUidTxBytes(uid), TrafficStats.getUidRxBytes(uid))
        synchronized(lock) {
            if (aplicado != PerfilRadio.INTENSO) radioContinuoNoIntervalo = false
            controle?.escrever(ControleCsv.linha(linha))
        }
        publicar(linha)
    }

    private fun pedir(perfil: PerfilRadio) { perfilPedido = perfil }

    private fun percepcao(): Percepcao {
        val f = ultimoFixo
        val idade = if (f != null) (SystemClock.elapsedRealtime() - ultimoFixoMs) / 1000.0 else null
        val prev = ultimaPrevisao ?: Previsao(aprendiz.encontros.pGlobal, aprendiz.encontros.nGlobal, 2)
        return Percepcao(System.currentTimeMillis(), movimento.emMovimento, bateria?.get(0), temperatura, prev.p, prev.amostras, vizinhos.size, idade, perfilAplicado)
    }

    /** A cada 30 s, com o agente ligado: percebe, decide (modelo ou regras), registra e pede o perfil. */
    private fun cicloAgente() {
        if (!agenteAtivo || ensaioEmCurso.get()) return
        val p = percepcao()
        val d = agente.ciclo(p, permitirModelo = termico.inferenciaPermitida(p.bateriaPct))
        ultimaDecisao = d; ultimaPercepcao = p
        pedir(d.perfil)
        synchronized(lock) { decisoes?.escrever(DecisaoCsv.linha(d, p)) }
        publicar()
    }

    /** Um ciclo do agente fora do horário (botão do painel). Com [semEvidencia], injeta uma percepção sem dados: demonstra a abstenção. */
    fun decidirAgora(semEvidencia: Boolean): Decisao {
        val base = percepcao()
        val p = if (semEvidencia) base.copy(emMovimento = null, pContato = 0.5, amostrasPredicao = 0, idadeFixoS = null) else base
        val d = agente.ciclo(p, permitirModelo = termico.inferenciaPermitida(p.bateriaPct))
        ultimaDecisao = d; ultimaPercepcao = p
        if (agenteAtivo && !semEvidencia) pedir(d.perfil)
        synchronized(lock) {
            if (semEvidencia) decisoes?.escrever("# injetada: percepção sem evidência pelo botão do painel (demonstração da abstenção)")
            decisoes?.escrever(DecisaoCsv.linha(d, p))
        }
        publicar()
        return d
    }

    /** A cada 60 s: fecha uma observação, prevê, aprende e grava. */
    private fun cicloObservacao() {
        val agora = System.currentTimeMillis()
        val f = ultimoFixo?.takeIf { SystemClock.elapsedRealtime() - ultimoFixoMs <= 90_000 }
        val o: Observacao
        synchronized(lock) {
            val pos = if (f != null) plano?.paraPlano(f.latitude, f.longitude) else null
            val mov = if (segundosTotal >= 10) segundosMovimento.toDouble() / segundosTotal > 0.3 else null
            o = Observacao(agora, pos?.get(0), pos?.get(1), f?.acuraciaHorizontalM, mov, vizinhos.size, bateria?.get(0), temperatura, radioContinuoNoIntervalo)
            segundosMovimento = 0; segundosTotal = 0; radioContinuoNoIntervalo = perfilAplicado == PerfilRadio.INTENSO
            ultimaPrevisao = aprendiz.observar(o)
            totalObservacoes++
            val linha = ObservacaoCsv.linha(o)
            obs?.let { w ->
                w.escrever(linha)
                if (cofre != null) { amostraClara = linha; amostraCifrada = runCatching { RegistroCifrado.cifrarLinha(cofre!!, linha, "observacoes_$carimbo.csv") }.getOrDefault("") }
            }
            if (totalObservacoes % 10 == 0L) salvarAprendizado()
        }
        publicar()
    }

    /** A cada 30 s: um pedido de relógio para cada vizinho direto. */
    private fun cicloRelogio() {
        val lista = vizinhos
        if (lista.isEmpty()) return
        main.post {
            if (!ativo) return@post
            lista.forEach { v ->
                val t0 = System.currentTimeMillis()
                val seq = synchronized(lock) {
                    seqRelogio++
                    pedidosRelogio[seqRelogio] = t0
                    while (pedidosRelogio.size > 64) pedidosRelogio.remove(pedidosRelogio.keys.first())
                    seqRelogio
                }
                ponte.enviarQuadroRelogio(v.endpointId, QuadroRelogio.Pedido(seq, t0).codificar())
            }
        }
    }

    // ---------------------------------------------------------------- persistência do aprendizado e plano anônimo

    private fun arquivoAprendizado() = File(context.filesDir, "aprendizado.cif")

    private fun salvarAprendizado() {
        val c = cofre ?: return
        runCatching { arquivoAprendizado().writeBytes(c.cifrar(aprendiz.serializar().toByteArray(Charsets.UTF_8), AAD_APRENDIZADO)) }
    }

    private fun restaurarAprendizado() {
        val c = cofre ?: return
        runCatching { if (arquivoAprendizado().exists()) aprendiz.restaurar(String(c.decifrar(arquivoAprendizado().readBytes(), AAD_APRENDIZADO), Charsets.UTF_8)) }
    }

    /** Apaga o que foi aprendido (lugares e tabela). O plano anônimo é mantido. */
    fun esquecerAprendizado() {
        synchronized(lock) { aprendiz.lugares.restaurar(""); aprendiz.encontros.restaurar(ModeloEncontros(aprendiz.lugares.maxLugares).serializar()); arquivoAprendizado().delete(); ultimaPrevisao = null }
        publicar()
    }

    /** Origem a até ~5 km do primeiro fixo e rotação ao acaso, guardadas cifradas: o registro exportado não revela onde o aparelho esteve. */
    private fun carregarPlano(fixo: RegistroFix): PlanoAnonimo {
        val c = cofre
        val salvo = prefs.getString("plano", null)
        if (c != null && salvo != null) runCatching {
            val v = String(c.decifrar(Base64.getDecoder().decode(salvo), AAD_PLANO), Charsets.UTF_8).split(',').map { it.toDouble() }
            return PlanoAnonimo(v[0], v[1], v[2])
        }
        val r = SecureRandom()
        val novo = PlanoAnonimo(fixo.latitude + (r.nextDouble() - 0.5) * 0.09, fixo.longitude + (r.nextDouble() - 0.5) * 0.09, r.nextDouble() * 2 * Math.PI)
        if (c != null) runCatching {
            val texto = String.format(Locale.ROOT, "%.6f,%.6f,%.6f", novo.latitudeOrigem, novo.longitudeOrigem, novo.rotacaoRad)
            prefs.edit().putString("plano", Base64.getEncoder().encodeToString(c.cifrar(texto.toByteArray(Charsets.UTF_8), AAD_PLANO))).apply()
        }
        return novo
    }

    // ---------------------------------------------------------------- modelo de linguagem local

    private fun carregarModelo() {
        if (motorLocal != null) return
        val arquivo = ArquivosAv2.modelo(context)
        if (arquivo == null) { statusModelo = "nenhum arquivo .litertlm em ${ArquivosAv2.pastasModelo(context).joinToString(" ou ") { it.path }}"; publicar(); return }
        statusModelo = "carregando ${arquivo.name}…"; publicar()
        Thread({
            try {
                val t0 = SystemClock.elapsedRealtime()
                val m = MotorLocalLiteRt.carregar(arquivo, context.cacheDir)
                if (!modeloLigado) { m.fechar(); return@Thread }
                motorLocal = m
                agente.trocarMotor(m)
                statusModelo = "${arquivo.name} (${arquivo.length() / (1024 * 1024)} MiB) carregado em ${SystemClock.elapsedRealtime() - t0} ms"
            } catch (e: Throwable) {
                statusModelo = "falha ao carregar ${arquivo.name}: ${e.javaClass.simpleName} ${e.message ?: ""}".take(200)
            }
            publicar()
        }, "rastro-modelo").start()
    }

    /** Remove o modelo EM EXECUÇÃO: o próximo ciclo do agente já sai pelas regras. */
    private fun desligarModelo() {
        motorLocal = null
        agente.trocarMotor(null)
        statusModelo = "modelo desligado pelo usuário; o agente segue pelas regras"
        publicar()
    }

    // ---------------------------------------------------------------- ensaios (thread "rastro-ensaio")

    /** Executa [bloco] fora da thread principal e entrega o texto do resultado em [aoTerminar] na thread principal. Um ensaio por vez. */
    fun ensaiar(bloco: (progresso: (String) -> Unit) -> String, aoProgresso: (String) -> Unit, aoTerminar: (String) -> Unit) {
        if (!ensaioEmCurso.compareAndSet(false, true)) { aoTerminar("Já há um ensaio em curso."); return }
        ensaio.execute {
            val texto = try { bloco { p -> main.post { aoProgresso(p) } } } catch (e: Throwable) { "Falha: ${e.javaClass.simpleName}: ${e.message}" }
            ensaioEmCurso.set(false)
            main.post { aoTerminar(texto) }
        }
    }

    /** Grava a tabela de tarefas medida desde o último reinício, com o rótulo de carga dado. */
    fun gravarTarefas(carga: String): File {
        val f = File(ArquivosAv2.pastaRegistros(context), "tarefas_${if (carimbo.isEmpty()) "sem_sessao" else carimbo}.csv")
        val novo = !f.exists()
        val agora = System.currentTimeMillis()
        f.appendText(buildString {
            if (novo) appendLine(TarefasCsv.CABECALHO)
            perfilador.resumo().filter { it.ativacoes > 0 }.forEach { appendLine(TarefasCsv.linha(agora, carga, it)) }
        })
        return f
    }

    /**
     * Capacidade 6: mede as tarefas por [segundos] com [threads] threads de carga concorrente (0 = sem carga).
     * A carga é reconciliação em laço, limitada a [LimitesAparelho.nucleosMaximos] threads.
     */
    fun ensaioTarefas(segundos: Int, threads: Int, progresso: (String) -> Unit): String {
        val n = threads.coerceIn(0, limites.nucleosMaximos)
        val janelas = if (n > 0) janelasDoMelhorRegistro() else emptyList()
        if (n > 0 && janelas.isEmpty()) return "Sem registro GNSS com janelas para gerar carga. Grave uma caminhada primeiro."
        val parar = AtomicBoolean(false)
        val carga = (0 until n).map { Thread({ while (!parar.get()) EnsaioSpeedup.executar(janelas.take(20), 1) }, "rastro-carga-$it").apply { priority = Thread.NORM_PRIORITY; start() } }
        perfilador.reiniciar()
        try {
            for (s in segundos downTo 1) { if (s % 5 == 0) progresso("Medindo tarefas com $n thread(s) de carga: faltam $s s"); Thread.sleep(1000) }
        } finally { parar.set(true); carga.forEach { it.join(3000) } }
        val rotulo = if (n == 0) "sem_carga" else "carga_${n}_threads"
        val f = gravarTarefas(rotulo)
        val r = perfilador.resumo().filter { it.ativacoes > 0 }
        perfilador.reiniciar()
        return "Tabela gravada em ${f.name} ($rotulo, $segundos s).\n" + textoTarefas(r)
    }

    /**
     * As janelas de 10 fixos do registro GNSS que rende MAIS janelas (uma caminhada a 1 s). Não é o maior
     * arquivo: o modo coleta grava um fixo a cada 30 s e não forma janela nenhuma.
     */
    private fun janelasDoMelhorRegistro(): List<List<RegistroFix>> {
        var melhor: List<List<RegistroFix>> = emptyList()
        ArquivosAv2.listar(context, "gnss_").forEach { f ->
            val j = runCatching { Janelas.disjuntas(RegistroFixCsv.ler(ArquivosAv2.lerTexto(f), tolerarUltimaLinha = true), 10).filterNot { Janelas.retida(it) } }
                .getOrDefault(emptyList())
            if (j.size > melhor.size) melhor = j
        }
        return melhor
    }

    /** Capacidade 10: speedup com 5 repetições por configuração, sobre as janelas do registro GNSS com mais janelas. */
    fun ensaioSpeedup(progresso: (String) -> Unit): String {
        progresso("Speedup: procurando o registro GNSS com mais janelas…")
        val janelas = janelasDoMelhorRegistro()
        if (janelas.size < 8) return "Preciso de um registro GNSS com pelo menos 8 janelas de 10 fixos (uma caminhada de alguns minutos)."
        val max = minOf(limites.nucleosMaximos, Runtime.getRuntime().availableProcessors())
        val configs = listOf(1, 2, 4, 8).filter { it <= max }
        val voltas = (2000 / janelas.size).coerceAtLeast(1)
        progresso("Speedup: ${janelas.size} janelas × $voltas voltas, threads $configs, 5 repetições…")
        val medidas = EnsaioSpeedup.medir(janelas, configs, repeticoes = 5, voltas = voltas)
        val f = File(ArquivosAv2.pastaRegistros(context), "speedup_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())}.csv")
        f.writeText(SpeedupCsv.CABECALHO + "\n" + SpeedupCsv.linhas(android.os.Build.MODEL, medidas).joinToString("\n") + "\n")
        val base = medidas.first().mediaMs
        val s = medidas.map { base / it.mediaMs }
        val fracao = Amdahl.ajustar(medidas.map { it.threads }.toIntArray(), s.toDoubleArray())
        return buildString {
            appendLine("Gravado em ${f.name}. Carga: ${janelas.size * voltas} janelas por execução.")
            medidas.forEachIndexed { i, m -> appendLine(String.format(Locale.ROOT, "%d thread(s): %.1f ± %.1f ms  speedup %.2f", m.threads, m.mediaMs, m.desvioMs, s[i])) }
            append(String.format(Locale.ROOT, "Fração paralelizável estimada (Amdahl): %.2f", fracao))
        }
    }

    /**
     * Capacidade 10: ensaio cego. Treina um aprendiz novo com as observações anteriores a [corteUtcMs],
     * congela, e reproduz as posteriores pelos dois motores (regras; e modelo, se carregado).
     */
    fun ensaioCego(corteUtcMs: Long, maximo: Int, progresso: (String) -> Unit): String {
        val todas = ArquivosAv2.listar(context, "observacoes_").flatMap { f -> runCatching { ObservacaoCsv.ler(ArquivosAv2.lerTexto(f)) }.getOrDefault(emptyList()) }
            .distinctBy { it.tempoUtcMs }.sortedBy { it.tempoUtcMs }
        val treino = todas.filter { it.tempoUtcMs < corteUtcMs }; val retido = todas.filter { it.tempoUtcMs >= corteUtcMs }
        if (treino.size < 60 || retido.size < 30) return "Observações insuficientes: ${treino.size} de treino e ${retido.size} retidas. São precisas pelo menos 60 e 30."
        val congelado = Aprendiz()
        treino.forEach { congelado.observar(it) }
        val pred = AvaliacaoPredicao.avaliar(treino, retido)
        val nome = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
        val dir = ArquivosAv2.pastaRegistros(context)
        val resultados = ArrayList<MetricasEnsaio>()
        val passos = EscritorRegistro(dir, "ensaio_cego_decisoes_$nome.csv", DecisaoCsv.CABECALHO, null)
        fun rodar(motor: Motor?, rotulo: String) {
            val a = Agente()
            a.trocarMotor(motor)
            var k = 0
            resultados.add(EnsaioCego.executar(retido, congelado, a, maximo) { p ->
                passos.escrever(DecisaoCsv.linha(p.decisao, p.percepcao)); k++
                if (k % 10 == 0) progresso("Ensaio cego ($rotulo): $k decisões")
            })
            a.fechar(fecharMotor = false)
        }
        rodar(null, "regras")
        motorLocal?.let { rodar(it, it.nome) }
        passos.fechar()
        File(dir, "ensaio_cego_$nome.csv").writeText(buildString {
            appendLine("# corte_utc_ms=$corteUtcMs treino=${treino.size} retido=${retido.size} maximo=$maximo aparelho=${android.os.Build.MODEL}")
            appendLine(EnsaioCegoCsv.CABECALHO)
            resultados.forEach { appendLine(EnsaioCegoCsv.linha(it)) }
        })
        return buildString {
            appendLine("Gravado em ensaio_cego_$nome.csv. Treino ${treino.size}, retido ${retido.size} observações.")
            appendLine(String.format(Locale.ROOT, "Predição nos retidos: Brier %.3f (base %.3f), ganho %.0f%%", pred.brier, pred.brierBase, pred.ganho * 100))
            resultados.forEach { m ->
                appendLine(String.format(Locale.ROOT, "%s: %d decisões · contatos %.0f%% · energia %.0f%% · abstenção %.0f%% · p95 %.0f ms%s · recuos %d",
                    m.motor, m.decisoes, m.contatosAproveitados * 100, m.energiaRelativa * 100, m.taxaAbstencao * 100, m.latenciaP95Ms,
                    if (m.taxaInvalida.isNaN()) "" else String.format(Locale.ROOT, " · saída inválida %.0f%%", m.taxaInvalida * 100), m.recuos))
            }
            if (motorLocal == null) append("Sem modelo carregado: só o motor de regras foi ensaiado.")
        }
    }

    // ---------------------------------------------------------------- retrato para o painel

    fun textoTarefas(r: List<ResumoTarefa> = perfilador.resumo().filter { it.ativacoes > 0 }): String = buildString {
        appendLine("tarefa                  T(ms)   C média±dp   p99    máx   jitter  R máx  perdidos")
        r.sortedBy { it.periodoMs }.forEach {
            appendLine(String.format(Locale.ROOT, "%-22s %6.0f %6.3f±%-6.3f %6.3f %6.3f %6.2f %6.2f %5d",
                it.nome.take(22), it.periodoMs, it.cMediaMs, it.cDesvioMs, it.cP99Ms, it.cMaxMs, it.jitterDesvioMs, it.respostaMaxMs, it.prazosPerdidos))
        }
        if (r.isNotEmpty()) {
            val a = AnaliseEscalonabilidade.analisar(r.map { TarefaRm(it.nome, it.periodoMs, it.prazoMs, it.cMaxMs) }, grupos = AnaliseEscalonabilidade.GRUPOS_APLICATIVO)
            append(String.format(Locale.ROOT, "U = %.4f (limite de Liu e Layland %.3f) · %s com C máximo medido", a.utilizacao, a.limiteLiuLayland,
                if (a.escalonavel) "ESCALONÁVEL" else "NÃO escalonável"))
        }
    }

    private fun publicar(controleAtual: RegistroControle? = null) {
        val enc = aprendiz.encontros
        val padrao: List<String>; val rel: List<String>; val nObs: Long; val nSos: Int; val ac: String; val acl: String
        synchronized(lock) {
            padrao = enc.celulas().take(6).map { (c, p, n) ->
                String.format(Locale.ROOT, "%s · %s · %s: %.0f%% (%d obs.)", if (c.lugar < 0) "em trânsito" else "lugar ${c.lugar + 1}",
                    ModeloEncontros.rotuloFaixa(c.faixa), if (c.fimDeSemana) "fim de semana" else "dia útil", p * 100, n)
            }
            rel = relogios.entries.map { (no, r) -> String.format(Locale.ROOT, "%s: %+.0f ms (atraso %.0f ms, %d medidas)", no.take(8), r.diferencaMs, r.atrasoMs, r.medidas) }
            nObs = totalObservacoes; nSos = observacoesSos; ac = amostraCifrada; acl = amostraClara
        }
        val anterior = estado
        estado = EstadoAv2(ativo, agenteAtivo, agente.motorAtual, statusModelo, perfilPedido, perfilAplicado, termico.nivel, termico.limites,
            temperatura, bateria?.get(0), controleAtual?.potenciaW ?: anterior.potenciaW, controleAtual?.heapKib ?: anterior.heapKib,
            ultimaDecisao, ultimaPercepcao, agente.estatistica, modoColeta, periodoGnssAplicado, aprendiz.lugares.quantidade, ultimaPrevisao, nObs, padrao,
            movimento.emMovimento, rumo, "giroscópio ${if (orientacao.temGiroscopio) "sim" else "não"} · vetor de rotação ${if (orientacao.temVetorRotacao) "sim" else "não"}",
            rel, fusor.alertas(), nSos, perfilador.resumo().filter { it.ativacoes > 0 }, cofre != null, ac, acl, erro)
    }

    companion object {
        const val PERIODO_CONTROLE_MS = 10_000L
        const val PERIODO_AGENTE_MS = 30_000L
        const val PERIODO_OBSERVACAO_MS = 60_000L
        const val PERIODO_RELOGIO_MS = 30_000L
        const val PERIODO_GNSS_COLETA_S = 30
        private val AAD_APRENDIZADO = "aprendizado.v1".toByteArray()
        private val AAD_PLANO = "plano.v1".toByteArray()
    }
}
