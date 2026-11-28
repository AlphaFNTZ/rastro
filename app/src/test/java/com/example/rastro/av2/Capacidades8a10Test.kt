package com.example.rastro.av2

import com.example.rastro.av1.Janelas
import com.example.rastro.av1.Sintetico
import com.example.rastro.network.Mensagem
import com.example.rastro.sos.EstadoLocalizacao
import com.example.rastro.sos.LocalizacaoSos
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec
import kotlin.math.PI

class AgenteTest {
    private fun p(mov: Boolean? = false, bat: Int? = 80, pc: Double = 0.5, n: Long = 50, viz: Int = 0, idade: Double? = 1.0) =
        Percepcao(1_793_588_400_000L, mov, bat, 30.0, pc, n, viz, idade, PerfilRadio.NORMAL)

    private class MotorFixo(val saida: () -> String, override val nome: String = "falso") : Motor {
        var chamadas = 0
        override fun decidir(p: Percepcao): String { chamadas++; return saida() }
    }

    @Test fun `regras - as quatro saidas`() {
        val r = RuleEngine()
        assertEquals(PerfilRadio.INTENSO, r.chamada(p(mov = true)).perfil)
        assertEquals(PerfilRadio.INTENSO, r.chamada(p(pc = 0.8)).perfil)
        assertEquals(PerfilRadio.NORMAL, r.chamada(p(pc = 0.4)).perfil)
        assertEquals(PerfilRadio.NORMAL, r.chamada(p(pc = 0.9, viz = 2)).perfil)
        assertEquals(PerfilRadio.ECONOMICO, r.chamada(p(pc = 0.05)).perfil)
        assertEquals(PerfilRadio.ECONOMICO, r.chamada(p(mov = true, bat = 10)).perfil)
        assertEquals(Ferramenta.EVIDENCIA_INSUFICIENTE, r.chamada(p(mov = null, n = 2, idade = null)).ferramenta)
        // Toda saída das regras passa pelo mesmo validador que a saída do modelo.
        assertTrue(ValidadorSaida.validar(r.decidir(p())) is ValidadorSaida.Resultado.Valida)
    }

    @Test fun `validador - extrai o JSON cercado de texto e recusa o que foge do catalogo`() {
        val ok = ValidadorSaida.validar("Claro! Aqui está:\n```json\n{\"ferramenta\": \"definir_perfil_radio\", \"argumentos\": {\"perfil\": \"intenso\", \"motivo\": \"x\"}}\n```\nEspero ter ajudado.")
        assertEquals(PerfilRadio.INTENSO, (ok as ValidadorSaida.Resultado.Valida).chamada.perfil)
        assertTrue(ValidadorSaida.validar("{\"ferramenta\":\"manter_configuracao\"}") is ValidadorSaida.Resultado.Valida)
        listOf(null, "", "não sei", "{\"ferramenta\":\"apagar_tudo\",\"argumentos\":{}}", "{\"ferramenta\":\"definir_perfil_radio\",\"argumentos\":{\"perfil\":\"TURBO\"}}",
            "{\"ferramenta\":\"definir_perfil_radio\"}", "{\"ferramenta\": definir}", "{\"perfil\":\"NORMAL\"}", "{{{").forEach {
            assertTrue("deveria ser inválida: $it", ValidadorSaida.validar(it) is ValidadorSaida.Resultado.Invalida)
        }
    }

    @Test fun `agente - sem modelo decide pelas regras`() {
        val a = Agente()
        val d = a.ciclo(p(mov = true))
        assertEquals(OrigemDecisao.REGRAS, d.origem); assertEquals(PerfilRadio.INTENSO, d.perfil); assertEquals("regras", a.motorAtual)
        a.fechar()
    }

