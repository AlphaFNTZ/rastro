package com.example.rastro.network

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.BandwidthInfo
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy

/** Enlace M:N. O nome é visual; somente o UUID participa da regra de conexão. */
@SuppressLint("MissingPermission")
class NearbyTransport(
    context: Context,
    private val noLocal: String,
    nomeLocal: String,
    private val eventos: Eventos
) : AutoCloseable {
    interface Eventos {
        fun status(texto: String)
        fun buscaPausada(pausada: Boolean) {}
        fun vizinhosAlterados(vizinhos: List<Vizinho>)
        fun recebida(endpointId: String, mensagem: Mensagem)
        fun chatRecebido(endpointId: String, bytes: ByteArray) {}
        fun posicaoRecebida(endpointId: String, bytes: ByteArray) {}
        /** AV2 (capacidade 9): quadro de sincronia de relógio vindo de um vizinho direto. */
        fun relogioRecebido(endpointId: String, bytes: ByteArray) {}
    }

    private val client: ConnectionsClient = Nearby.getConnectionsClient(context.applicationContext)
    private val main = Handler(Looper.getMainLooper())
    private val vizinhos = LinkedHashMap<String, Vizinho>()
    private var anuncioLocal = AnuncioNo.codificar(noLocal, nomeLocal)
    private var ativo = false
    // AV2 (capacidade 8): busca em ciclo. buscaLigadaS >= buscaCicloS significa busca contínua (o padrão).
    private var buscaLigadaS = 60
    private var buscaCicloS = 60
    private var descobrindo = false
    private var janelaBuscaAberta = false
    private var geracao = 0L
    private var geracaoBusca = 0L
    private var inicioJanelaMs = 0L
    private val vistos = mutableMapOf<String, IdentidadeNo>()
    private val tentativas = mutableMapOf<String, Tentativa>()
    private val tarefasDeConexao = mutableMapOf<String, Runnable>()
    private val falhasPorEndpoint = mutableMapOf<String, Int>()
    private class Tentativa(val inicioMs: Long, val identidade: IdentidadeNo)

    private val recuperarAnuncio = Runnable { iniciarAnuncio() }
    private val recuperarBusca = Runnable { iniciarDescoberta() }
    private val alternarBusca = Runnable {
        if (ativo && buscaLigadaS < buscaCicloS) definirJanelaBusca(!janelaBuscaAberta)
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            if (QuadroPosicaoMalha.reconhece(bytes)) {
                if (bytes.size <= QuadroPosicaoMalha.MAX_BYTES) main.post {
                    if (ativo && vizinhos[endpointId]?.estado == EstadoVizinho.CONECTADO) eventos.posicaoRecebida(endpointId, bytes)
                }
                return
            }
            if (QuadroPosicao.reconhece(bytes)) {
                if (bytes.size <= QuadroPosicao.MAX_BYTES) main.post {
                    if (ativo && vizinhos[endpointId]?.estado == EstadoVizinho.CONECTADO) eventos.posicaoRecebida(endpointId, bytes)
                }
                return
            }
            if (com.example.rastro.av2.QuadroRelogio.reconhece(bytes)) {
                main.post { if (ativo) eventos.relogioRecebido(endpointId, bytes) }
                return
            }
            if (com.example.rastro.chat.ChatFrame.recognizes(bytes) || com.example.rastro.chat.CustodyFrame.recognizes(bytes) || com.example.rastro.chat.ForwardFrame.recognizes(bytes)) {
                if (bytes.size <= com.example.rastro.chat.ChatFrame.MAX_BYTES) main.post { if (ativo) eventos.chatRecebido(endpointId, bytes) }
                return
            }
            val mensagem = runCatching { Mensagem.decodificar(bytes) }
                .getOrElse {
                    publicarStatus("Mensagem inválida descartada de ${rotulo(endpointId)}")
                    return
                }
            main.post { if (ativo) eventos.recebida(endpointId, mensagem) }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            if (update.status == PayloadTransferUpdate.Status.FAILURE) {
                publicarStatus("Falha ao transferir mensagem para ${rotulo(endpointId)}")
            }
        }
    }

    private fun conexoes(sessao: Long, solicitada: Tentativa? = null) = object : ConnectionLifecycleCallback() {
        private fun valida(endpoint: String) = ativo && sessao == geracao &&
            (solicitada == null || tentativas[endpoint] === solicitada || conexoesAtivas[endpoint] === solicitada)

        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) = naThreadPrincipal {
            if (!valida(endpointId)) return@naThreadPrincipal
            val identidade = AnuncioNo.decodificar(info.endpointName)
            if (identidade == null || identidade.id == noLocal ||
                (solicitada != null && identidade.id != solicitada.identidade.id) ||
                vizinhos.any { (id, v) -> id != endpointId && v.identidade.id == identidade.id && v.estado == EstadoVizinho.CONECTADO }) {
                client.rejectConnection(endpointId)
                return@naThreadPrincipal
            }
            if (endpointId in conexoesAtivas) return@naThreadPrincipal
            val tentativa = tentativas[endpointId] ?: iniciarTentativa(endpointId, identidade)
            client.acceptConnection(endpointId, payloadCallback)
                .addOnFailureListener { erro -> falharTentativa(endpointId, tentativa, "aceitar conexão", erro) }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) = naThreadPrincipal {
            if (!valida(endpointId)) return@naThreadPrincipal
            val tentativa = tentativas[endpointId] ?: return@naThreadPrincipal
            if (result.status.statusCode != ConnectionsStatusCodes.STATUS_OK) {
                falharTentativa(endpointId, tentativa, "conectar", ApiException(result.status))
                return@naThreadPrincipal
            }
            tentativas.remove(endpointId)
            cancelarTarefa(endpointId)
            falhasPorEndpoint.remove(endpointId)
            if (vizinhos.any { (id, v) -> id != endpointId && v.identidade.id == tentativa.identidade.id &&
                    v.estado == EstadoVizinho.CONECTADO }) {
                client.disconnectFromEndpoint(endpointId)
                removerVizinho(endpointId)
                return@naThreadPrincipal
            }
            conexoesAtivas[endpointId] = tentativa
            atualizar(endpointId, tentativa.identidade, EstadoVizinho.CONECTADO)
            Log.i(TAG, "Conectado endpoint=$endpointId tempoTentativaMs=${SystemClock.elapsedRealtime() - tentativa.inicioMs}")
        }

        override fun onDisconnected(endpointId: String) = naThreadPrincipal {
            if (!valida(endpointId)) return@naThreadPrincipal
            tentativas[endpointId]?.let {
                falharTentativa(endpointId, it, "manter conexão")
                return@naThreadPrincipal
            }
            val anterior = conexoesAtivas.remove(endpointId) ?: return@naThreadPrincipal
            removerVizinho(endpointId)
            Log.i(TAG, "Desconectado endpoint=$endpointId")
            if (janelaBuscaAberta) {
                // Um reencontro pode anunciar o mesmo nó com outro endpoint Nearby.
                val candidato = vistos.entries.lastOrNull { it.value.id == anterior.identidade.id && it.key != endpointId }
                    ?: vistos.entries.firstOrNull { it.key == endpointId }
                candidato?.let { (id, identidade) ->
                    if (id !in tentativas && id !in conexoesAtivas) atualizar(id, identidade, EstadoVizinho.DESCOBERTO)
                    programarConexao(id, atrasoInicial(id))
                }
            }
        }

        override fun onBandwidthChanged(endpointId: String, bandwidthInfo: BandwidthInfo) = naThreadPrincipal {
            if (!valida(endpointId)) return@naThreadPrincipal
            val atual = vizinhos[endpointId] ?: return@naThreadPrincipal
            val qualidade = when (bandwidthInfo.quality) {
                BandwidthInfo.Quality.LOW -> QualidadeEnlace.BAIXA
                BandwidthInfo.Quality.MEDIUM -> QualidadeEnlace.MEDIA
                BandwidthInfo.Quality.HIGH -> QualidadeEnlace.ALTA
                else -> QualidadeEnlace.DESCONHECIDA
            }
            if (atual.qualidade != qualidade) {
                vizinhos[endpointId] = atual.copy(qualidade = qualidade)
                publicarVizinhos()
            }
        }
    }

    private val conexoesAtivas = mutableMapOf<String, Tentativa>()

    private fun descoberta(sessao: Long, busca: Long) = object : EndpointDiscoveryCallback() {
        private fun valida() = ativo && sessao == geracao && busca == geracaoBusca && janelaBuscaAberta

        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) = naThreadPrincipal {
            if (!valida()) return@naThreadPrincipal
            val identidade = AnuncioNo.decodificar(info.endpointName) ?: return@naThreadPrincipal
            if (identidade.id == noLocal) return@naThreadPrincipal
            vistos[endpointId] = identidade
            if (endpointId in conexoesAtivas || endpointId in tentativas || endpointId in tarefasDeConexao) return@naThreadPrincipal
            Log.i(TAG, "Descoberto endpoint=$endpointId")
            atualizar(endpointId, identidade, EstadoVizinho.DESCOBERTO)
            programarConexao(endpointId, atrasoInicial(endpointId))
        }

        override fun onEndpointLost(endpointId: String) = naThreadPrincipal {
            if (!valida()) return@naThreadPrincipal
            vistos.remove(endpointId)
            falhasPorEndpoint.remove(endpointId)
            if (endpointId !in conexoesAtivas && endpointId !in tentativas) {
                cancelarTarefa(endpointId)
                removerVizinho(endpointId)
            }
        }
    }

    fun iniciar() {
        if (ativo) return
        ativo = true
        geracao++
        iniciarAnuncio()
        definirJanelaBusca(true)
    }

    private fun iniciarAnuncio() {
        if (!ativo) return
        val sessao = geracao
        val advertising = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        client.startAdvertising(anuncioLocal, SERVICE_ID, conexoes(sessao), advertising)
            .addOnFailureListener { erro ->
                if (ativo && sessao == geracao) {
                    publicarStatus("Falha ao anunciar; tentando novamente")
                    if (jaAtivo(erro, ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING)) client.stopAdvertising()
                    main.postDelayed(recuperarAnuncio, 3_000L)
                    Log.w(TAG, "Falha no anúncio: ${codigo(erro)}")
                }
            }
    }

    private fun iniciarDescoberta() {
        if (!ativo || !janelaBuscaAberta || descobrindo) return
        val sessao = geracao
        val busca = ++geracaoBusca
        descobrindo = true
        val discovery = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        client.startDiscovery(SERVICE_ID, descoberta(sessao, busca), discovery)
            .addOnFailureListener { erro ->
                if (!ativo || sessao != geracao || busca != geracaoBusca) return@addOnFailureListener
                descobrindo = false
                if (jaAtivo(erro, ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING)) client.stopDiscovery()
                if (janelaBuscaAberta) {
                    publicarStatus("Falha na descoberta; tentando novamente")
                    main.postDelayed(recuperarBusca, 2_000L)
                }
                Log.w(TAG, "Falha na descoberta: ${codigo(erro)}")
            }
    }

    private fun definirJanelaBusca(aberta: Boolean) {
        main.removeCallbacks(alternarBusca)
        Log.i(TAG, if (aberta) "Janela de busca aberta" else "Janela de busca pausada")
        janelaBuscaAberta = aberta
        if (aberta) {
            inicioJanelaMs = SystemClock.elapsedRealtime()
            iniciarDescoberta()
        } else {
            geracaoBusca++
            main.removeCallbacks(recuperarBusca)
            client.stopDiscovery()
            descobrindo = false
            vistos.clear()
            falhasPorEndpoint.clear()
            tarefasDeConexao.keys.filter { it !in tentativas }.forEach(::cancelarTarefa)
            if (vizinhos.entries.removeAll { it.value.estado == EstadoVizinho.DESCOBERTO }) publicarVizinhos()
        }
        eventos.buscaPausada(!aberta)
        if (buscaLigadaS < buscaCicloS) {
            val segundos = if (aberta) buscaLigadaS else buscaCicloS - buscaLigadaS
            main.postDelayed(alternarBusca, segundos * 1000L)
        }
    }

    /** O perfil limita a procura por novos nós. Enlaces ativos e anúncio continuam durante a pausa. */
    fun definirBusca(ligadaS: Int, cicloS: Int) {
        require(ligadaS > 0 && cicloS > 0)
        if (ligadaS == buscaLigadaS && cicloS == buscaCicloS) return
        buscaLigadaS = ligadaS
        buscaCicloS = cicloS
        if (!ativo) return
        val excedeuJanela = SystemClock.elapsedRealtime() - inicioJanelaMs >= ligadaS * 1000L
        if (janelaBuscaAberta && ligadaS < cicloS && excedeuJanela) definirJanelaBusca(false)
        else if (!janelaBuscaAberta && ligadaS < cicloS) definirJanelaBusca(false)
        else if (!janelaBuscaAberta || ligadaS >= cicloS) definirJanelaBusca(true)
        else {
            main.removeCallbacks(alternarBusca)
            main.postDelayed(alternarBusca, (ligadaS * 1000L - (SystemClock.elapsedRealtime() - inicioJanelaMs)).coerceAtLeast(0))
        }
    }

    private fun atrasoInicial(endpoint: String): Long =
        PoliticaReconexao.atrasoInicial(noLocal, vistos.getValue(endpoint).id)

    private fun programarConexao(endpoint: String, atrasoMs: Long) {
        if (!ativo || !janelaBuscaAberta || endpoint !in vistos ||
            endpoint in tentativas || endpoint in conexoesAtivas || endpoint in tarefasDeConexao) return
        agendar(endpoint, atrasoMs) {
            val identidade = vistos[endpoint]
            if (!ativo || !janelaBuscaAberta || identidade == null ||
                endpoint in tentativas || endpoint in conexoesAtivas || conexoesAtivas.values.any { it.identidade.id == identidade.id }) return@agendar
            val tentativa = iniciarTentativa(endpoint, identidade)
            Log.i(TAG, "Solicitando conexão endpoint=$endpoint")
            client.requestConnection(anuncioLocal, endpoint, conexoes(geracao, tentativa))
                .addOnFailureListener { erro -> falharTentativa(endpoint, tentativa, "solicitar conexão", erro) }
        }
    }

    private fun iniciarTentativa(endpoint: String, identidade: IdentidadeNo): Tentativa {
        val tentativa = Tentativa(SystemClock.elapsedRealtime(), identidade)
        tentativas[endpoint] = tentativa
        atualizar(endpoint, identidade, EstadoVizinho.CONECTANDO)
        agendar(endpoint, PoliticaReconexao.PRAZO_MS) {
            if (tentativas[endpoint] !== tentativa) return@agendar
            falharTentativa(endpoint, tentativa, "prazo de conexão")
            client.disconnectFromEndpoint(endpoint)
        }
        return tentativa
    }

    private fun falharTentativa(endpoint: String, tentativa: Tentativa, operacao: String, erro: Exception? = null) {
        if (tentativas[endpoint] !== tentativa) return
        tentativas.remove(endpoint)
        cancelarTarefa(endpoint)
        val identidade = vistos[endpoint]
        if (janelaBuscaAberta && identidade != null) {
            atualizar(endpoint, identidade, EstadoVizinho.DESCOBERTO)
            val falhas = ((falhasPorEndpoint[endpoint] ?: 0) + 1).coerceAtMost(4)
            falhasPorEndpoint[endpoint] = falhas
            programarConexao(endpoint, PoliticaReconexao.atrasoAposFalha(falhas, noLocal, identidade.id))
        } else removerVizinho(endpoint)
        Log.w(TAG, "Falha ao $operacao endpoint=$endpoint código=${codigo(erro)}")
    }

    private fun agendar(endpoint: String, atrasoMs: Long, acao: () -> Unit) {
        cancelarTarefa(endpoint)
        val tarefa = Runnable { tarefasDeConexao.remove(endpoint); acao() }
        tarefasDeConexao[endpoint] = tarefa
        main.postDelayed(tarefa, atrasoMs)
    }

    private fun cancelarTarefa(endpoint: String) {
        tarefasDeConexao.remove(endpoint)?.let(main::removeCallbacks)
    }

    private fun naThreadPrincipal(acao: () -> Unit) {
        if (Looper.myLooper() == main.looper) acao() else main.post { acao() }
    }

    private fun codigo(erro: Exception?): String =
        (erro as? ApiException)?.statusCode?.toString() ?: erro?.javaClass?.simpleName ?: "sem retorno"

    private fun jaAtivo(erro: Exception, status: Int) = (erro as? ApiException)?.statusCode == status

    /** AV2: quadro pequeno para UM vizinho direto, fora do roteamento por inundação (sincronia de relógio). */
    fun enviarDireto(endpointId: String, bytes: ByteArray) {
        if (!ativo || bytes.size > Mensagem.MAX_BYTES || vizinhos[endpointId]?.estado != EstadoVizinho.CONECTADO) return
        client.sendPayload(endpointId, Payload.fromBytes(bytes))
    }

    fun atualizarNome(nome: String) {
        val estavaAtivo = ativo
        val janelaAnterior = janelaBuscaAberta
        encerrar()
        anuncioLocal = AnuncioNo.codificar(noLocal, nome)
        if (estavaAtivo) {
            ativo = true
            geracao++
            iniciarAnuncio()
            definirJanelaBusca(janelaAnterior)
        }
    }

    fun enviar(mensagem: Mensagem, excetoEndpoint: String? = null): Int {
        val destinos = vizinhos.values
            .filter { it.estado == EstadoVizinho.CONECTADO && it.endpointId != excetoEndpoint }
            .map(Vizinho::endpointId)
        if (destinos.isEmpty()) return 0
        val payload = Payload.fromBytes(mensagem.codificar().toByteArray(Charsets.UTF_8))
        client.sendPayload(destinos, payload).addOnFailureListener {
            publicarStatus("Falha ao enfileirar mensagem: ${it.message ?: it.javaClass.simpleName}")
        }
        return destinos.size
    }

    fun enviarCustodia(endpoint: String, bytes: ByteArray) {
        if (!ativo || bytes.size > com.example.rastro.chat.CustodyFrame.MAX_BYTES || vizinhos[endpoint]?.estado != EstadoVizinho.CONECTADO) return
        client.sendPayload(endpoint, Payload.fromBytes(bytes)).addOnFailureListener { publicarStatus("Custódia aguardando próximo encontro ou tentativa") }
    }

    fun enviarChat(bytes: ByteArray, excetoEndpoint: String? = null) {
        if (!ativo || bytes.size > com.example.rastro.chat.ChatFrame.MAX_BYTES) return
        val destinos = vizinhos.values.filter { it.estado == EstadoVizinho.CONECTADO && it.endpointId != excetoEndpoint }.map(Vizinho::endpointId)
        if (destinos.isNotEmpty()) client.sendPayload(destinos, Payload.fromBytes(bytes))
            .addOnFailureListener { publicarStatus("Chat aguardando nova tentativa de transmissão") }
    }

    fun quantidadeConectados(): Int = vizinhos.values.count { it.estado == EstadoVizinho.CONECTADO }

    override fun close() {
        encerrar()
        buscaLigadaS = 60
        buscaCicloS = 60
    }

    private fun encerrar() {
        if (!ativo) return
        ativo = false
        geracao++
        geracaoBusca++
        main.removeCallbacksAndMessages(null)
        janelaBuscaAberta = false
        descobrindo = false
        vistos.clear()
        tarefasDeConexao.clear()
        tentativas.clear()
        falhasPorEndpoint.clear()
        conexoesAtivas.clear()
        client.stopDiscovery()
        client.stopAdvertising()
        client.stopAllEndpoints()
        vizinhos.clear()
        eventos.buscaPausada(false)
        publicarVizinhos()
    }

    private fun atualizar(endpointId: String, identidade: IdentidadeNo, estado: EstadoVizinho) {
        val qualidade = vizinhos[endpointId]?.qualidade ?: QualidadeEnlace.DESCONHECIDA
        val novo = Vizinho(endpointId, identidade, estado, qualidade)
        if (vizinhos.put(endpointId, novo) != novo) publicarVizinhos()
    }

    private fun removerVizinho(endpoint: String) {
        if (vizinhos.remove(endpoint) != null) publicarVizinhos()
    }

    private fun publicarStatus(texto: String) {
        val sessao = geracao
        main.post { if (ativo && sessao == geracao) eventos.status(texto) }
    }
    private fun publicarVizinhos() {
        val sessao = geracao
        val copia = vizinhos.values.sortedWith(compareBy<Vizinho> { it.estado }.thenBy { it.identidade.nome }).toList()
        main.post { if (sessao == geracao) eventos.vizinhosAlterados(copia) }
    }
    private fun rotulo(endpointId: String) = vizinhos[endpointId]?.identidade?.rotulo ?: endpointId.take(8)

    companion object {
        private const val SERVICE_ID = "com.example.rastro"
        private const val TAG = "RastroNearby"
    }
}
