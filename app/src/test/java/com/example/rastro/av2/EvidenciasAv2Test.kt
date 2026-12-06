package com.example.rastro.av2

import com.example.rastro.av1.Janelas
import com.example.rastro.av1.RegistroFixCsv
import com.example.rastro.av1.SaidaEvidencias
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Gera as evidências da AV2 a partir dos registros copiados dos celulares (ver docs/evidencias/dados/av2/LEIAME.md):
 *   docs/evidencias/dados/av2/corte.txt           data de corte treino/retido (dd/MM/aaaa HH:mm), comitada ANTES da avaliação
 *   docs/evidencias/dados/av2/<aparelho>/ os CSV que o aplicativo grava em Android/data/com.example.rastro/files/registros
 * Saída: Markdown e SVG em docs/evidencias/resultados/av2, mais indice.md dizendo o que ainda falta.
 * Nenhum número das tabelas é escrito à mão.
 */
class GeradorEvidenciasAv2(private val dados: File, private val saida: File) {
    private val indice = ArrayList<Pair<String, String>>()
    private val fusoBrt: TimeZone = TimeZone.getTimeZone("America/Sao_Paulo")

    private fun aparelhos(): List<File> = dados.listFiles { f -> f.isDirectory }?.sortedBy { it.name }.orEmpty()
    private fun arquivos(dir: File, prefixo: String, sufixo: String = ".csv"): List<File> =
        dir.listFiles { f -> f.isFile && f.name.startsWith(prefixo) && f.name.endsWith(sufixo) }?.sortedBy { it.name }.orEmpty()
    private fun gravar(nome: String, conteudo: String) {
        saida.mkdirs(); File(saida, nome).writeText(conteudo, Charsets.UTF_8)
    }
    private fun cabecalho(titulo: String, fontes: List<File>) = buildString {
        appendLine("# $titulo"); appendLine()
        appendLine("Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests \"*EvidenciasAv2Test*\"`) a partir de: " +
            fontes.joinToString(", ") { "`" + it.parentFile?.name + "/" + it.name + "`" } + ".")
        appendLine()
    }
    private fun registrar(item: String, estado: String) { indice.add(item to estado) }

