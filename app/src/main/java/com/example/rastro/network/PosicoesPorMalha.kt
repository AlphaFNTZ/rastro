package com.example.rastro.network

import java.security.KeyFactory
import java.security.KeyPair
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID

internal data class PosicaoAssinada(
    val origem: String, val id: String, val emitidaMs: Long, val amostra: AmostraMalha?, val chave: String
) {
    fun corpo(): String = (listOf("RPL1", origem, id, emitidaMs, chave) +
        (amostra?.let { listOf(it.latitude, it.longitude, it.precisaoMetros ?: "", it.idadeMs) }
            ?: listOf("", "", "", ""))).joinToString("|")
}

internal object QuadroPosicaoMalha {
    const val MAX_BYTES = 768
    const val MAX_SALTOS = 4
    const val TOLERANCIA_RELOGIO_MS = 5_000L
    val ola = "RPL1|ola".toByteArray()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    data class Pacote(val dados: PosicaoAssinada, val assinatura: String, val saltos: Int) {
        fun codificar() = "${dados.corpo()}|$assinatura|$saltos".toByteArray()
    }

    fun reconhece(bytes: ByteArray): Boolean =
        bytes.size >= 5 && bytes[0] == 82.toByte() && bytes[1] == 80.toByte() &&
            bytes[2] == 76.toByte() && bytes[4] == 124.toByte()

    fun assinar(origem: String, agora: Long, amostra: AmostraMalha?, chaves: KeyPair): Pacote {
        val dados = PosicaoAssinada(origem, UUID.randomUUID().toString(), agora, amostra,
            encoder.encodeToString(chaves.public.encoded))
        val assinatura = Signature.getInstance("SHA256withECDSA").apply {
            initSign(chaves.private)
            update(dados.corpo().toByteArray())
        }.sign()
        return Pacote(dados, encoder.encodeToString(assinatura), 1)
    }

    fun ler(bytes: ByteArray): Pacote? {
        if (bytes.size !in 1..MAX_BYTES) return null
        return runCatching {
            val c = bytes.toString(Charsets.UTF_8).split('|')
            require(c.size == 11 && c[0] == "RPL1")
            require(UUID.fromString(c[1]).toString() == c[1] && UUID.fromString(c[2]).toString() == c[2])
            val emitida = c[3].toLong().also { require(it > 0) }
            val amostra = if (c.subList(5, 9).all(String::isEmpty)) null else
                AmostraMalha(c[5].toDouble(), c[6].toDouble(), c[7].takeIf(String::isNotEmpty)?.toDouble(), c[8].toLong())
            val dados = PosicaoAssinada(c[1], c[2], emitida, amostra, c[4])
            require(dados.corpo() == c.take(9).joinToString("|"))
            val saltos = c[10].toInt().also { require(it in 1..MAX_SALTOS) }
            require(c[4].length <= 160 && c[9].length <= 110)
            Pacote(dados, c[9], saltos)
        }.getOrNull()
    }

    fun verificar(pacote: Pacote): Boolean = runCatching {
        val chave = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decoder.decode(pacote.dados.chave)))
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(chave)
            update(pacote.dados.corpo().toByteArray())
            verify(decoder.decode(pacote.assinatura))
        }
    }.getOrDefault(false)
}