    @Test fun `agente - saida valida do modelo e aplicada, invalida recua e e contada`() {
        val a = Agente()
        var resposta = "{\"ferramenta\":\"definir_perfil_radio\",\"argumentos\":{\"perfil\":\"ECONOMICO\",\"motivo\":\"teste\"}}"
        a.trocarMotor(MotorFixo({ resposta }))
        assertEquals(OrigemDecisao.MODELO, a.ciclo(p(mov = true)).origem)
        assertEquals(PerfilRadio.ECONOMICO, a.ciclo(p(mov = true)).perfil)
        resposta = "Acho que o perfil intenso seria bom."
        val d = a.ciclo(p(mov = true))
        assertEquals(OrigemDecisao.RECUO_INVALIDA, d.origem)
        assertEquals(PerfilRadio.INTENSO, d.perfil) // o recuo aplica o que as regras decidem
        assertEquals(3L, a.estatistica.saidasModelo); assertEquals(1L, a.estatistica.saidasInvalidas)
        assertEquals(1.0 / 3, a.estatistica.taxaInvalida, 1e-12)
        a.fechar()
    }

    @Test fun `agente - orcamento de latencia estourado recua e a inferencia pendente bloqueia a seguinte`() {
        val a = Agente(orcamentoMs = 50)
        val trava = java.util.concurrent.CountDownLatch(1)
        a.trocarMotor(MotorFixo({ trava.await(); "{}" }))
        val d1 = a.ciclo(p())
        assertEquals(OrigemDecisao.RECUO_TEMPO, d1.origem)
        assertTrue(d1.latenciaMs >= 45.0 && d1.latenciaMs < 1000.0)
        // Um motor que não sabe cancelar segue ocupado: o ciclo seguinte recua na hora, sem enfileirar outra.
        val d2 = a.ciclo(p())
        assertEquals(OrigemDecisao.RECUO_OCUPADO, d2.origem); assertTrue(d2.latenciaMs < 40.0)
        trava.countDown()
        assertEquals(1L, a.estatistica.estourosDeTempo); assertEquals(1L, a.estatistica.ocupado)
        a.fechar()
    }

    @Test fun `agente - estouro de tempo cancela a inferencia e o ciclo seguinte volta a usar o modelo`() {
        // Como o modelo local no aparelho (28/11): a primeira geração não para; o cancelamento a encerra.
        val motor = object : Motor {
            override val nome = "cancelavel"
            val trava = java.util.concurrent.CountDownLatch(1)
            @Volatile var chamadas = 0
            @Volatile var cancelamentos = 0
            override fun decidir(p: Percepcao): String {
                chamadas++
                if (chamadas == 1) { trava.await(); throw IllegalStateException("geração cancelada") }
                return "{\"ferramenta\":\"manter_configuracao\",\"argumentos\":{\"motivo\":\"ok\"}}"
            }
            override fun cancelar() { cancelamentos++; trava.countDown() }
        }
        val a = Agente(orcamentoMs = 50)
        a.trocarMotor(motor)
        val d1 = a.ciclo(p())
        assertEquals(OrigemDecisao.RECUO_TEMPO, d1.origem)
        assertEquals(1, motor.cancelamentos)
        Thread.sleep(100) // a inferência cancelada termina
        val d2 = a.ciclo(p())
        assertEquals(OrigemDecisao.MODELO, d2.origem)
        assertEquals(0L, a.estatistica.ocupado); assertEquals(1L, a.estatistica.peloModelo)
        a.fechar()
    }

    @Test fun `instrucao - as respostas escritas no texto do modelo passam no validador e cobrem o catalogo`() {
        val linhas = Agente.instrucao().lines().filter { it.startsWith("{") }
        assertEquals(Agente.respostasValidas(), linhas)
        val chamadas = linhas.map { (ValidadorSaida.validar(it) as ValidadorSaida.Resultado.Valida).chamada }
        assertEquals(Ferramenta.entries.toSet(), chamadas.map { it.ferramenta }.toSet())
        assertEquals(PerfilRadio.entries.toSet(), chamadas.mapNotNull { it.perfil }.toSet())
        // O nome que o modelo inventou no aparelho continua recusado.
        assertTrue(ValidadorSaida.validar("{\"ferramenta\":\"define_perfil_radio\",\"argumentos\":{\"perfil\":\"ECONOMICO\"}}") is ValidadorSaida.Resultado.Invalida)
    }

