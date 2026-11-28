package com.example.rastro.av2

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import com.example.rastro.TelaRastroActivity
import com.example.rastro.service.EstadoRastro
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Painel da AV2: o que a demonstração final precisa mostrar na tela, na ordem do roteiro (10.4).
 *  1. agente decidindo, com o JSON da chamada; desligar o modelo em execução e seguir pelas regras; abstenção;
 *  2. lugares descobertos e a previsão de contato (camada 2);
 *  3. malha térmica e limites de proteção do aparelho;
 *  4. frota: diferença de relógio por vizinho e SOS fundidos em alerta único;
 *  5. registro cifrado e decifrado;
 *  6. tabela de tarefas (capacidade 6), speedup e ensaio cego (capacidade 10).
 * Toda a lógica está no [Av2Runtime] dentro do serviço; esta tela só lê o retrato e dispara ações.
 * Abre por Configurações → Diagnóstico → "Abrir painel AV2".
 */
class PainelAv2Activity : TelaRastroActivity() {
    private val tick = Handler(Looper.getMainLooper())
    private val atualizar = object : Runnable { override fun run() { mostrar(); tick.postDelayed(this, 1000) } }
    private lateinit var tAgente: TextView
    private lateinit var tAprendizado: TextView
    private lateinit var tTermico: TextView
    private lateinit var tFrota: TextView
    private lateinit var tCifra: TextView
    private lateinit var tTarefas: TextView
    private lateinit var tEnsaio: TextView
    private lateinit var tSensores: TextView
    private lateinit var swAgente: SwitchCompat
    private lateinit var swModelo: SwitchCompat
    private lateinit var swCifrar: SwitchCompat
    private lateinit var swColeta: SwitchCompat
    private lateinit var cReduz: EditText
    private lateinit var cPausa: EditText
    private lateinit var cBateria: EditText
    private lateinit var cNucleos: EditText
    private lateinit var cCorte: EditText
    private lateinit var cMaximo: EditText
    private var ignorar = false
    private var limitesMostrados = false
    private val rt: Av2Runtime? get() = servico?.av2

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val raiz = ScrollView(this).apply { id = View.generateViewId() }
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20), px(16), px(20), px(32)) }
        raiz.addView(c)
        fun titulo(t: String) = TextView(this).apply { text = t; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setPadding(0, px(18), 0, px(6)) }
        fun texto() = TextView(this).apply { textSize = 12.5f; typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        fun rotulo(t: String) = TextView(this).apply { text = t; textSize = 13f; setPadding(0, px(6), 0, 0) }
        fun campo(v: String, tipo: Int) = EditText(this).apply { setText(v); inputType = tipo; setSingleLine(true) }
        fun botao(t: String, acao: () -> Unit) = Button(this).apply { text = t; setAllCaps(false); setOnClickListener { acao() } }
        fun chave(t: String, acao: (Boolean) -> Unit) = SwitchCompat(this).apply {
            text = t; textSize = 14f; setPadding(0, px(6), 0, px(6)); setOnCheckedChangeListener { _, v -> if (!ignorar) acao(v) }
        }
        val numero = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        c.addView(TextView(this).apply { text = "Painel AV2 — aprende, decide, protege, cifra e coopera"; textSize = 20f; setTypeface(typeface, Typeface.BOLD) })
        c.addView(botao("Voltar") { finish() })

        c.addView(titulo("1. Agente (camada 3, capacidade 8)"))
        swAgente = chave("Agente controla o rádio e o GNSS") { v -> rt?.agenteAtivo = v }
        c.addView(swAgente)
        swModelo = chave("Modelo de linguagem ligado (desligar em execução)") { v -> rt?.modeloLigado = v }
        c.addView(swModelo)
        tAgente = texto(); c.addView(tAgente)
        c.addView(botao("Decidir agora") { rt?.decidirAgora(semEvidencia = false); mostrar() })
        c.addView(botao("Injetar percepção sem evidência (abstenção)") { rt?.decidirAgora(semEvidencia = true); mostrar() })

        c.addView(titulo("2. Aprendizado online (camada 2, capacidade 7)"))
        tAprendizado = texto(); c.addView(tAprendizado)
        swColeta = chave("Modo coleta: GNSS a cada 30 s, rádio contínuo, CPU acordada") { v -> rt?.modoColeta = v }
        c.addView(swColeta)
        c.addView(botao("Esquecer o que foi aprendido") {
            MaterialAlertDialogBuilder(this).setTitle("Esquecer o aprendizado?")
                .setMessage("Apaga os lugares e a tabela de encontros deste aparelho. Os registros de observações continuam na pasta.")
                .setPositiveButton("Esquecer") { _, _ -> rt?.esquecerAprendizado() }.setNegativeButton("Cancelar", null).show()
        })

        c.addView(titulo("3. Malha térmica e proteção do aparelho"))
        tTermico = texto(); c.addView(tTermico)
        c.addView(rotulo("Recuar a taxa a partir de (°C)")); cReduz = campo("", numero); c.addView(cReduz)
        c.addView(rotulo("Pausar a inferência a partir de (°C)")); cPausa = campo("", numero); c.addView(cPausa)
        c.addView(rotulo("Bateria mínima para inferência (%)")); cBateria = campo("", InputType.TYPE_CLASS_NUMBER); c.addView(cBateria)
        c.addView(rotulo("Núcleos máximos para ensaios")); cNucleos = campo("", InputType.TYPE_CLASS_NUMBER); c.addView(cNucleos)
        c.addView(botao("Aplicar limites") { aplicarLimites() })
        c.addView(botao("Demonstração: limite 1 °C abaixo da temperatura atual") { demonstrarTermica() })
        c.addView(botao("Restaurar limites padrão") { rt?.limites = LimitesAparelho(); limitesMostrados = false; mostrar() })

        c.addView(titulo("4. Frota: relógios e SOS fundidos (capacidade 9)"))
        tFrota = texto(); c.addView(tFrota)

        c.addView(titulo("5. Cifra em repouso (capacidade 9)"))
        swCifrar = chave("Cifrar registros com posição (AES-256-GCM, chave no Keystore)") { v -> rt?.cifrar = v }
        c.addView(swCifrar)
        tCifra = texto(); c.addView(tCifra)
        c.addView(botao("Exportar registros decifrados para análise") { exportar() })
        c.addView(botao("Apagar exportados") { val n = servico?.let { ArquivosAv2.apagarExportados(it) } ?: 0; aviso("$n arquivo(s) apagado(s)") })

        c.addView(titulo("6. Tarefas e escalonabilidade (capacidade 6)"))
        tTarefas = texto(); c.addView(tTarefas)
        c.addView(botao("Medir 60 s sem carga") { ensaiar { r, p -> r.ensaioTarefas(60, 0, p) } })
        c.addView(botao("Medir 60 s com carga concorrente") { ensaiar { r, p -> r.ensaioTarefas(60, r.limites.nucleosMaximos, p) } })

        c.addView(titulo("7. Speedup e ensaio cego (capacidade 10)"))
        c.addView(botao("Speedup: 1, 2, 4 e 8 threads, 5 repetições") { ensaiar { r, p -> r.ensaioSpeedup(p) } })
        c.addView(rotulo("Corte treino/retido (dd/MM/aaaa HH:mm): observações a partir daqui são retidas"))
        cCorte = campo(SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ROOT).format(Date(System.currentTimeMillis() - 2 * 86_400_000L)), InputType.TYPE_CLASS_DATETIME)
        c.addView(cCorte)
        c.addView(rotulo("Máximo de decisões por motor")); cMaximo = campo("120", InputType.TYPE_CLASS_NUMBER); c.addView(cMaximo)
        c.addView(botao("Ensaio cego: regras × modelo nos mesmos dados retidos") { ensaioCego() })
        tEnsaio = texto(); c.addView(tEnsaio)

        c.addView(titulo("8. Sensores inerciais (IMU completa)"))
        tSensores = texto(); c.addView(tSensores)
        c.addView(botao("Abrir seta até o último SOS") { startActivity(Intent(this, SetaSosActivity::class.java)) })

        setContentView(raiz)
        aplicarInsets(raiz.id)
    }

    override fun onResume() { super.onResume(); tick.post(atualizar) }
    override fun onPause() { tick.removeCallbacks(atualizar); super.onPause() }
    override fun renderizar(estado: EstadoRastro) { if (::tAgente.isInitialized) mostrar() }

    private fun aviso(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun ensaiar(bloco: (Av2Runtime, (String) -> Unit) -> String) {
        val r = rt ?: run { aviso("Ative o Rastro primeiro"); return }
        tEnsaio.text = "Executando…"
        r.ensaiar({ p -> bloco(r, p) }, { p -> if (!isDestroyed) tEnsaio.text = p }, { t -> if (!isDestroyed) tEnsaio.text = t })
    }

    private fun ensaioCego() {
        val corte = runCatching { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ROOT).parse(cCorte.text.toString().trim())!!.time }.getOrNull()
            ?: run { aviso("Data de corte inválida"); return }
        val maximo = cMaximo.text.toString().trim().toIntOrNull()?.coerceIn(10, 2000) ?: 120
        ensaiar { r, p -> r.ensaioCego(corte, maximo, p) }
    }

    private fun aplicarLimites() {
        val r = rt ?: return
        fun n(e: EditText) = e.text.toString().replace(',', '.').trim().toDoubleOrNull()
        val atual = r.limites
        val novo = runCatching {
            LimitesAparelho(n(cReduz) ?: atual.temperaturaReduzC, n(cPausa) ?: atual.temperaturaPausaC, atual.histereseC,
                n(cBateria)?.toInt() ?: atual.bateriaMinimaPct, n(cNucleos)?.toInt() ?: atual.nucleosMaximos)
        }.getOrElse { aviso("Limites inválidos: a pausa precisa ser maior que o recuo, bateria entre 0 e 100, núcleos ≥ 1"); return }
        r.limites = novo
        aviso("Limites aplicados")
    }

    /** Põe o limite de recuo 1 °C abaixo da temperatura atual: a malha atua em segundos, sem esquentar o aparelho. */
    private fun demonstrarTermica() {
        val r = rt ?: return
        val t = r.estado.temperaturaC ?: run { aviso("Sem leitura de temperatura ainda"); return }
        r.limites = r.limites.copy(temperaturaReduzC = t - 1.0, temperaturaPausaC = t + 3.0)
        limitesMostrados = false
        aviso(String.format(Locale.ROOT, "Recuo em %.1f °C e pausa em %.1f °C: aguarde o próximo ciclo de controle (até 10 s)", t - 1.0, t + 3.0))
    }

    private fun exportar() {
        MaterialAlertDialogBuilder(this).setTitle("Exportar em claro?")
            .setMessage("Os registros cifrados serão decifrados para a pasta registros/exportados, para copiar ao computador. " +
                "Eles contêm posições: copie, confira e toque em \"Apagar exportados\" em seguida.")
            .setPositiveButton("Exportar") { _, _ ->
                val ctx = servico ?: run { aviso("Ative o Rastro primeiro"); return@setPositiveButton }
                ensaiar { _, _ -> val (ok, falhas) = ArquivosAv2.exportar(ctx); "$ok arquivo(s) exportado(s) para ${ArquivosAv2.pastaExportados(ctx).path}; $falhas falha(s)." }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun mostrar() {
        val r = rt
        if (r == null) { tAgente.text = "Serviço não conectado: ative o Rastro na tela principal."; return }
        val e = r.estado
        ignorar = true
        swAgente.isChecked = e.agenteAtivo; swModelo.isChecked = r.modeloLigado; swCifrar.isChecked = r.cifrar; swColeta.isChecked = e.modoColeta
        ignorar = false
        if (!limitesMostrados) {
            cReduz.setText(f1(e.limites.temperaturaReduzC)); cPausa.setText(f1(e.limites.temperaturaPausaC))
            cBateria.setText(e.limites.bateriaMinimaPct.toString()); cNucleos.setText(e.limites.nucleosMaximos.toString())
            limitesMostrados = true
        }
        val hora = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
        tAgente.text = buildString {
            if (!e.ativo) appendLine("Rastro parado: as tarefas da AV2 começam com o serviço.")
            appendLine("Motor em uso: ${e.motor}")
            appendLine("Modelo: ${e.modelo}")
            appendLine("Perfil pedido ${e.perfilPedido} · aplicado ${e.perfilAplicado} (busca ${pct(e.perfilAplicado.fracaoBusca)}, GNSS a cada ${e.periodoGnssS} s)")
            val dd = e.ultimaDecisao
            if (dd != null) {
                appendLine("Última decisão ${hora.format(Date(dd.tempoUtcMs))}: ${dd.origem} · ${dd.motor} · ${f0(dd.latenciaMs)} ms")
                appendLine("Chamada: ${dd.chamada.json()}")
                dd.motivoRecuo?.let { appendLine("Recuo: $it") }
                dd.bruto?.let { appendLine("Saída do motor: ${it.replace('\n', ' ').take(200)}") }
            } else appendLine("Nenhuma decisão ainda (ciclo de 30 s com o agente ligado).")
            e.ultimaPercepcao?.let { appendLine("Percepção: ${it.json()}") }
            val s = e.estatistica
            append("Decisões ${s.decisoes} · pelo modelo ${s.peloModelo} · inválidas ${s.saidasInvalidas}/${s.saidasModelo}")
            if (!s.taxaInvalida.isNaN()) append(" (${pct(s.taxaInvalida)})")
            append(" · estouros ${s.estourosDeTempo} · ocupado ${s.ocupado} · abstenções ${s.abstencoes}")
        }
        tAprendizado.text = buildString {
            appendLine("Observações nesta sessão: ${e.observacoes} (uma por minuto) · lugares descobertos: ${e.lugares}")
            e.previsao?.let { appendLine("Previsão para o contexto atual: contato ${pct(it.p)} (${it.amostras} obs., nível ${listOf("lugar+horário", "horário", "global")[it.nivel]})") }
            appendLine("Movimento: ${when (e.emMovimento) { true -> "em movimento"; false -> "parado"; else -> "desconhecido" }}")
            if (e.padrao.isEmpty()) append("Padrão: ainda sem células com 5 observações.")
            else { appendLine("Padrão recorrente (maior probabilidade de contato primeiro):"); append(e.padrao.joinToString("\n") { "  $it" }) }
        }
        tTermico.text = buildString {
            appendLine("Temperatura da bateria: ${e.temperaturaC?.let { f1(it) + " °C" } ?: "?"} · nível ${e.nivelTermico} (teto ${e.nivelTermico.teto}, inferência ${if (e.nivelTermico.inferenciaPermitida) "permitida" else "pausada"})")
            appendLine("Limites: recua em ${f1(e.limites.temperaturaReduzC)} °C, pausa em ${f1(e.limites.temperaturaPausaC)} °C, histerese ${f1(e.limites.histereseC)} °C, bateria mínima ${e.limites.bateriaMinimaPct}%")
            append("Bateria ${e.bateriaPct?.let { "$it%" } ?: "?"} · potência ${e.potenciaW?.let { String.format(Locale.ROOT, "%.2f W", it) } ?: "?"} · memória Java ${e.heapKib} KiB")
        }
        tFrota.text = buildString {
            appendLine("Diferença de relógio (vizinho − este aparelho):")
            if (e.relogios.isEmpty()) appendLine("  nenhuma medida ainda (precisa de vizinho conectado; uma troca a cada 30 s)")
            e.relogios.forEach { appendLine("  $it") }
            appendLine("SOS recebidos: ${e.observacoesSos} chegada(s) → ${e.alertas.size} alerta(s)")
            e.alertas.takeLast(4).forEach { a ->
                appendLine("  alerta ${a.numero}: ${a.nomeOrigem ?: a.origem.take(8)} · ${a.observacoes} chegada(s) · ${a.mensagens.size} SOS · ${a.vias.size} via(s)" +
                    (a.precisaoM?.let { String.format(Locale.ROOT, " · posição fundida ±%.0f m", it) } ?: "") + if (a.relogioCorrigido) " · relógio corrigido" else "")
            }
        }
        tCifra.text = buildString {
            appendLine("Gravando observações cifradas: ${if (e.cifrando) "sim" else "não"}")
            if (e.amostraCifrada.isNotEmpty()) {
                appendLine("Última linha no disco (Base64 de IV ‖ texto cifrado ‖ etiqueta):")
                appendLine("  ${e.amostraCifrada.take(96)}…")
                appendLine("A mesma linha decifrada (posição no plano anônimo do aparelho):")
                append("  ${e.amostraClara}")
            } else append("Sem amostra ainda: a primeira observação sai 60 s depois de ativar o Rastro.")
            e.erro?.let { append("\nAviso: $it") }
        }
        tTarefas.text = if (e.tarefas.isEmpty()) "Sem medidas ainda." else r.textoTarefas(e.tarefas)
        tSensores.text = buildString {
            appendLine(e.sensores)
            append("Rumo magnético do aparelho: ${if (e.rumoMagneticoRad.isNaN()) "?" else f0((Math.toDegrees(e.rumoMagneticoRad) + 360) % 360) + "°"}")
        }
    }

    private fun f0(v: Double) = String.format(Locale.ROOT, "%.0f", v)
    private fun f1(v: Double) = String.format(Locale.ROOT, "%.1f", v)
    private fun pct(v: Double) = String.format(Locale.ROOT, "%.0f%%", v * 100)
}
