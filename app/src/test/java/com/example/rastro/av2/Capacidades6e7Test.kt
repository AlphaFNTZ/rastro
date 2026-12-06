package com.example.rastro.av2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Dados SINTÉTICOS para os testes da AV2 — nunca usados como evidência física. */
object SinteticoAv2 {
    /** 2026-11-02 00:00 em America/Sao_Paulo (segunda-feira), em UTC ms. */
    const val SEGUNDA_MS = 1_793_588_400_000L
    const val DIA_MS = 86_400_000L

    /**
     * Rotina de [dias] dias, uma observação por minuto: em "casa" (0, 0) fora do horário de aula, sem
     * vizinhos; na "universidade" (2000, 500) das 8 h às 12 h em dias úteis, com vizinhos em [pAula]
     * das observações; em trânsito por 20 min antes e depois.
     */
    fun rotina(dias: Int, semente: Long, pAula: Double = 0.9, pCasa: Double = 0.03): List<Observacao> {
        val rnd = Random(semente)
        val saida = ArrayList<Observacao>()
        for (d in 0 until dias) for (m in 0 until 1440) {
            val t = SEGUNDA_MS + d * DIA_MS + m * 60_000L
            val util = d % 7 < 5
            val hora = m / 60.0
            val (e, n, mov, p) = when {
                util && hora >= 8.0 && hora < 12.0 -> Quad(2000.0, 500.0, false, pAula)
                util && ((hora >= 7.66 && hora < 8.0) || (hora >= 12.0 && hora < 12.34)) -> Quad(1000.0, 250.0, true, 0.2)
                else -> Quad(0.0, 0.0, false, pCasa)
            }
            saida.add(Observacao(t, e + rnd.nextGaussian() * 8, n + rnd.nextGaussian() * 8, 10.0, mov,
                if (rnd.nextDouble() < p) 1 + rnd.nextInt(2) else 0, 80, 30.0, true))
        }
        return saida
    }
    data class Quad(val e: Double, val n: Double, val mov: Boolean, val p: Double)
}

class PerfiladorTest {
    @Test fun `estatistica - media desvio e extremos batem com o calculo direto`() {
        val e = EstatisticaTempo(capacidade = 16)
        listOf(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0).forEach(e::registrar)
        assertEquals(5.0, e.media, 1e-12)
        assertEquals(2.138089935, e.desvio, 1e-8)
        assertEquals(2.0, e.minimo, 0.0); assertEquals(9.0, e.maximo, 0.0)
        assertEquals(9.0, e.percentil(1.0), 0.0)
        assertEquals(4.0, e.percentil(0.5), 0.0)
    }

    @Test fun `estatistica - memoria constante e percentil plausivel depois de um milhao de amostras`() {
        val e = EstatisticaTempo(capacidade = 512, semente = 7)
        val rnd = Random(1)
        repeat(1_000_000) { e.registrar(rnd.nextDouble() * 100) }
        assertEquals(1_000_000L, e.n)
        // O reservatório tem 512 posições, não um milhão: o percentil é estimado, com erro de poucos pontos.
        assertEquals(95.0, e.percentil(0.95), 4.0)
        assertEquals(50.0, e.media, 0.2)
    }

    @Test fun `medidor - conta prazos perdidos e mede jitter`() {
        val m = MedidorTarefa("t", periodoMs = 20.0, prazoMs = 20.0)
        var t = 1_000_000_000L
        repeat(10) { m.registrar(t, t + 2_000_000L, t); t += 20_000_000L }
        m.registrar(t + 5_000_000L, t + 30_000_000L, t) // começou 5 ms atrasada e levou 25 ms: resposta de 30 ms
        val r = m.resumo()
        assertEquals(11L, r.ativacoes)
        assertEquals(1L, r.prazosPerdidos)
        assertEquals(30.0, r.respostaMaxMs, 1e-9)
        assertEquals(5.0, r.jitterMaxMs, 1e-9)
        assertEquals(25.0, r.cMaxMs, 1e-9)
        m.reiniciar()
        assertEquals(0L, m.resumo().ativacoes)
    }

