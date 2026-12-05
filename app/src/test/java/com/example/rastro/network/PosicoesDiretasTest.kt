package com.example.rastro.network

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class PosicoesDiretasTest {
    private val a = UUID.randomUUID().toString()
    private val b = UUID.randomUUID().toString()
    private val vizinho = Vizinho("B", IdentidadeNo(b, "Mesmo nome"), EstadoVizinho.CONECTADO)
    private val enviados = mutableListOf<QuadroPosicao>()
    private val estado = PosicoesDiretas(a) { _, bytes -> enviados.add(requireNotNull(QuadroPosicao.decodificar(bytes))) }
    private val sessaoB = UUID.randomUUID().toString()
    private val amostra = AmostraMalha(-21.0, -45.0, 6.0, 2_000)

    private fun conectar(): String {
        estado.atualizarVizinhos(listOf(vizinho))
        val sessaoA = enviados.filterIsInstance<QuadroPosicao.Ola>().last().sessao
        estado.receber("B", QuadroPosicao.Ola(b, sessaoB).codificar(), 1_000)
        return sessaoA
    }

    @Test fun atualizaUmPontoEExpiraPelaIdadeOriginal() {
        val sessaoA = conectar()
        fun receber(n: Long, valor: AmostraMalha) = estado.receber("B",
            QuadroPosicao.Atualizacao(b, sessaoB, sessaoA, n, valor).codificar(), 1_000)
        receber(1, amostra)
        receber(2, amostra.copy(latitude = -22.0))
        receber(1, amostra)
        assertEquals(-22.0, estado.posicoes(28_999).single().latitude, 0.0)
        assertTrue(estado.posicoes(29_000).isEmpty())
    }

    @Test fun retiraEIgnoraPosicaoAtrasadaOuDeOutroEnlace() {
        val sessaoA = conectar()
        val primeiro = QuadroPosicao.Atualizacao(b, sessaoB, sessaoA, 1, amostra)
        estado.receber("B", primeiro.copy(origem = a).codificar(), 1_000)
        assertTrue(estado.posicoes(1_000).isEmpty())
        estado.receber("B", primeiro.codificar(), 1_000)
        assertEquals(1, estado.posicoes(1_000).size)
        estado.receber("B", primeiro.copy(sequencia = 2, amostra = null).codificar(), 2_000)
        estado.receber("B", primeiro.codificar(), 2_000)
        assertTrue(estado.posicoes(2_000).isEmpty())
        estado.atualizarVizinhos(emptyList())
        assertNotEquals(sessaoA, conectar())
        estado.receber("B", primeiro.codificar(), 3_000)
        assertTrue(estado.posicoes(3_000).isEmpty())
    }

    @Test fun exigeSuporteNaoRepeteLeituraERetiraUmaVez() {
        estado.atualizarVizinhos(listOf(vizinho.copy(estado = EstadoVizinho.DESCOBERTO)))
        assertTrue(enviados.isEmpty())
        estado.atualizarVizinhos(listOf(vizinho))
        estado.publicar(100, amostra)
        assertTrue(enviados.none { it is QuadroPosicao.Atualizacao })
        estado.receber("B", QuadroPosicao.Ola(b, sessaoB).codificar(), 1_000)
        estado.publicar(100, amostra)
        estado.publicar(100, amostra.copy(idadeMs = 7_000))
        estado.retirar()
        estado.retirar()
        val quadros = enviados.filterIsInstance<QuadroPosicao.Atualizacao>()
        assertEquals(listOf(1L, 2L), quadros.map { it.sequencia })
        assertEquals(amostra, quadros.first().amostra)
        assertNull(quadros.last().amostra)
    }

    @Test fun rejeitaQuadroInvalido() {
        val quadro = QuadroPosicao.Atualizacao(b, sessaoB, UUID.randomUUID().toString(), 1, amostra)
        val texto = quadro.codificar().toString(Charsets.UTF_8)
        for (invalido in listOf(texto.replace("-21.0", "NaN"), texto.replace("-45.0", "181.0"),
            texto.replace("RPV1", "RPV2"), texto.replace("2000", "30000"), texto + "x".repeat(256))) {
            assertNull(QuadroPosicao.decodificar(invalido.toByteArray()))
        }
    }
}
