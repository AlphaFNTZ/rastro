package com.example.rastro.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PoliticaReconexaoTest {
    @Test fun menorIdTemPrioridadeMasOutroLadoPodeIniciar() {
        assertEquals(0L, PoliticaReconexao.atrasoInicial("a", "b"))
        val espera = PoliticaReconexao.atrasoInicial("b", "a")
        assertTrue(espera in 1 until PoliticaReconexao.PRAZO_MS)
    }

    @Test fun atrasosCrescemAteOTetoEMantemPreferencia() {
        val preferido = (1..8).map { PoliticaReconexao.atrasoAposFalha(it, "a", "b") }
        val alternativo = (1..8).map { PoliticaReconexao.atrasoAposFalha(it, "b", "a") }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L), preferido.take(4))
        assertEquals(preferido[3], preferido.last())
        assertTrue(preferido.zip(alternativo).all { (a, b) -> a < b && b < PoliticaReconexao.PRAZO_MS })
    }
}