    @Test fun `tempo de resposta - exemplo classico de prioridade fixa`() {
        // Burns e Wellings: (T, C) = (7, 3), (12, 3), (20, 5). U = 0,929 passa do limite de Liu e Layland (0,780),
        // mas a análise de tempo de resposta mostra R = 3, 6 e 20: escalonável, a última no limite do prazo.
        val a = AnaliseEscalonabilidade.analisar(listOf(TarefaRm("c", 20.0, 20.0, 5.0), TarefaRm("a", 7.0, 7.0, 3.0), TarefaRm("b", 12.0, 12.0, 3.0)))
        assertEquals(listOf("a", "b", "c"), a.respostas.map { it.tarefa.nome })
        assertEquals(listOf(3.0, 6.0, 20.0), a.respostas.map { it.respostaMs })
        assertTrue(a.escalonavel)
        assertTrue(a.utilizacao > a.limiteLiuLayland)
        assertEquals(0.9286, a.utilizacao, 1e-4)
    }

    @Test fun `tempo de resposta - conjunto nao escalonavel e bloqueio`() {
        val a = AnaliseEscalonabilidade.analisar(listOf(TarefaRm("a", 5.0, 5.0, 3.0), TarefaRm("b", 10.0, 10.0, 5.0)))
        assertFalse(a.escalonavel)
        assertTrue(a.respostas[0].escalonavel); assertFalse(a.respostas[1].escalonavel)
        // O bloqueio por região crítica soma ao tempo de resposta de todas.
        val b = AnaliseEscalonabilidade.analisar(listOf(TarefaRm("a", 10.0, 10.0, 2.0)), bloqueioMs = 1.5)
        assertEquals(3.5, b.respostas[0].respostaMs, 1e-12)
    }

    @Test fun `tarefas na mesma thread - bloqueio pela de menor prioridade que ja comecou`() {
        val ts = listOf(TarefaRm("x", 5.0, 5.0, 1.0), TarefaRm("c", 10.0, 10.0, 1.0), TarefaRm("ag", 30.0, 30.0, 8.0))
        assertEquals(2.0, AnaliseEscalonabilidade.analisar(ts).respostas.first { it.tarefa.nome == "c" }.respostaMs, 1e-9)
        val com = AnaliseEscalonabilidade.analisar(ts, grupos = listOf(setOf("c", "ag")))
        val c = com.respostas.first { it.tarefa.nome == "c" }
        assertEquals(8.0, c.bloqueioMs, 1e-9)
        assertFalse(c.escalonavel)                    // 1 + 8 + ⌈9/5⌉·1 = 11 > 10
        assertEquals(0.0, com.respostas.first { it.tarefa.nome == "ag" }.bloqueioMs, 1e-9)
        assertEquals(0.0, com.respostas.first { it.tarefa.nome == "x" }.bloqueioMs, 1e-9)
    }

    @Test fun `csv de tarefas - ida e volta`() {
        val p = Perfilador()
        val m = p.tarefa("imu", 20.0)
        var t = 5_000_000_000L
        repeat(50) { m.registrar(t, t + 300_000L, t - 100_000L); t += 20_000_000L }
        val linha = TarefasCsv.linha(123L, "normal", p.resumo().single())
        val lido = TarefasCsv.ler(TarefasCsv.CABECALHO + "\n" + linha + "\n").single()
        assertEquals("normal", lido.carga); assertEquals("imu", lido.resumo.nome)
        assertEquals(50L, lido.resumo.ativacoes); assertEquals(0.3, lido.resumo.cMediaMs, 1e-4)
        assertEquals(0.4, lido.resumo.respostaMaxMs, 1e-4)
    }

    @Test fun `grade de taxa fixa - suspensao do aparelho nao vira atraso`() {
        // Relógio do executor (para na suspensão): cada ativação começa 2 ms depois da liberação e dura 3 ms.
        val t = 1_000_000_000L
        val grade = GradeTaxaFixa(5 * t, t)
        val m = MedidorTarefa("registro-1hz", 1000.0, 1000.0)
        repeat(100) { k -> val inicio = 5 * t + k * t + 2_000_000L; m.registrar(inicio, inicio + 3_000_000L, grade.proxima()) }
        val r = m.resumo()
        assertEquals(0L, r.prazosPerdidos)
        assertTrue(r.respostaMaxMs < 6.0)
    }