    @Test fun `agente - excecao do motor nunca se propaga`() {
        val a = Agente()
        a.trocarMotor(MotorFixo({ throw IllegalStateException("modelo corrompido") }))
        val d = a.ciclo(p())
        assertEquals(OrigemDecisao.RECUO_EXCECAO, d.origem)
        assertTrue(d.motivoRecuo!!.contains("modelo corrompido"))
        a.fechar()
    }

    @Test fun `degradacao graciosa - modelo removido em execucao e o sistema segue`() {
        val a = Agente()
        val modelo = MotorFixo({ "{\"ferramenta\":\"manter_configuracao\",\"argumentos\":{}}" }, nome = "modelo-local")
        a.trocarMotor(modelo)
        repeat(5) { assertEquals(OrigemDecisao.MODELO, a.ciclo(p()).origem) }
        a.trocarMotor(null) // "desligar o modelo"
        repeat(5) { val d = a.ciclo(p(mov = true)); assertEquals(OrigemDecisao.REGRAS, d.origem); assertEquals(PerfilRadio.INTENSO, d.perfil) }
        assertEquals(5, modelo.chamadas); assertEquals(10L, a.estatistica.decisoes)
        a.fechar()
    }

    @Test fun `abstencao - adota o perfil seguro e e contada`() {
        val a = Agente(perfilSeguro = PerfilRadio.NORMAL)
        val d = a.ciclo(p(mov = null, n = 0, idade = null).copy(perfilAtual = PerfilRadio.INTENSO))
        assertTrue(d.abstencao); assertEquals(PerfilRadio.NORMAL, d.perfil); assertEquals(1L, a.estatistica.abstencoes)
        a.fechar()
    }

    @Test fun `csv de decisoes - ida e volta`() {
        val a = Agente()
        a.trocarMotor(MotorFixo({ "texto, com vírgula\ne quebra" }))
        val per = p()
        val d = a.ciclo(per)
        val lido = DecisaoCsv.ler(DecisaoCsv.CABECALHO + "\n" + DecisaoCsv.linha(d, per) + "\n").single()
        assertEquals(OrigemDecisao.RECUO_INVALIDA, lido.origem); assertEquals("texto, com vírgula\ne quebra", lido.bruto)
        a.fechar()
    }

    @Test fun `perfil - o limite escolhe o mais economico`() {
        assertEquals(PerfilRadio.NORMAL, PerfilRadio.INTENSO.limitadoA(PerfilRadio.NORMAL))
        assertEquals(PerfilRadio.ECONOMICO, PerfilRadio.ECONOMICO.limitadoA(PerfilRadio.INTENSO))
    }
}

class CofreTest {
    private fun chave() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun `cifra e decifra, e o IV muda a cada cifragem`() {
        val c = CofreAesGcm(chave())
        val claro = "1790000000000,-21.2266,-44.9789".toByteArray()
        val vistos = HashSet<String>()
        repeat(1000) {
            val x = c.cifrar(claro)
            assertTrue("IV repetido", vistos.add(x.copyOfRange(0, 12).joinToString("") { b -> "%02x".format(b) }))
            assertEquals(12 + claro.size + 16, x.size)
        }
        val a = c.cifrar(claro); val b = c.cifrar(claro)
        assertFalse(a.contentEquals(b))
        assertArrayEquals(claro, c.decifrar(a)); assertArrayEquals(claro, c.decifrar(b))
    }

