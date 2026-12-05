package com.example.rastro.network

internal object PoliticaReconexao {
    const val PRAZO_MS = 12_000L

    fun atrasoInicial(local: String, remoto: String): Long = if (local < remoto) 0 else 3_000

    fun atrasoAposFalha(falhas: Int, local: String, remoto: String): Long =
        (1_000L shl (falhas - 1).coerceIn(0, 3)) + atrasoInicial(local, remoto)
}