    @Test fun `grade antiga - liberacao num relogio que conta a suspensao acumula atraso falso`() {
        // O defeito da coleta de 28/11 a 05/12: início e fim num relógio que anda na suspensão, liberação
        // contada por ativação. Uma suspensão de 30 s no meio faz todas as ativações seguintes "perderem" o prazo.
        val t = 1_000_000_000L
        val m = MedidorTarefa("registro-1hz", 1000.0, 1000.0)
        var suspenso = 0L
        repeat(100) { k ->
            if (k == 50) suspenso = 30 * t
            val inicio = k * t + 2_000_000L + suspenso
            m.registrar(inicio, inicio + 3_000_000L, k * t)
        }
        assertEquals(50L, m.resumo().prazosPerdidos)
    }
}

class AprendizadoTest {
    @Test fun `movimento - parado e andando`() {
        val d = DetectorMovimento()
        assertNull(d.atualizar(DoubleArray(5) { 9.8 }))
        assertEquals(false, d.atualizar(DoubleArray(50) { 9.80 + 0.01 * (it % 2) }))
        assertEquals(true, d.atualizar(DoubleArray(50) { 9.8 + 2.0 * kotlin.math.sin(it * 0.6) }))
        assertTrue(d.ultimaVariancia > 1.0)
    }

    @Test fun `lugares - agrupa visitas proximas e separa lugares distantes`() {
        val g = AgrupadorLugares(raioM = 75.0, maxLugares = 4)
        val rnd = Random(3)
        repeat(200) { g.observar(rnd.nextGaussian() * 10, rnd.nextGaussian() * 10, it.toLong()) }
        repeat(200) { g.observar(1000 + rnd.nextGaussian() * 10, 500 + rnd.nextGaussian() * 10, 1000L + it) }
        assertEquals(2, g.quantidade)
        assertEquals(0.0, g.centro(0)[0], 5.0); assertEquals(1000.0, g.centro(1)[0], 5.0)
        assertEquals(0, g.consultar(5.0, -5.0)); assertEquals(1, g.consultar(990.0, 510.0)); assertEquals(-1, g.consultar(500.0, 250.0))
    }

    @Test fun `lugares - memoria constante, recicla o menos visitado recentemente`() {
        val g = AgrupadorLugares(raioM = 50.0, maxLugares = 3)
        for (i in 0 until 10) g.observar(i * 1000.0, 0.0, i.toLong())
        assertEquals(3, g.quantidade)
        // Os três últimos sobrevivem; o primeiro foi reciclado.
        assertEquals(-1, g.consultar(0.0, 0.0)); assertTrue(g.consultar(9000.0, 0.0) >= 0)
    }

    @Test fun `encontros - aprende o padrao e esquece devagar`() {
        val m = ModeloEncontros(maxLugares = 4)
        val aula = Contexto(1, 2, false); val casa = Contexto(0, 5, false)
        repeat(100) { m.atualizar(aula, it % 10 != 0); m.atualizar(casa, false) }
        assertEquals(0.9, m.prever(aula).p, 0.12); assertEquals(0, m.prever(aula).nivel)
        assertEquals(0.0, m.prever(casa).p, 1e-9)
        // Contexto nunca visto recua para o global.
        assertEquals(2, m.prever(Contexto(3, 0, true)).nivel)
        // Mudança de regime: depois de 200 observações sem contato na aula, a probabilidade cai.
        repeat(200) { m.atualizar(aula, false) }
        assertTrue(m.prever(aula).p < 0.05)
    }

    @Test fun `encontros - o estado nao cresce com o numero de observacoes`() {
        val a = Aprendiz()
        val antes = a.encontros.tamanhoEstado
        val textoAntes = a.serializar().length
        SinteticoAv2.rotina(dias = 60, semente = 5).forEach { a.observar(it) }
        assertEquals(antes, a.encontros.tamanhoEstado)
        assertTrue(a.lugares.quantidade <= a.lugares.maxLugares)
        // 86 400 observações cabem em poucos KiB de estado serializado.
        assertTrue(a.serializar().length < 16_000)
        assertTrue(a.serializar().length > textoAntes)
    }