    @Test fun `alteracao de um bit, contexto errado ou chave errada sao recusados`() {
        val c = CofreAesGcm(chave())
        val x = c.cifrar("posicao".toByteArray(), "gnss_1.csv".toByteArray())
        fun recusa(bloco: () -> Unit) { try { bloco(); fail("deveria recusar") } catch (e: CofreException) { } }
        recusa { c.decifrar(x.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }, "gnss_1.csv".toByteArray()) }
        recusa { c.decifrar(x.copyOf().also { it[14] = (it[14].toInt() xor 1).toByte() }, "gnss_1.csv".toByteArray()) }
        recusa { c.decifrar(x, "gnss_2.csv".toByteArray()) }
        recusa { CofreAesGcm(chave()).decifrar(x, "gnss_1.csv".toByteArray()) }
        recusa { c.decifrar(ByteArray(10)) }
        assertEquals("posicao", String(c.decifrar(x, "gnss_1.csv".toByteArray())))
    }

    @Test fun `registro cifrado linha a linha - nenhum dado em claro e ida e volta`() {
        val c = CofreAesGcm(SecretKeySpec(ByteArray(32) { it.toByte() }, "AES"))
        val nome = "gnss_20261116_101500.csv"
        val linhas = listOf("tempo,latitude,longitude", "1,-21.226600,-44.978900", "2,-21.226700,-44.978800")
        val arquivo = RegistroCifrado.MARCA + "\n" + linhas.joinToString("\n") { RegistroCifrado.cifrarLinha(c, it, nome) } + "\n"
        assertTrue(RegistroCifrado.cifrado(arquivo))
        assertFalse(arquivo.contains("21.2266")); assertFalse(arquivo.contains("latitude"))
        assertEquals(linhas.joinToString("\n") + "\n", RegistroCifrado.decifrar(c, arquivo, nome))
        // Gravação interrompida no meio da última linha: tolerada. No meio do arquivo: erro.
        assertEquals(linhas.take(2).joinToString("\n") + "\n", RegistroCifrado.decifrar(c, arquivo.trimEnd().dropLast(9) + "\n", nome))
        val corrompido = arquivo.lines().toMutableList().also { it[2] = it[2].reversed() }.joinToString("\n")
        try { RegistroCifrado.decifrar(c, corrompido, nome); fail("deveria recusar") } catch (e: CofreException) { }
        // Linha levada para outro arquivo não decifra.
        try { RegistroCifrado.decifrar(c, arquivo, "outro.csv", tolerarUltimaLinha = false); fail("deveria recusar") } catch (e: CofreException) { }
    }
}

class FrotaTest {
    private val a = UUID.randomUUID().toString(); private val b = UUID.randomUUID().toString(); private val c = UUID.randomUUID().toString()

    @Test fun `diferenca de relogio pelos quatro carimbos`() {
        // Remoto adiantado 5000 ms; ida 30 ms, processamento 4 ms, volta 30 ms.
        val m = SincroniaRelogio.medir(t0 = 1000, t1 = 6030, t2 = 6034, t3 = 1064)!!
        assertEquals(5000.0, m.diferencaMs, 1e-9); assertEquals(60.0, m.atrasoMs, 1e-9)
        assertEquals(5000L, SincroniaRelogio.estimarDiferencaMs(1000, 6030, 6034, 1064))
        // Caminho assimétrico (ida 10, volta 50): o erro é metade da assimetria, 20 ms, dentro de atraso/2.
        assertEquals(4980.0, SincroniaRelogio.medir(1000, 6010, 6014, 1064)!!.diferencaMs, 1e-9)
        assertNull(SincroniaRelogio.medir(1000, 6030, 6034, 900))
    }

    @Test fun `deriva por minimos quadrados`() {
        // 20 ppm = 20 µs/s = 1,2 ms por minuto.
        val t = LongArray(30) { it * 60_000L }
        val d = DoubleArray(30) { 100.0 + 20e-6 * t[it] + if (it % 2 == 0) 0.3 else -0.3 }
        val r = SincroniaRelogio.deriva(t, d)!!
        assertEquals(20.0, r.first, 0.5); assertEquals(0.3, r.third, 0.05)
        assertNull(SincroniaRelogio.deriva(LongArray(2) { it * 60_000L }, DoubleArray(2)))
    }

