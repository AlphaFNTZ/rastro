package com.example.rastro.network

import java.util.UUID

internal data class AmostraMalha(
    val latitude: Double, val longitude: Double, val precisaoMetros: Double?, val idadeMs: Long
) {
    init {
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0)
        require(precisaoMetros == null || precisaoMetros.isFinite() && precisaoMetros >= 0)
        require(idadeMs in 0 until VALIDADE_POSICAO_MS)
    }
}

internal const val VALIDADE_POSICAO_MS = 30_000L

internal sealed interface QuadroPosicao {
    val origem: String
    val sessao: String

    data class Ola(override val origem: String, override val sessao: String) : QuadroPosicao

    data class Atualizacao(
        override val origem: String, override val sessao: String, val destinatario: String,
        val sequencia: Long, val amostra: AmostraMalha?
    ) : QuadroPosicao

    fun codificar(): ByteArray = when (this) {
        is Ola -> listOf(PREFIXO, "ola", origem, sessao)
        is Atualizacao -> listOf(PREFIXO, if (amostra == null) "retirar" else "posicao",
            origem, sessao, destinatario, sequencia) + (amostra?.let {
                listOf(it.latitude, it.longitude, it.precisaoMetros ?: "", it.idadeMs)
            } ?: emptyList())
    }.joinToString("|").toByteArray(Charsets.UTF_8)

    companion object {
        const val MAX_BYTES = 256
        private const val PREFIXO = "RPV1"
        fun reconhece(bytes: ByteArray) = bytes.size >= 5 &&
            bytes[0] == 82.toByte() && bytes[1] == 80.toByte() && bytes[2] == 86.toByte() && bytes[4] == 124.toByte()

        fun decodificar(bytes: ByteArray): QuadroPosicao? {
            if (bytes.size !in 1..MAX_BYTES) return null
            return runCatching {
                val c = bytes.toString(Charsets.UTF_8).split('|')
                require(c[0] == PREFIXO)
                val origem = uuid(c[2])
                val sessao = uuid(c[3])
                when (c[1]) {
                    "ola" -> { require(c.size == 4); Ola(origem, sessao) }
                    "posicao", "retirar" -> {
                        val temPosicao = c[1] == "posicao"
                        require(c.size == if (temPosicao) 10 else 6)
                        Atualizacao(origem, sessao, uuid(c[4]), c[5].toLong().also { require(it > 0) },
                            if (temPosicao) AmostraMalha(c[6].toDouble(), c[7].toDouble(),
                                c[8].takeIf(String::isNotEmpty)?.toDouble(), c[9].toLong()) else null)
                    }
                    else -> error("Quadro desconhecido")
                }
            }.getOrNull()
        }

        private fun uuid(valor: String) = UUID.fromString(valor).toString().also { require(it == valor) }
    }
}

data class PosicaoVizinho(
    val identidade: IdentidadeNo, val latitude: Double, val longitude: Double, val precisaoMetros: Double?,
    val idadeNoRecebimentoMs: Long, val recebidaEmMs: Long, val saltos: Int = 1
) {
    fun idadeMs(agoraMs: Long) = idadeNoRecebimentoMs + (agoraMs - recebidaEmMs).coerceAtLeast(0)
}

/** Estado efêmero da posição. Usado somente na thread principal do serviço. */
internal class PosicoesDiretas(
    private val origem: String,
    private val enviar: (String, ByteArray) -> Unit
) {
    private class Enlace(val identidade: IdentidadeNo) {
        val sessaoLocal = UUID.randomUUID().toString()
        var sessaoRemota: String? = null
        var tentativasOla = 0
        var recebida = 0L
        var enviada = 0L
        var ultimaLeitura: Long? = null
        var posicao: PosicaoVizinho? = null
    }

    private val enlaces = linkedMapOf<String, Enlace>()

    fun atualizarVizinhos(vizinhos: List<Vizinho>) {
        val diretos = vizinhos.filter { it.estado == EstadoVizinho.CONECTADO && it.identidade.id != origem }
            .associateBy { it.endpointId }
        enlaces.entries.removeAll { (endpoint, enlace) -> diretos[endpoint]?.identidade != enlace.identidade }
        for ((endpoint, vizinho) in diretos) {
            if (endpoint in enlaces) continue
            val enlace = Enlace(vizinho.identidade)
            enlaces[endpoint] = enlace
            anunciar(endpoint, enlace)
        }
    }

    fun receber(endpoint: String, bytes: ByteArray, agoraMs: Long) {
        val enlace = enlaces[endpoint] ?: return
        val quadro = QuadroPosicao.decodificar(bytes) ?: return
        if (quadro.origem != enlace.identidade.id) return
        when (quadro) {
            is QuadroPosicao.Ola -> {
                if (enlace.sessaoRemota != null) return
                enlace.sessaoRemota = quadro.sessao
                anunciar(endpoint, enlace)
            }
            is QuadroPosicao.Atualizacao -> {
                if (quadro.sessao != enlace.sessaoRemota || quadro.destinatario != enlace.sessaoLocal ||
                    quadro.sequencia <= enlace.recebida) return
                enlace.recebida = quadro.sequencia
                enlace.posicao = quadro.amostra?.let {
                    PosicaoVizinho(enlace.identidade, it.latitude, it.longitude, it.precisaoMetros, it.idadeMs, agoraMs)
                }
            }
        }
    }

    fun endpointsCompativeis(): Set<String> = enlaces.filterValues { it.sessaoRemota != null }.keys

    fun renegociar() {
        for ((endpoint, enlace) in enlaces) {
            if (enlace.tentativasOla < 3) anunciar(endpoint, enlace)
        }
    }

    fun publicar(leituraMs: Long, amostra: AmostraMalha) {
        for ((endpoint, enlace) in enlaces) {
            if (enlace.ultimaLeitura == leituraMs) continue
            if (enviarAtualizacao(endpoint, enlace, amostra)) enlace.ultimaLeitura = leituraMs
        }
    }

    fun retirar() {
        for ((endpoint, enlace) in enlaces) {
            if (enlace.ultimaLeitura == null) continue
            enviarAtualizacao(endpoint, enlace, null)
            enlace.ultimaLeitura = null
        }
    }

    fun posicoes(agoraMs: Long): List<PosicaoVizinho> {
        for (enlace in enlaces.values) {
            if (enlace.posicao?.idadeMs(agoraMs)?.let { it >= VALIDADE_POSICAO_MS } == true) enlace.posicao = null
        }
        return enlaces.values.mapNotNull { it.posicao }.groupBy { it.identidade.id }
            .values.mapNotNull { pontos -> pontos.minByOrNull { it.idadeMs(agoraMs) } }
    }

    fun limpar() = enlaces.clear()

    private fun anunciar(endpoint: String, enlace: Enlace) {
        enlace.tentativasOla++
        enviar(endpoint, QuadroPosicao.Ola(origem, enlace.sessaoLocal).codificar())
    }

    private fun enviarAtualizacao(endpoint: String, enlace: Enlace, amostra: AmostraMalha?): Boolean {
        val destino = enlace.sessaoRemota ?: return false
        enviar(endpoint, QuadroPosicao.Atualizacao(origem, enlace.sessaoLocal, destino, ++enlace.enviada, amostra).codificar())
        return true
    }
}