    @Test fun `predicao - em dias retidos o padrao aprendido vence a linha de base`() {
        val todos = SinteticoAv2.rotina(dias = 14, semente = 11)
        val corte = SinteticoAv2.SEGUNDA_MS + 10 * SinteticoAv2.DIA_MS
        val r = AvaliacaoPredicao.avaliar(todos.filter { it.tempoUtcMs < corte }, todos.filter { it.tempoUtcMs >= corte })
        assertEquals(14_400, r.observacoesTreino); assertEquals(5_760, r.observacoesRetidas)
        assertTrue("Brier ${r.brier} deveria ser bem menor que o da base ${r.brierBase}", r.brier < 0.5 * r.brierBase)
        assertTrue(r.ganho > 0.5)
        assertTrue(r.acuracia > r.acuraciaBase)
        assertEquals(2, r.lugares)
    }

    @Test fun `predicao - observacoes com radio em ciclo nao ensinam ausencia de contato`() {
        val a = Aprendiz()
        val o = Observacao(SinteticoAv2.SEGUNDA_MS, 0.0, 0.0, 5.0, false, 0, 80, 30.0, radioContinuo = false)
        repeat(50) { a.observar(o.copy(tempoUtcMs = o.tempoUtcMs + it * 60_000L)) }
        assertEquals(0L, a.encontros.nGlobal)
    }

    @Test fun `serializacao - ida e volta preserva as previsoes`() {
        val a = Aprendiz()
        val dados = SinteticoAv2.rotina(dias = 7, semente = 2)
        dados.forEach { a.observar(it) }
        val b = Aprendiz()
        assertTrue(b.restaurar(a.serializar()))
        dados.take(2000).forEach { assertEquals(a.prever(it).p, b.prever(it).p, 1e-5) }
        assertFalse(Aprendiz().restaurar("lixo"))
    }

    @Test fun `csv de observacoes - ida e volta com campos vazios`() {
        val a = Observacao(1_793_588_400_000L, 12.5, -3.0, 4.0, true, 2, 77, 31.5, true)
        val b = Observacao(1_793_588_460_000L, null, null, null, null, 0, null, null, false)
        val lido = ObservacaoCsv.ler(ObservacaoCsv.CABECALHO + "\n" + ObservacaoCsv.linha(a) + "\n" + ObservacaoCsv.linha(b) + "\n")
        assertEquals(listOf(a, b), lido)
    }

    @Test fun `plano anonimo - preserva distancias e esconde a posicao`() {
        val p1 = PlanoAnonimo(-21.0, -45.0, 0.0); val p2 = PlanoAnonimo(-20.5, -44.2, 1.234)
        val a = doubleArrayOf(-21.2266, -44.9789); val b = doubleArrayOf(-21.2290, -44.9750)
        val d1 = PlanoAnonimo.distancia(p1.paraPlano(a[0], a[1]), p1.paraPlano(b[0], b[1]))
        val d2 = PlanoAnonimo.distancia(p2.paraPlano(a[0], a[1]), p2.paraPlano(b[0], b[1]))
        // A projeção plana usa o cosseno da latitude da ORIGEM: com a origem a dezenas de km, a distância
        // erra uns 0,3% (1,5 m em 485 m), irrelevante para lugares de 75 m de raio.
        assertEquals(d1, d2, 2.0)
        assertEquals(Orientacao.distanciaM(a[0], a[1], b[0], b[1]), d1, 2.0)
        assertNotEquals(p1.paraPlano(a[0], a[1])[0], p2.paraPlano(a[0], a[1])[0], 1000.0)
    }

    @Test fun `faixa horaria e tipo de dia usam o fuso de Sao Paulo`() {
        assertEquals(0, ModeloEncontros.faixa(SinteticoAv2.SEGUNDA_MS))
        assertEquals(2, ModeloEncontros.faixa(SinteticoAv2.SEGUNDA_MS + 9 * 3_600_000L))
        assertFalse(ModeloEncontros.fimDeSemana(SinteticoAv2.SEGUNDA_MS))
        assertTrue(ModeloEncontros.fimDeSemana(SinteticoAv2.SEGUNDA_MS + 5 * SinteticoAv2.DIA_MS))
    }
}