    @Test fun `quadro de relogio - ida e volta e rejeicao`() {
        val p = QuadroRelogio.Pedido(7, 1_793_588_400_123L)
        assertEquals(p, QuadroRelogio.decodificar(p.codificar()))
        val r = QuadroRelogio.Resposta(7, 1, 2, 3)
        assertEquals(r, QuadroRelogio.decodificar(r.codificar()))
        assertTrue(QuadroRelogio.reconhece(p.codificar()))
        assertFalse(QuadroRelogio.reconhece("3|abc".toByteArray()))
        assertNull(QuadroRelogio.decodificar("RLG1|X|1|2".toByteArray()))
        assertNull(QuadroRelogio.decodificar("RLG1|P|um|2".toByteArray()))
        // Um quadro de relógio nunca é confundido com uma mensagem da malha.
        assertTrue(runCatching { Mensagem.decodificar(p.codificar()) }.isFailure)
    }

    @Test fun `filtro do vizinho privilegia a medida de menor atraso`() {
        val v = RelogioVizinho()
        v.registrar(SincroniaRelogio.Medida(5200.0, 400.0))
        v.registrar(SincroniaRelogio.Medida(5003.0, 20.0))
        assertEquals(5003.0, v.diferencaMs, 1e-9)
        v.registrar(SincroniaRelogio.Medida(5300.0, 600.0))
        assertEquals(5003.0, v.diferencaMs, 40.0); assertEquals(3L, v.medidas)
    }

    private fun sos(origem: String, emitido: Long, lat: Double, lon: Double, prec: Double) =
        Mensagem.sos(origem, "Ana", emitido, LocalizacaoSos(lat, lon, prec, emitido), 1000, EstadoLocalizacao.RECENTE)

    @Test fun `a mesma mensagem por dois vizinhos vira um alerta com duas observacoes`() {
        val f = FusorSos()
        val m = sos(a, 10_000_000, -21.2266, -44.9789, 5.0)
        f.observar(FusorSos.observacao(m, b, 10_000_300, null))
        val alerta = f.observar(FusorSos.observacao(m, c, 10_000_900, null))
        assertEquals(1, f.alertas().size)
        assertEquals(2, alerta.observacoes); assertEquals(1, alerta.mensagens.size); assertEquals(setOf(b, c), alerta.vias)
        // A segunda cópia não conta como segunda medida de posição.
        assertEquals(5.0, alerta.precisaoM!!, 1e-9)
        assertEquals(10_000_300L, alerta.primeiroRecebimentoMs)
    }

    @Test fun `dois SOS da mesma origem na janela se fundem e a posicao e ponderada pela incerteza`() {
        val f = FusorSos(janelaMs = 120_000)
        f.observar(FusorSos.observacao(sos(a, 10_000_000, -21.0000, -45.0000, 5.0), b, 10_000_200, null))
        val al = f.observar(FusorSos.observacao(sos(a, 10_060_000, -21.0010, -45.0000, 10.0), b, 10_060_200, null))
        assertEquals(1, f.alertas().size); assertEquals(2, al.mensagens.size)
        // Pesos 1/25 e 1/100: a medida de 5 m pesa 4 vezes mais → 0,8 e 0,2.
        assertEquals(-21.0002, al.latitude!!, 1e-9)
        assertEquals(kotlin.math.sqrt(1.0 / (1.0 / 25 + 1.0 / 100)), al.precisaoM!!, 1e-9)
        // Outra origem, ou a mesma origem muito depois, é outro alerta.
        f.observar(FusorSos.observacao(sos(c, 10_060_000, -21.0, -45.0, 5.0), b, 10_060_300, null))
        f.observar(FusorSos.observacao(sos(a, 11_000_000, -21.0, -45.0, 5.0), b, 11_000_300, null))
        assertEquals(3, f.alertas().size)
    }

