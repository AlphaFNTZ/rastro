package com.example.rastro.network

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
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
    private val alternarBusca = object : Runnable {
        override fun run() {
            if (!ativo || buscaLigadaS >= buscaCicloS) return
            if (descobrindo) {
                client.stopDiscovery(); descobrindo = false
                main.postDelayed(this, (buscaCicloS - buscaLigadaS) * 1000L)
            } else {
                iniciarDescoberta()
                main.postDelayed(this, buscaLigadaS * 1000L)
            }
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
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

    private val conexoes = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            val identidade = AnuncioNo.decodificar(info.endpointName)
            if (identidade == null) {
                client.rejectConnection(endpointId)
                publicarStatus("Conexão rejeitada: anúncio Rastro inválido")
                return
            }
            atualizar(endpointId, identidade, EstadoVizinho.CONECTANDO)
            // Protótipo acadêmico: o nome/UUID declarado não é autenticado.
            client.acceptConnection(endpointId, payloadCallback)
                .addOnFailureListener { falha(endpointId, "aceitar conexão", it) }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            val atual = vizinhos[endpointId]
            if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK && atual != null) {
                atualizar(endpointId, atual.identidade, EstadoVizinho.CONECTADO)
                publicarStatus("Conectado automaticamente a ${atual.identidade.rotulo}")
            } else {
                vizinhos.remove(endpointId)
                publicarVizinhos()
                publicarStatus("Conexão Nearby recusada/encerrada (${result.status.statusCode})")
            }
        }

        override fun onDisconnected(endpointId: String) {
            val nome = vizinhos.remove(endpointId)?.identidade?.rotulo ?: endpointId.take(8)
            publicarVizinhos()
            publicarStatus("$nome desconectado; descoberta continua ativa")
        }

        override fun onBandwidthChanged(endpointId: String, bandwidthInfo: BandwidthInfo) {
            val atual = vizinhos[endpointId] ?: return
            val qualidade = when (bandwidthInfo.quality) {
                BandwidthInfo.Quality.LOW -> QualidadeEnlace.BAIXA
                BandwidthInfo.Quality.MEDIUM -> QualidadeEnlace.MEDIA
                BandwidthInfo.Quality.HIGH -> QualidadeEnlace.ALTA
                else -> QualidadeEnlace.DESCONHECIDA
            }
            vizinhos[endpointId] = atual.copy(qualidade = qualidade)
            publicarVizinhos()
        }
    }

    private val descoberta = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val identidade = AnuncioNo.decodificar(info.endpointName) ?: return
            val atual = vizinhos[endpointId]
            if (atual?.estado == EstadoVizinho.CONECTADO || atual?.estado == EstadoVizinho.CONECTANDO) return
            atualizar(endpointId, identidade, EstadoVizinho.DESCOBERTO)
            if (noLocal >= identidade.id) return
            atualizar(endpointId, identidade, EstadoVizinho.CONECTANDO)
            client.requestConnection(anuncioLocal, endpointId, conexoes)
                .addOnFailureListener { falha(endpointId, "solicitar conexão", it) }
        }

        override fun onEndpointLost(endpointId: String) {
            if (vizinhos[endpointId]?.estado != EstadoVizinho.CONECTADO) {
                vizinhos.remove(endpointId)
                publicarVizinhos()
            }
        }
    }

    fun iniciar() {
        if (ativo) return
        ativo = true
        val advertising = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        client.startAdvertising(anuncioLocal, SERVICE_ID, conexoes, advertising)
            .addOnSuccessListener { publicarStatus("Rastro visível para aparelhos próximos") }
            .addOnFailureListener { publicarStatus("Falha ao anunciar: ${it.message ?: it.javaClass.simpleName}") }
        iniciarDescoberta(anunciar = true)
        if (buscaLigadaS < buscaCicloS) main.postDelayed(alternarBusca, buscaLigadaS * 1000L)
    }

    private fun iniciarDescoberta(anunciar: Boolean = false) {
        if (descobrindo) return
        descobrindo = true
        val discovery = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        client.startDiscovery(SERVICE_ID, descoberta, discovery)
            .addOnSuccessListener { if (anunciar) publicarStatus("Descoberta automática Nearby ativa") }
            .addOnFailureListener { descobrindo = false; publicarStatus("Falha na descoberta: ${it.message ?: it.javaClass.simpleName}") }
    }

    /**
     * AV2: define o ciclo de busca. O anúncio continua sempre ligado (os outros nos encontram) e os
     * enlaces já estabelecidos não caem; só a procura por novos vizinhos liga e desliga.
     * Chamar na thread principal.
     */
    fun definirBusca(ligadaS: Int, cicloS: Int) {
        require(ligadaS > 0 && cicloS > 0)
        if (ligadaS == buscaLigadaS && cicloS == buscaCicloS) return
        buscaLigadaS = ligadaS; buscaCicloS = cicloS
        main.removeCallbacks(alternarBusca)
        if (!ativo) return
        iniciarDescoberta()
        if (ligadaS < cicloS) main.postDelayed(alternarBusca, ligadaS * 1000L)
    }

    /** AV2: quadro pequeno para UM vizinho direto, fora do roteamento por inundação (sincronia de relógio). */
    fun enviarDireto(endpointId: String, bytes: ByteArray) {
        if (!ativo || bytes.size > Mensagem.MAX_BYTES || vizinhos[endpointId]?.estado != EstadoVizinho.CONECTADO) return
        client.sendPayload(endpointId, Payload.fromBytes(bytes))
    }

    fun atualizarNome(nome: String) {
        val estavaAtivo = ativo
        close()
        anuncioLocal = AnuncioNo.codificar(noLocal, nome)
        if (estavaAtivo) iniciar()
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
        if (!ativo) return
        ativo = false
        main.removeCallbacks(alternarBusca)
        descobrindo = false
        client.stopDiscovery()
        client.stopAdvertising()
        client.stopAllEndpoints()
        vizinhos.clear()
        publicarVizinhos()
    }

    private fun atualizar(endpointId: String, identidade: IdentidadeNo, estado: EstadoVizinho) {
        val qualidade = vizinhos[endpointId]?.qualidade ?: QualidadeEnlace.DESCONHECIDA
        vizinhos[endpointId] = Vizinho(endpointId, identidade, estado, qualidade)
        publicarVizinhos()
    }

    private fun falha(endpointId: String, operacao: String, erro: Exception) {
        val atual = vizinhos[endpointId]
        if (atual != null) atualizar(endpointId, atual.identidade, EstadoVizinho.DESCOBERTO)
        publicarStatus("Não foi possível $operacao: ${erro.message ?: erro.javaClass.simpleName}")
    }

    private fun publicarStatus(texto: String) = main.post { if (ativo) eventos.status(texto) }
    private fun publicarVizinhos() {
        val copia = vizinhos.values.sortedWith(compareBy<Vizinho> { it.estado }.thenBy { it.identidade.nome }).toList()
        main.post { eventos.vizinhosAlterados(copia) }
    }
    private fun rotulo(endpointId: String) = vizinhos[endpointId]?.identidade?.rotulo ?: endpointId.take(8)

    companion object { private const val SERVICE_ID = "com.example.rastro" }
}
