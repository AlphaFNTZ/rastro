package com.example.rastro.av2

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File

/**
 * Motor com modelo de linguagem executado NO APARELHO (LiteRT-LM, arquivo .litertlm, processador).
 * É uma peça atrás da interface [Motor]: o agente não sabe que existe um modelo aqui, e funciona sem ele.
 *
 * Cada decisão abre uma conversa nova: o modelo não aprende com as decisões anteriores (o artefato é
 * congelado); o que ele sabe do nó vem inteiro no prompt, e o prompt inteiro é reprocessado a cada
 * chamada (prefill), que é a parte serial do custo de inferência. Amostragem gulosa (topK = 1): a
 * mesma percepção dá a mesma resposta, o que torna o ensaio cego reprodutível.
 *
 * A resposta tem no máximo [MAX_TOKENS_RESPOSTA] tokens, e [cancelar] interrompe a geração: no
 * aparelho, em 28/11, um modelo que não parava de escrever ocupou o processador por minutos, e todos
 * os ciclos seguintes recuaram para as regras ("ocupado").
 *
 * O arquivo do modelo nunca é versionado: fica em Android/data/com.example.rastro/files/modelo ou em
 * /data/local/tmp/edgenode. [carregar] pode levar vários segundos e roda fora da thread principal.
 */
class MotorLocalLiteRt private constructor(private val engine: Engine, arquivo: File) : Motor {
    override val nome: String = "modelo:" + arquivo.name.removeSuffix(".litertlm").take(40)

    private val trava = Any()
    private var conversaAtual: Conversation? = null

    override fun decidir(p: Percepcao): String {
        val config = ConversationConfig(
            systemInstruction = Contents.of(Agente.instrucao()),
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 1.0),
            maxOutputToken = MAX_TOKENS_RESPOSTA
        )
        val conversa = engine.createConversation(config)
        synchronized(trava) { conversaAtual = conversa }
        try {
            return conversa.sendMessage(Agente.pergunta(p)).toString()
        } finally {
            synchronized(trava) {
                conversaAtual = null
                runCatching { conversa.close() }
            }
        }
    }

    /** Chamado pelo agente quando o orçamento estoura: interrompe a geração em vez de deixá-la ocupar o processador. */
    override fun cancelar() {
        synchronized(trava) { conversaAtual?.let { runCatching { it.cancelProcess() } } }
    }

    override fun fechar() { runCatching { engine.close() } }

    companion object {
        /** Uma resposta válida tem cerca de 50 tokens; 128 dá folga e impede que o modelo escreva até o limite do arquivo. */
        const val MAX_TOKENS_RESPOSTA = 128

        /** @throws Exception se o arquivo não carregar (formato, memória, arquitetura sem suporte). */
        fun carregar(arquivo: File, pastaCache: File): MotorLocalLiteRt {
            val engine = Engine(EngineConfig(modelPath = arquivo.absolutePath, backend = Backend.CPU(), cacheDir = pastaCache.path))
            engine.initialize()
            return MotorLocalLiteRt(engine, arquivo)
        }
    }
}