    @Test fun `a correcao do relogio decide se dois SOS sao o mesmo evento`() {
        // A origem tem o relógio 10 min adiantado. Sem correção, a emissão parece 10 min no futuro.
        val m = sos(a, 10_600_000, -21.0, -45.0, 5.0)
        val cru = FusorSos.observacao(m, b, 10_000_500, null)
        val corrigido = FusorSos.observacao(m, b, 10_000_500, 600_000.0)
        assertEquals(10_600_000L, cru.emitidoCorrigidoMs); assertEquals(10_000_000L, corrigido.emitidoCorrigidoMs)
        val f = FusorSos()
        val al = f.observar(corrigido)
        assertTrue(al.relogioCorrigido); assertEquals(10_000_000L, al.primeiraEmissaoMs)
        val linha = FusaoCsv.linha(corrigido, al)
        val lida = FusaoCsv.ler(FusaoCsv.CABECALHO + "\n" + linha).single()
        assertEquals(600_000.0, lida.diferencaRelogioMs!!, 1e-9); assertEquals(1, lida.alerta)
    }

    @Test fun `fusor - capacidade fixa`() {
        val f = FusorSos(capacidade = 4)
        repeat(20) { f.observar(FusorSos.observacao(sos(UUID.randomUUID().toString(), 10_000_000, -21.0, -45.0, 5.0), b, 10_000_000, null)) }
        assertEquals(4, f.alertas().size)
    }
}

class ControleTest {
    @Test fun `malha termica - recua ao aquecer e so volta depois da histerese`() {
        val c = ControleTermico(LimitesAparelho(temperaturaReduzC = 40.0, temperaturaPausaC = 45.0, histereseC = 2.0))
        assertEquals(NivelTermico.NORMAL, c.atualizar(39.9))
        assertEquals(NivelTermico.REDUZIDO, c.atualizar(40.0))
        assertEquals(NivelTermico.REDUZIDO, c.atualizar(38.5)) // ainda dentro da histerese
        assertEquals(NivelTermico.NORMAL, c.atualizar(38.0))
        assertEquals(NivelTermico.PAUSADO, c.atualizar(46.0))
        assertFalse(c.inferenciaPermitida(80))
        assertEquals(NivelTermico.REDUZIDO, c.atualizar(43.0))
        assertEquals(NivelTermico.REDUZIDO, c.atualizar(null)) // sem leitura, mantém
        assertEquals(4L, c.transicoes)
    }

    @Test fun `o perfil aplicado e o pedido limitado por temperatura e bateria`() {
        val c = ControleTermico()
        assertEquals(PerfilRadio.INTENSO, c.aplicar(PerfilRadio.INTENSO, 80))
        assertEquals(PerfilRadio.ECONOMICO, c.aplicar(PerfilRadio.INTENSO, 10))
        assertFalse(c.inferenciaPermitida(10))
        c.atualizar(41.0)
        assertEquals(PerfilRadio.NORMAL, c.aplicar(PerfilRadio.INTENSO, 80))
        assertEquals(PerfilRadio.ECONOMICO, c.aplicar(PerfilRadio.ECONOMICO, 80))
        // Limites configuráveis: baixar o limite para a demonstração faz a malha atuar em temperatura ambiente.
        c.limites = LimitesAparelho(temperaturaReduzC = 25.0, temperaturaPausaC = 28.0)
        assertEquals(NivelTermico.PAUSADO, c.atualizar(30.0))
    }

    @Test fun `registro de controle - ida e volta e potencia`() {
        val r = RegistroControle(1L, 33.5, 71, -350_000, 3900, NivelTermico.REDUZIDO, true, PerfilRadio.INTENSO, PerfilRadio.NORMAL, 5, 0.333, true, 20_480, 100, 200)
        assertEquals(r, ControleCsv.ler(ControleCsv.CABECALHO + "\n" + ControleCsv.linha(r)).single())
        assertEquals(1.365, r.potenciaW!!, 1e-9)
    }