/** Recebe e encaminha somente entre enlaces que negociaram RPL1. Não há fila persistente. */
internal class PosicoesPorMalha(
    private val local: String,
    private val enviar: (String, ByteArray) -> Unit,
    private val chaves: () -> KeyPair
) {
    private val diretos = linkedMapOf<String, IdentidadeNo>()
    private val habilitados = mutableSetOf<String>()
    private val anuncios = mutableMapOf<String, Int>()
    private data class Origem(val chave: String, val emitidaMs: Long, val ponto: PosicaoVizinho?, val via: String)
    private val origens = linkedMapOf<String, Origem>()
    private var ultimaLeitura: Long? = null
    private var ultimaEmissaoMs = 0L

    fun atualizarVizinhos(vizinhos: List<Vizinho>, compativeis: Set<String>) {
        val atuais = vizinhos.filter { it.estado == EstadoVizinho.CONECTADO }.associate { it.endpointId to it.identidade }
        val removidos = diretos.filter { (endpoint, identidade) -> atuais[endpoint] != identidade }.keys
        habilitados.removeAll(removidos)
        anuncios.keys.removeAll(removidos)
        origens.replaceAll { _, origem -> if (origem.via in removidos) origem.copy(ponto = null) else origem }
        diretos.clear()
        diretos.putAll(atuais)
        for (endpoint in compativeis.intersect(diretos.keys)) {
            if (endpoint !in habilitados && (anuncios[endpoint] ?: 0) < 3) anunciar(endpoint)
        }
    }

    fun receber(endpoint: String, bytes: ByteArray, utcMs: Long, monoMs: Long) {
        val vizinho = diretos[endpoint] ?: return
        if (bytes.contentEquals(QuadroPosicaoMalha.ola)) {
            if (habilitados.add(endpoint)) anunciar(endpoint)
            return
        }
        if (endpoint !in habilitados) return
        val pacote = QuadroPosicaoMalha.ler(bytes) ?: return
        val dados = pacote.dados
        if (dados.origem == local || (pacote.saltos == 1) != (dados.origem == vizinho.id)) return
        val idadeEmissao = utcMs - dados.emitidaMs
        if (idadeEmissao < -QuadroPosicaoMalha.TOLERANCIA_RELOGIO_MS || idadeEmissao >= VALIDADE_POSICAO_MS) return
        val idade = idadeEmissao.coerceAtLeast(0) + (dados.amostra?.idadeMs ?: 0)
        val anterior = origens[dados.origem]
        if (idade >= VALIDADE_POSICAO_MS ||
            anterior?.let { dados.emitidaMs <= it.emitidaMs || dados.chave != it.chave } == true ||
            !QuadroPosicaoMalha.verificar(pacote)) return
        if (anterior == null && origens.size >= LIMITE_ORIGENS) {
            val vencida = origens.entries.firstOrNull { utcMs - it.value.emitidaMs >= VALIDADE_POSICAO_MS } ?: return
            origens.remove(vencida.key)
        }
        if (dados.amostra != null && anterior?.ponto != null && dados.emitidaMs - anterior.emitidaMs < 1_000L) return
        val ponto = dados.amostra?.let {
            PosicaoVizinho(IdentidadeNo(dados.origem, ""), it.latitude, it.longitude, it.precisaoMetros,
                idade, monoMs, pacote.saltos)
        }
        origens[dados.origem] = Origem(dados.chave, dados.emitidaMs, ponto, endpoint)
        if (pacote.saltos < QuadroPosicaoMalha.MAX_SALTOS) {
            transmitir(pacote.copy(saltos = pacote.saltos + 1), endpoint)
        }
    }

    fun publicar(leitura: Long, amostra: AmostraMalha, utcMs: Long) {
        if (leitura == ultimaLeitura || habilitados.isEmpty() || utcMs - ultimaEmissaoMs < 4_000L) return
        if (emitir(amostra, utcMs)) ultimaLeitura = leitura
    }

    fun retirar(utcMs: Long) {
        if (ultimaLeitura == null) return
        if (habilitados.isEmpty() || emitir(null, utcMs)) ultimaLeitura = null
    }

    fun posicoes(rotas: Collection<RotaIndireta>, monoMs: Long, validadeRota: Long): List<PosicaoVizinho> {
        origens.replaceAll { _, origem ->
            if (origem.ponto?.idadeMs(monoMs)?.let { it >= VALIDADE_POSICAO_MS } == true) origem.copy(ponto = null)
            else origem
        }
        return rotas.mapNotNull { rota ->
            val origem = origens[rota.identidade.id] ?: return@mapNotNull null
            val ponto = origem.ponto ?: return@mapNotNull null
            if (monoMs - rota.atualizadoEmMs >= validadeRota || ponto.idadeMs(monoMs) >= VALIDADE_POSICAO_MS ||
                diretos[origem.via]?.id != rota.via.id || diretos.values.any { it.id == rota.identidade.id }) null
            else ponto.copy(identidade = rota.identidade)
        }
    }

    fun limpar() {
        diretos.clear()
        habilitados.clear()
        anuncios.clear()
        origens.clear()
        ultimaLeitura = null
        ultimaEmissaoMs = 0
    }

    private fun anunciar(endpoint: String) {
        anuncios[endpoint] = (anuncios[endpoint] ?: 0) + 1
        enviar(endpoint, QuadroPosicaoMalha.ola)
    }

    private fun emitir(amostra: AmostraMalha?, utcMs: Long): Boolean {
        val agora = maxOf(utcMs, ultimaEmissaoMs + 1)
        val pacote = runCatching { QuadroPosicaoMalha.assinar(local, agora, amostra, chaves()) }.getOrNull() ?: return false
        ultimaEmissaoMs = agora
        transmitir(pacote, null)
        return true
    }

    private fun transmitir(pacote: QuadroPosicaoMalha.Pacote, exceto: String?) {
        val bytes = pacote.codificar()
        habilitados.filter { it != exceto }.forEach { enviar(it, bytes) }
    }

    private companion object { const val LIMITE_ORIGENS = 256 }
}