    /** Carimbo AAAAMMDD_HHMMSS do nome do arquivo, em ms (BRT). */
    private fun carimbo(f: File): Long? = Regex("(\\d{8}_\\d{6})").find(f.name)?.value?.let {
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).apply { timeZone = fusoBrt }.parse(it)?.time
    }

    fun gerarTudo(): List<Pair<String, String>> {
        indice.clear()
        cap6(); cap7(); cap8(); cap9(); cap10(); controle(); rumo(); reconciliacaoNormal()
        gravar("indice.md", buildString {
            appendLine("# Evidências da AV2: o que já foi gerado"); appendLine()
            appendLine("| Evidência | Situação |"); appendLine("|---|---|")
            indice.forEach { (i, e) -> appendLine("| $i | $e |") }
        })
        return indice.toList()
    }

    /** Um arquivo por aparelho: o relatório põe um no corpo e os outros no apêndice. */
    private fun cap6() {
        var algum = false
        aparelhos().forEach { a ->
            val f = arquivos(a, "tarefas_"); if (f.isEmpty()) return@forEach
            // Só as janelas controladas de 60 s do painel ("Medir 60 s", sem carga e com carga). A tabela
            // "normal" cobre a sessão inteira, com a tela apagada e o aparelho suspendendo: com a grade de
            // liberação antiga, cada suspensão virava atraso (relatório, seção 7).
            val linhas = f.flatMap { TarefasCsv.ler(it.readText()) }.filter { it.carga != "normal" }
            if (linhas.isEmpty()) return@forEach
            algum = true
            gravar("cap6_tarefas_${a.name}.md", cabecalho("Capacidade 6 — tarefas, tempo de resposta e escalonabilidade (${a.name})", f) +
                AnalisesAv2.tarefas(linhas, a.name))
            registrar("Cap. 6 — tabela de tarefas (${a.name})", "cap6_tarefas_${a.name}.md")
        }
        if (!algum) registrar("Cap. 6 — tabela de tarefas", "pendente: tarefas_*.csv")
    }

    private fun corte(): Pair<Long, String>? {
        val f = File(dados, "corte.txt"); if (!f.isFile) return null
        val texto = f.readLines().firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim() ?: return null
        val ms = runCatching { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ROOT).apply { timeZone = fusoBrt }.parse(texto)!!.time }.getOrNull() ?: return null
        return ms to texto
    }

    private fun cap7() {
        val c = corte()
        var algum = false
        aparelhos().forEach { a ->
            val f = arquivos(a, "observacoes_"); if (f.isEmpty()) return@forEach
            if (c == null) return@forEach
            algum = true
            val r = AnalisesAv2.aprendizado(f.flatMap { ObservacaoCsv.ler(it.readText()) }, c.first, "corte.txt = ${c.second}")
            gravar("cap7_${a.name}.md", cabecalho("Capacidade 7 — padrão de encontros aprendido e predição em dados retidos (${a.name})", f) + r.markdown +
                "\n![Previsão num dia retido](cap7_${a.name}.svg)\n")
            gravar("cap7_${a.name}.svg", r.svg)
            registrar("Cap. 7 — aprendizado (${a.name})", "cap7_${a.name}.md")
        }
        if (!algum) registrar("Cap. 7 — aprendizado e predição", if (c == null) "pendente: corte.txt e observacoes_*.csv" else "pendente: observacoes_*.csv")
    }

    private fun cap8() {
        val md = StringBuilder(); val fontes = ArrayList<File>()
        aparelhos().forEach { a ->
            val vivo = arquivos(a, "decisoes_"); val cego = arquivos(a, "ensaio_cego_decisoes_")
            // Uma tabela por sessão ao vivo: uma sessão de antes de uma correção não se mistura com as de depois.
            val sessoes = vivo.map { it to AnalisesAv2.lerDecisoesMarcadas(it.readText()) }.filter { it.second.isNotEmpty() }
            if (sessoes.isEmpty() && cego.isEmpty()) return@forEach
            fontes += vivo + cego
            md.appendLine("## ${a.name}").appendLine()
            if (cego.isNotEmpty()) md.append(AnalisesAv2.agente(cego.flatMap { AnalisesAv2.lerDecisoesMarcadas(it.readText()) }, "ensaio cego, ${a.name}", comCatalogo = false)).appendLine()
            if (sessoes.isNotEmpty()) md.appendLine("### Operação ao vivo").appendLine()
            sessoes.forEach { (arq, linhas) ->
                val sessao = Regex("""(\d{4})(\d{2})(\d{2})_(\d{2})(\d{2})""").find(arq.name)?.destructured
                    ?.let { (ano, mes, dia, h, mi) -> "$dia/$mes/$ano $h:$mi" } ?: arq.name
                md.appendLine("#### Sessão de $sessao").appendLine()
                    .append(AnalisesAv2.agente(linhas, "ao vivo, ${a.name}, sessão de $sessao", comCatalogo = false)).appendLine()
            }
        }
        if (fontes.isEmpty()) { registrar("Cap. 8 — agente, saída inválida, recuo e abstenção", "pendente: decisoes_*.csv / ensaio_cego_decisoes_*.csv"); return }
        gravar("cap8_agente.md", cabecalho("Capacidade 8 — agente, catálogo, saída inválida, recuo e abstenção", fontes) + AnalisesAv2.catalogo() + md)
        registrar("Cap. 8 — agente, saída inválida, recuo e abstenção", "cap8_agente.md")
    }

    private fun cap9() {
        val md = StringBuilder(); val fontes = ArrayList<File>()
        aparelhos().forEach { a ->
            val rel = arquivos(a, "relogio_"); val fus = arquivos(a, "fusao_")
            val linhasRel = rel.flatMap { RelogioCsv.ler(it.readText()) }; val linhasFus = fus.flatMap { FusaoCsv.ler(it.readText()) }
            if (linhasRel.isEmpty() && linhasFus.isEmpty()) return@forEach
            fontes += rel + fus
            md.appendLine("## ${a.name}").appendLine()
            md.append(AnalisesAv2.relogio(linhasRel, a.name)).appendLine()
            md.append(AnalisesAv2.fusao(linhasFus, a.name)).appendLine()
        }
        if (fontes.isEmpty()) registrar("Cap. 9 — frota: deriva de relógio e SOS fundido", "pendente: relogio_*.csv e fusao_*.csv de 2 ou 3 aparelhos")
        else { gravar("cap9_frota.md", cabecalho("Capacidade 9 — frota: deriva de relógio e evento fundido", fontes) + md); registrar("Cap. 9 — frota: deriva de relógio e SOS fundido", "cap9_frota.md") }
        // Amostra cifrada: um .cif e o mesmo registro exportado (decifrado) na mesma pasta.
        val par = aparelhos().asSequence().flatMap { a -> arquivos(a, "", RegistroCifrado.EXTENSAO).asSequence() }
            .mapNotNull { cif -> File(cif.parentFile, cif.name.removeSuffix(RegistroCifrado.EXTENSAO)).takeIf { it.isFile }?.let { cif to it } }.firstOrNull()
        if (par == null) { registrar("Cap. 9 — registro cifrado e decifrado", "pendente: um *.csv.cif e o mesmo *.csv exportado"); return }
        val linhaCif = par.first.readLines().drop(2).firstOrNull { it.isNotBlank() } ?: return
        val linhaClara = par.second.readLines().drop(1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: return
        gravar("cap9_cifra.md", cabecalho("Capacidade 9 — amostra de registro cifrado e decifrado", listOf(par.first, par.second)) +
            AnalisesAv2.cifra(par.first.name, linhaCif, linhaClara))
        registrar("Cap. 9 — registro cifrado e decifrado", "cap9_cifra.md")
    }

    private fun cap10() {
        val md = StringBuilder(); val fontes = ArrayList<File>()
        aparelhos().forEach { a ->
            arquivos(a, "ensaio_cego_").filterNot { it.name.startsWith("ensaio_cego_decisoes_") }.forEach { f ->
                val texto = f.readText()
                val m = EnsaioCegoCsv.ler(texto); if (m.isEmpty()) return@forEach
                fontes += f
                val meta = texto.lineSequence().firstOrNull { it.startsWith("# corte_utc_ms=") }.orEmpty()
                val corte = Regex("corte_utc_ms=(\\d+)").find(meta)?.groupValues?.get(1)?.toLongOrNull()
                val maximo = Regex("maximo=(\\d+)").find(meta)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE
                // Refaz o motor de regras na JVM, com as observações exportadas do mesmo aparelho, para mostrar a reprodutibilidade.
                val obs = arquivos(a, "observacoes_").flatMap { ObservacaoCsv.ler(it.readText()) }.distinctBy { it.tempoUtcMs }.sortedBy { it.tempoUtcMs }
                val jvm = if (corte != null && obs.isNotEmpty()) {
                    val ap = Aprendiz(); obs.filter { it.tempoUtcMs < corte }.forEach { ap.observar(it) }
                    val ag = Agente(); val res = EnsaioCego.executar(obs.filter { it.tempoUtcMs >= corte }, ap, ag, maximo); ag.fechar(); res
                } else null
                md.appendLine("## ${a.name} — ${f.name}").appendLine()
                md.append(AnalisesAv2.ensaioCego(m, "${a.name}, corte em ${SaidaEvidencias.data(corte)}", jvm)).appendLine()
            }
        }
        if (fontes.isEmpty()) registrar("Cap. 10 — ensaio cego (4 métricas, 2 motores)", "pendente: ensaio_cego_*.csv")
        else { gravar("cap10_ensaio_cego.md", cabecalho("Capacidade 10 — ensaio cego nos dados retidos", fontes) + md); registrar("Cap. 10 — ensaio cego (4 métricas, 2 motores)", "cap10_ensaio_cego.md") }
        val sp = aparelhos().flatMap { arquivos(it, "speedup_") }
        if (sp.isEmpty()) { registrar("Cap. 10 — speedup e Amdahl", "pendente: speedup_*.csv"); return }
        val medidas = LinkedHashMap<String, List<MedidaSpeedup>>()
        sp.forEach { f -> SpeedupCsv.ler(f.readText()).forEach { (amb, l) -> medidas["${f.parentFile?.name} (${amb})"] = l } }
        val r = AnalisesAv2.speedup(medidas)
        gravar("cap10_speedup.md", cabecalho("Capacidade 10 — speedup com 5 repetições e Lei de Amdahl", sp) +
            "Carga: reconciliar e testar erro grosseiro em todas as janelas do registro GNSS do aparelho que tem mais janelas (uma caminhada a 1 s), repartidas entre n threads. " +
            "A preparação da lista de trabalho e a soma final ficam fora das threads: são a fração serial.\n\n" + r.markdown + "\n![Speedup](cap10_speedup.svg)\n")
        gravar("cap10_speedup.svg", r.svg)
        registrar("Cap. 10 — speedup e Amdahl", "cap10_speedup.md")
    }

    private fun controle() {
        var algum = false
        aparelhos().forEach { a ->
            val f = arquivos(a, "controle_"); if (f.isEmpty()) return@forEach
            algum = true
            // Cada sessão separada: a de 30 min de energia e a da demonstração térmica não se misturam.
            val partes = StringBuilder(); var svg = ""
            f.forEach { arq ->
                val r = AnalisesAv2.controle(ControleCsv.ler(arq.readText()), "${a.name}/${arq.name}")
                partes.appendLine("## Sessão ${arq.name}").appendLine()
                partes.appendLine("### Malha térmica").appendLine().append(r.termicaMd).appendLine()
                partes.appendLine("### Energia").appendLine().append(r.energiaMd).appendLine()
                partes.appendLine("### Memória").appendLine().appendLine(r.memoriaMd).appendLine()
                partes.appendLine("### Tráfego de rede").appendLine().appendLine(r.trafegoMd).appendLine()
                if (r.termicaSvg.isNotEmpty()) { val nome = "termica_${a.name}_${arq.name.removeSuffix(".csv")}.svg"; gravar(nome, r.termicaSvg); partes.appendLine("![Malha térmica]($nome)").appendLine(); svg = nome }
            }
            gravar("rnf_${a.name}.md", cabecalho("Requisitos não funcionais — térmica, energia, memória e tráfego (${a.name})", f) + partes)
            registrar("Malha térmica, energia, memória, tráfego (${a.name})", "rnf_${a.name}.md")
        }
        if (!algum) registrar("Malha térmica, energia, memória e tráfego", "pendente: controle_*.csv")
    }

    /**
     * Pergunta da Apresentação I: o resíduo normalizado da reconciliação contra a curva normal. Usa as caminhadas: a da AV1
     * (dados/movimento, já publicada) e os gnss_ exportados das pastas dos aparelhos (só caminhadas no campus, LEIAME).
     */
    private fun reconciliacaoNormal() {
        val arquivos = arquivos(File(dados.parentFile, "movimento"), "gnss_") + aparelhos().flatMap { arquivos(it, "gnss_") }
        val janelas = arquivos.flatMap { f ->
            runCatching { Janelas.disjuntas(RegistroFixCsv.ler(f.readText(), tolerarUltimaLinha = true), 10).filterNot { Janelas.retida(it) } }.getOrDefault(emptyList())
        }
        if (janelas.isEmpty()) { registrar("Reconciliação contra a curva normal (pergunta da Apresentação I)", "pendente: gnss_*.csv de uma caminhada"); return }
        val r = AnalisesAv2.normalReconciliacao(janelas, arquivos.joinToString(", ") { it.parentFile?.name + "/" + it.name })
        gravar("reconciliacao_normal.md", cabecalho("Reconciliação da AV1 contra a curva normal", arquivos) + r.markdown +
            "\n![Resíduo normalizado contra a normal](reconciliacao_normal.svg)\n")
        gravar("reconciliacao_normal.svg", r.svg)
        registrar("Reconciliação contra a curva normal (pergunta da Apresentação I)", "reconciliacao_normal.md")
    }

    private fun rumo() {
        var algum = false
        aparelhos().forEach { a ->
            val giros = arquivos(a, "giro_"); if (giros.isEmpty()) return@forEach
            val porArquivo = giros.associateWith { GiroCsv.ler(it.readText()) }
            val (arqCal, cal) = porArquivo.mapNotNull { (f, l) -> CalibracaoGiro.calibrar(l)?.let { f to it } }.maxByOrNull { it.second.amostras } ?: return@forEach
            val rc = AnalisesAv2.calibracaoGiro(cal, "${a.name}/${arqCal.name}")
            val md = StringBuilder(cabecalho("IMU — calibração do giroscópio e restrição de rumo (${a.name})", giros + arquivos(a, "gnss_")))
            md.appendLine("## Calibração estática").appendLine().appendLine(rc.markdown).appendLine().appendLine("![Calibração do giroscópio](imu_calibracao_${a.name}.svg)").appendLine()
            gravar("imu_calibracao_${a.name}.svg", rc.svg)
            // Cada caminhada com o giro da MESMA sessão (carimbos a até 10 s).
            arquivos(a, "gnss_").forEach { g ->
                val cg = carimbo(g) ?: return@forEach
                val par = porArquivo.keys.firstOrNull { k -> carimbo(k)?.let { kotlin.math.abs(it - cg) <= 10_000 } == true } ?: return@forEach
                val fixos = RegistroFixCsv.ler(g.readText(), tolerarUltimaLinha = true)
                if (Janelas.disjuntas(fixos, 10).isEmpty()) return@forEach
                val av = AvaliacaoRumo.avaliar(fixos, porArquivo.getValue(par), cal)
                if (av.janelas == 0) return@forEach
                md.appendLine("## Caminhada ${g.name}").appendLine().append(AnalisesAv2.rumo(av, "${a.name}/${g.name} com ${par.name}")).appendLine()
            }
            gravar("imu_rumo_${a.name}.md", md.toString())
            registrar("IMU — calibração e rumo (${a.name})", "imu_rumo_${a.name}.md")
            algum = true
        }
        if (!algum) registrar("IMU — calibração do giroscópio e restrição de rumo", "pendente: giro_*.csv parado + caminhada (gnss_ e giro_ da mesma sessão)")
    }
}