    @Test fun `azimute, distancia e angulo da seta`() {
        assertEquals(0.0, Orientacao.azimute(-21.0, -45.0, -20.9, -45.0), 1e-9)
        assertEquals(PI / 2, Orientacao.azimute(0.0, -45.0, 0.0, -44.9), 1e-9)
        assertEquals(PI, Orientacao.azimute(-21.0, -45.0, -21.1, -45.0), 1e-9)
        assertEquals(111_195.0, Orientacao.distanciaM(-21.0, -45.0, -22.0, -45.0), 5.0)
        // Alvo a leste (90°), aparelho apontando para o norte magnético, declinação −22°: o norte verdadeiro
        // está 22° à direita do topo do aparelho, então o leste está a 112° no sentido horário.
        assertEquals(Math.toRadians(112.0), Orientacao.anguloSeta(PI / 2, 0.0, Math.toRadians(-22.0)), 1e-9)
        assertEquals(0.0, Orientacao.anguloSeta(PI / 2, PI / 2, 0.0), 1e-12)
        assertEquals(-PI / 2, Orientacao.normalizar(3 * PI / 2), 1e-12)
        assertEquals(PI, Orientacao.normalizar(-PI), 1e-12)
    }

    @Test fun `rumo e giro vertical a partir da matriz de rotacao`() {
        // Aparelho deitado, topo apontando para o leste: eixo y do aparelho = leste, eixo x = sul.
        val r = floatArrayOf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)
        assertEquals(PI / 2, Orientacao.rumoDaMatriz(r), 1e-6)
        assertEquals(0.3, Orientacao.giroVertical(r, 0.0, 0.0, 0.3), 1e-6)
        // Aparelho em pé (eixo y para cima): a vertical é o eixo y do aparelho.
        val emPe = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        assertEquals(0.5, Orientacao.giroVertical(emPe, 0.1, 0.5, 0.2), 1e-6)
    }

    @Test fun `posicao para o SOS - reconciliada, e o salto no ultimo fixo nao vai para o SOS`() {
        val fixos = Sintetico.caminhada(n = 30, semente = 4)
        val r = PosicaoParaSos.calcular(fixos)!!
        assertEquals(10, r.fixosUsados); assertEquals(0, r.eliminados)
        assertTrue(r.ajusteM < 15.0)
        assertEquals(fixos.last().tempoUtcMs, r.tempoUtcMs)
        // Salto de 80 m para o norte no penúltimo fixo: o detector o retira e a posição continua perto da verdade.
        val k = fixos.size - 2
        val comSalto = fixos.toMutableList().also { it[k] = it[k].copy(latitude = it[k].latitude + 80.0 / 111_195.0) }
        val s = PosicaoParaSos.calcular(comSalto)!!
        assertEquals(1, s.eliminados)
        assertTrue(Orientacao.distanciaM(s.latitude, s.longitude, r.latitude, r.longitude) < 3.0)
        // Sem janela contínua não há posição reconciliada: o SOS segue com o fixo bruto.
        assertNull(PosicaoParaSos.calcular(fixos.take(2)))
        assertNull(PosicaoParaSos.calcular(Sintetico.caminhada(n = 30, semente = 4, dtS = 5.0)))
    }
}

class ValidacaoTest {
    @Test fun `criterio do modelo agregar - eficiencia maior sem perder contatos`() {
        fun m(contatos: Double, energia: Double) = MetricasEnsaio("x", 100, contatos, energia, 0.0, 10.0, 5.0, 0.0, 0)
        val regras = m(0.80, 0.50)                                    // eficiência 1,6
        assertTrue(Validacao.modeloAgrega(regras, m(0.80, 0.45)))     // mesmos contatos com 10% menos energia
        assertFalse(Validacao.modeloAgrega(regras, m(0.82, 0.50)))    // eficiência só 2,5% maior
        assertFalse(Validacao.modeloAgrega(regras, m(0.60, 0.30)))    // eficiência 2,0, mas perde 20 pontos de contato
    }

    @Test fun `amdahl - formula, inversa e ajuste`() {
        assertEquals(1.0, Amdahl.speedup(0.9, 1), 1e-12)
        assertEquals(1.0 / (0.1 + 0.9 / 4), Amdahl.speedup(0.9, 4), 1e-12)
        assertEquals(0.9, Amdahl.fracao(Amdahl.speedup(0.9, 8), 8), 1e-12)
        val n = intArrayOf(1, 2, 4, 8)
        assertEquals(0.75, Amdahl.ajustar(n, DoubleArray(4) { Amdahl.speedup(0.75, n[it]) }), 1e-9)
        assertTrue(Amdahl.ajustar(intArrayOf(1), doubleArrayOf(1.0)).isNaN())
    }

