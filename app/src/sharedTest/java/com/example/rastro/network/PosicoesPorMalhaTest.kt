package com.example.rastro.network

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PosicoesPorMalhaTest {
    private val ids = List(3) { UUID.randomUUID().toString() }
    private val nomes = ids.mapIndexed { i, id -> IdentidadeNo(id, ('A' + i).toString()) }
    private val chaves = List(3) { gerarChave() }
    private val utc = 1_000_000L
    private val amostra = AmostraMalha(-21.0, -45.0, 9.0, 2_000)
    private data class Entrega(val de: Int, val para: Int, val bytes: ByteArray)
    private val fila = ArrayDeque<Entrega>()
    private val nos = ids.mapIndexed { i, id ->
        PosicoesPorMalha(id, { endpoint, bytes -> fila.add(Entrega(i, endpoint.toInt(), bytes)) }) { chaves[i] }
    }
    private val rota = RotaIndireta(nomes[2], 2, nomes[1], 10_000)

    private fun vizinhos(no: Int, vararg pares: Int) = nos[no].atualizarVizinhos(
        pares.map { Vizinho(it.toString(), nomes[it], EstadoVizinho.CONECTADO) }, pares.map(Int::toString).toSet()
    )

    private fun entregar(utcMs: Long = utc, monoMs: Long = 10_000) {
        var contagem = 0
        while (fila.isNotEmpty()) {
            check(++contagem <= 30) { "Loop no encaminhamento" }
            val e = fila.removeFirst()
            nos[e.para].receber(e.de.toString(), e.bytes, utcMs, monoMs)
        }
    }

    private fun cadeia() {
        vizinhos(0, 1)
        vizinhos(1, 0, 2)
        vizinhos(2, 1)
        entregar()
    }

    @Test fun repassaCParaAComDoisSaltosEExpiraComARota() {
        cadeia()
        nos[2].publicar(8_000, amostra, utc)
        entregar(utc + 2_000)
        assertTrue(nos[0].posicoes(emptyList(), 10_000, 16_000).isEmpty())
        val ponto = nos[0].posicoes(listOf(rota), 11_000, 16_000).single()
        assertEquals(2, ponto.saltos)
        assertEquals(5_000L, ponto.idadeMs(11_000))
        assertTrue(nos[0].posicoes(listOf(rota), 26_000, 16_000).isEmpty())
        vizinhos(0)
        assertTrue(nos[0].posicoes(listOf(rota), 11_000, 16_000).isEmpty())
    }

    @Test fun retiradaBloqueiaRepeticaoEEnlaceDiretoTemPreferencia() {
        cadeia()
        nos[2].publicar(8_000, amostra, utc)
        val original = fila.first().bytes
        entregar()
        assertEquals(1, nos[0].posicoes(listOf(rota), 10_000, 16_000).size)
        vizinhos(0, 1, 2)
        entregar()
        assertTrue(nos[0].posicoes(listOf(rota), 10_000, 16_000).isEmpty())
        vizinhos(0, 1)
        nos[2].retirar(utc + 1_000)
        entregar(utc + 1_000)
        nos[1].receber("2", original, utc + 1_000, 11_000)
        assertTrue(fila.isEmpty())
        assertTrue(nos[0].posicoes(listOf(rota), 11_000, 16_000).isEmpty())
    }

    @Test fun rejeitaAdulteracaoTrocaDeChaveEPacoteVencido() {
        cadeia()
        val pacote = QuadroPosicaoMalha.assinar(ids[2], utc, amostra, chaves[2])
        val adulterado = pacote.copy(dados = pacote.dados.copy(amostra = amostra.copy(latitude = -22.0)))
        nos[1].receber("2", adulterado.codificar(), utc, 10_000)
        assertTrue(fila.isEmpty())
        nos[1].receber("2", pacote.codificar(), utc + 30_000, 10_000)
        assertTrue(fila.isEmpty())
        nos[1].receber("2", pacote.codificar(), utc, 10_000)
        entregar()
        val outro = QuadroPosicaoMalha.assinar(ids[2], utc + 5_000, amostra.copy(latitude = -22.0), gerarChave())
        nos[1].receber("2", outro.codificar(), utc + 5_000, 15_000)
        assertTrue(fila.isEmpty())
        assertEquals(-21.0, nos[0].posicoes(listOf(rota), 15_000, 16_000).single().latitude, 0.0)
    }

    @Test fun naoPropagaAlemDoLimiteNemSemNegociacao() {
        vizinhos(1, 0, 2)
        fila.clear()
        val pacote = QuadroPosicaoMalha.assinar(ids[2], utc, amostra, chaves[2])
        nos[1].receber("2", pacote.codificar(), utc, 10_000)
        assertTrue(fila.isEmpty())
        cadeia()
        val limite = QuadroPosicaoMalha.assinar(UUID.randomUUID().toString(), utc, amostra, gerarChave())
            .copy(saltos = QuadroPosicaoMalha.MAX_SALTOS)
        nos[1].receber("2", limite.codificar(), utc, 10_000)
        assertTrue(fila.isEmpty())
    }

    private fun gerarChave(): KeyPair = KeyPairGenerator.getInstance("EC").run {
        initialize(ECGenParameterSpec("secp256r1"))
        generateKeyPair()
    }
}