class EvidenciasAv2Test {
    private val raiz: File? =
        System.getProperty("rastro.evidencias")?.let { File(it) }
            ?: generateSequence(File(System.getProperty("user.dir") ?: ".").absoluteFile) { it.parentFile }
                .map { File(it, "docs/evidencias") }.firstOrNull { it.isDirectory }

    @Test fun `gerar evidencias da AV2 a partir dos registros coletados`() {
        val dados = raiz?.let { File(it, "dados/av2") }
        assumeTrue("sem docs/evidencias/dados/av2", dados?.isDirectory == true)
        GeradorEvidenciasAv2(dados!!, File(raiz, "resultados/av2")).gerarTudo().forEach { (i, e) -> println("$i: $e") }
    }
}

/** O gerador inteiro sobre dados SINTÉTICOS numa pasta temporária: garante que ele roda antes de existir coleta real. */
class GeradorEvidenciasAv2SinteticoTest {
    @Test fun `gerador produz todas as evidencias a partir de registros no formato do aplicativo`() {
        val tmp = kotlin.io.path.createTempDirectory("rastro-av2").toFile()
        try {
            val dados = File(tmp, "dados"); val ap = File(dados, "aparelho1").also { it.mkdirs() }
            File(dados, "corte.txt").writeText("# congelado antes da avaliação\n12/11/2026 00:00\n")
            val obs = SinteticoAv2.rotina(dias = 14, semente = 9)
            File(ap, "observacoes_20261102_000000.csv").writeText(ObservacaoCsv.CABECALHO + "\n" + obs.joinToString("\n") { ObservacaoCsv.linha(it) } + "\n")
            // Tarefas
            val p = Perfilador(); val m = p.tarefa("aquisicao-acelerometro", 20.0); var t = 1_000_000_000L
            repeat(100) { m.registrar(t, t + 200_000L); t += 20_000_000L }
            File(ap, "tarefas_20261116_100000.csv").writeText(TarefasCsv.CABECALHO + "\n" + p.resumo().joinToString("\n") { TarefasCsv.linha(1_795_000_000_000L, "sem_carga", it) } + "\n")
            // Decisões com um recuo e uma abstenção injetada
            val ag = Agente(); ag.trocarMotor(object : Motor { override val nome = "modelo:teste"; override fun decidir(p: Percepcao) = "talvez" })
            val per = Percepcao(1_795_000_000_000L, false, 80, 30.0, 0.5, 50, 0, 1.0, PerfilRadio.NORMAL)
            val d1 = ag.ciclo(per); ag.trocarMotor(null); val per2 = per.copy(emMovimento = null, amostrasPredicao = 0, idadeFixoS = null); val d2 = ag.ciclo(per2); ag.fechar()
            File(ap, "decisoes_20261116_100000.csv").writeText(DecisaoCsv.CABECALHO + "\n" + DecisaoCsv.linha(d1, per) + "\n# injetada: teste\n" + DecisaoCsv.linha(d2, per2) + "\n")
            // Ensaio cego e speedup
            val corte = SinteticoAv2.SEGUNDA_MS + 10 * SinteticoAv2.DIA_MS
            val ap2 = Aprendiz(); obs.filter { it.tempoUtcMs < corte }.forEach { ap2.observar(it) }
            val ag2 = Agente(); val mt = EnsaioCego.executar(obs.filter { it.tempoUtcMs >= corte }, ap2, ag2, 200); ag2.fechar()
            File(ap, "ensaio_cego_20261116_100000.csv").writeText("# corte_utc_ms=$corte treino=1 retido=1 maximo=200 aparelho=teste\n${EnsaioCegoCsv.CABECALHO}\n${EnsaioCegoCsv.linha(mt)}\n")
            File(ap, "speedup_20261116_100000.csv").writeText(SpeedupCsv.CABECALHO + "\n" +
                SpeedupCsv.linhas("teste", listOf(MedidaSpeedup(1, doubleArrayOf(100.0, 101.0, 99.0, 100.0, 100.0)), MedidaSpeedup(2, doubleArrayOf(55.0, 56.0, 54.0, 55.0, 55.0)))).joinToString("\n") + "\n")
            // Relógio, fusão, controle
            File(ap, "relogio_20261116_100000.csv").writeText(RelogioCsv.CABECALHO + "\n" + (0 until 10).joinToString("\n") {
                RelogioCsv.linha(1_795_000_000_000L + it * 30_000L, "abcdef12", SincroniaRelogio.Medida(500.0 + it * 0.6, 40.0)) } + "\n")
            File(ap, "fusao_20261116_100000.csv").writeText(FusaoCsv.CABECALHO + "\n1795000000500,aaaa1111,bbbb2222,cccc3333,1795000600000,600000.0,1795000000000,1,1,1,1\n" +
                "1795000000900,aaaa1111,bbbb2222,dddd4444,1795000600000,600000.0,1795000000000,1,2,1,2\n")
            File(ap, "controle_20261116_100000.csv").writeText(ControleCsv.CABECALHO + "\n" + (0 until 30).joinToString("\n") {
                ControleCsv.linha(RegistroControle(1_795_000_000_000L + it * 10_000L, 33.0 + it * 0.3, 80 - it / 10, -400_000, 3900,
                    if (it < 20) NivelTermico.NORMAL else NivelTermico.REDUZIDO, false, PerfilRadio.INTENSO, if (it < 20) PerfilRadio.INTENSO else PerfilRadio.NORMAL,
                    if (it < 20) 1 else 5, if (it < 20) 1.0 else 0.333, true, 20_000L + it, 0L, 0L)) } + "\n")
            // Cifra: um .cif e o exportado
            val cofre = CofreAesGcm(javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())
            val nome = "observacoes_20261102_000000.csv"
            File(ap, "$nome.cif").writeText(RegistroCifrado.MARCA + "\n" + listOf(ObservacaoCsv.CABECALHO, ObservacaoCsv.linha(obs[0])).joinToString("\n") { RegistroCifrado.cifrarLinha(cofre, it, nome) } + "\n")
            val saida = File(tmp, "resultados")
            val indice = GeradorEvidenciasAv2(dados, saida).gerarTudo()
            val gerados = indice.filterNot { it.second.startsWith("pendente") }.map { it.second }
            listOf("cap6_tarefas_aparelho1.md", "cap7_aparelho1.md", "cap8_agente.md", "cap9_frota.md", "cap9_cifra.md", "cap10_ensaio_cego.md", "cap10_speedup.md", "rnf_aparelho1.md")
                .forEach { assertTrue("faltou $it em $indice", it in gerados && File(saida, it).length() > 100) }
            assertTrue(File(saida, "cap7_aparelho1.svg").readText().startsWith("<svg"))
            assertTrue(File(saida, "cap8_agente.md").readText().contains("RECUO_INVALIDA"))
            assertTrue(File(saida, "cap9_frota.md").readText().contains("viraram 1 alerta"))
            assertTrue(File(saida, "indice.md").readText().contains("pendente: giro_"))
        } finally { if (System.getProperty("rastro.manter") == null) tmp.deleteRecursively() else println("mantido em $tmp") }
    }
}