    @Test fun `speedup - o resultado nao depende do numero de threads`() {
        val janelas = Janelas.disjuntas(Sintetico.caminhada(n = 400, semente = 9), 10)
        val s1 = EnsaioSpeedup.executar(janelas, 1).second
        val s4 = EnsaioSpeedup.executar(janelas, 4).second
        assertEquals(s1, s4, 1e-9 * s1)
        val medidas = EnsaioSpeedup.medir(janelas, listOf(1, 2), repeticoes = 5)
        assertEquals(listOf(1, 2), medidas.map { it.threads }); assertTrue(medidas.all { it.temposMs.size == 5 && it.mediaMs > 0 })
        val lido = SpeedupCsv.ler(SpeedupCsv.CABECALHO + "\n" + SpeedupCsv.linhas("teste", medidas).joinToString("\n"))
        assertEquals(medidas.map { it.threads }, lido.getValue("teste").map { it.threads })
        assertEquals(medidas[1].mediaMs, lido.getValue("teste")[1].mediaMs, 1e-3)
    }

    @Test fun `ensaio cego - regras gastam menos que busca continua sem perder os contatos da rotina`() {
        val todos = SinteticoAv2.rotina(dias = 14, semente = 21)
        val corte = SinteticoAv2.SEGUNDA_MS + 10 * SinteticoAv2.DIA_MS
        val aprendiz = Aprendiz()
        todos.filter { it.tempoUtcMs < corte }.forEach { aprendiz.observar(it) }
        val retido = todos.filter { it.tempoUtcMs >= corte }
        val agente = Agente()
        val m = EnsaioCego.executar(retido, aprendiz, agente)
        assertEquals(retido.size, m.decisoes); assertEquals("regras", m.motor)
        assertTrue("energia ${m.energiaRelativa}", m.energiaRelativa < 0.5)
        assertTrue("contatos ${m.contatosAproveitados}", m.contatosAproveitados > 0.5)
        assertTrue(m.eficiencia > 1.0) // busca contínua teria eficiência 1
        assertEquals(0.0, m.taxaAbstencao, 1e-12); assertEquals(0, m.recuos); assertTrue(m.taxaInvalida.isNaN())
        // Determinístico: repetir dá as mesmas métricas (a latência é medida, as outras não variam).
        val m2 = EnsaioCego.executar(retido, aprendiz, Agente())
        assertEquals(m.contatosAproveitados, m2.contatosAproveitados, 0.0); assertEquals(m.energiaRelativa, m2.energiaRelativa, 0.0)
        // Amostragem: no máximo 120 decisões, espalhadas pelo período.
        assertTrue(EnsaioCego.executar(retido, aprendiz, Agente(), maximo = 120).decisoes <= 120)
        val lido = EnsaioCegoCsv.ler(EnsaioCegoCsv.CABECALHO + "\n" + EnsaioCegoCsv.linha(m)).single()
        assertEquals(m.contatosAproveitados, lido.contatosAproveitados, 1e-4); assertTrue(lido.taxaInvalida.isNaN())
        agente.fechar()
    }

    @Test fun `ensaio cego - um modelo que so escreve texto e medido como invalido e o sistema segue`() {
        val retido = SinteticoAv2.rotina(dias = 1, semente = 3).take(150)
        val agente = Agente()
        agente.trocarMotor(object : Motor { override val nome = "tagarela"; override fun decidir(p: Percepcao) = "Depende do contexto." })
        val m = EnsaioCego.executar(retido, Aprendiz(), agente, maximo = 100)
        assertEquals(1.0, m.taxaInvalida, 1e-12); assertEquals(m.decisoes, m.recuos)
        agente.fechar()
    }
}
