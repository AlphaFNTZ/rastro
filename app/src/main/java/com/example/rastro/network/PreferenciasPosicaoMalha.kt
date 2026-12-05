package com.example.rastro.network

import android.content.Context

internal class PreferenciasPosicaoMalha(context: Context) {
    private val prefs = context.getSharedPreferences("rastro-posicao-malha", Context.MODE_PRIVATE)
    var compartilhar: Boolean
        get() = prefs.getBoolean("compartilhar", true)
        set(valor) { prefs.edit().putBoolean("compartilhar", valor).apply() }

    var compartilharPorIntermediarios: Boolean
        get() = prefs.getBoolean("compartilhar-intermediarios", true)
        set(valor) { prefs.edit().putBoolean("compartilhar-intermediarios", valor).apply() }

    val avisoIntermediariosVisto: Boolean get() = prefs.getBoolean("aviso-intermediarios-visto", false)

    fun confirmarIntermediarios() {
        prefs.edit().putBoolean("aviso-intermediarios-visto", true)
            .putBoolean("compartilhar-intermediarios", true).apply()
    }

    val avisoVisto: Boolean get() = prefs.getBoolean("aviso-visto-v1", false)

    fun observar(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)

    fun pararObservar(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    fun aceitarAviso(compartilhar: Boolean) {
        prefs.edit().putBoolean("aviso-visto-v1", true).putBoolean("compartilhar", compartilhar).apply()
    }
}
