package com.example.rastro

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.rastro.network.IdentidadeNo
import com.example.rastro.network.PosicaoVizinho
import com.example.rastro.service.EstadoRastro
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import java.util.UUID
import androidx.test.platform.app.InstrumentationRegistry
import com.example.rastro.network.PreferenciasPosicaoMalha
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PosicaoMalhaDeviceTest {
    @Test fun mapaAtualizaERemoveMarcadorSemApagarCamadasAtuais() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var mapa: MapLibreMap? = null
            val renderizar = MainActivity::class.java.getDeclaredMethod("renderizar", EstadoRastro::class.java)
                .apply { isAccessible = true }
            scenario.onActivity { activity ->
                val host = activity.findViewById<android.widget.FrameLayout>(R.id.map_host)
                (host.getChildAt(0) as MapView).getMapAsync {
                    mapa = it
                    it.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(
                        org.maplibre.android.geometry.LatLng(-21.0, -45.0), 13.0))
                }
            }
            val vizinho = PosicaoVizinho(IdentidadeNo(UUID.randomUUID().toString(), "Aparelho teste"),
                -21.0, -45.0, 10.0, 0, SystemClock.elapsedRealtime())
            fun verificar(ponto: PosicaoVizinho?, anterior: PosicaoVizinho = vizinho) {
                val ate = SystemClock.elapsedRealtime() + 15_000
                var confirmado = false
                var diagnostico = "Estilo indisponível"
                while (!confirmado && SystemClock.elapsedRealtime() < ate) {
                    scenario.onActivity { activity ->
                        renderizar.invoke(activity, EstadoRastro(posicoesVizinhos = listOfNotNull(ponto)))
                        val estilo = mapa?.style ?: return@onActivity
                        val mapaAtual = requireNotNull(mapa)
                        val alvo = ponto ?: anterior
                        val tela = mapaAtual.projection.toScreenLocation(
                            org.maplibre.android.geometry.LatLng(alvo.latitude, alvo.longitude))
                        val pontos = mapaAtual.queryRenderedFeatures(tela, "rastro-vizinho-marcador")
                        diagnostico = "Marcadores no ponto: ${pontos.size}, estilo: ${estilo.uri}"
                        confirmado = if (ponto == null) pontos.isEmpty() else
                            pontos.singleOrNull()?.getStringProperty("no") == ponto.identidade.id
                        if (confirmado) {
                            assertNotNull(estilo.getLayer("local-marcador"))
                            assertNotNull(estilo.getLayer("sos-marcador"))
                        }
                    }
                    if (!confirmado) SystemClock.sleep(100)
                }
                assertTrue("O mapa deve refletir a posição ou remoção. $diagnostico", confirmado)
            }
            verificar(vizinho)
            val movido = vizinho.copy(latitude = -21.008, recebidaEmMs = SystemClock.elapsedRealtime())
            verificar(movido)
            verificar(null, movido)
        }
    }

    @Test fun preferenciaPadraoEEscolhaPersistemNoAndroid() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val prefs = context.getSharedPreferences("rastro-posicao-malha", 0)
        prefs.edit().clear().commit()
        try {
            assertTrue(PreferenciasPosicaoMalha(context).compartilhar)
            assertFalse(PreferenciasPosicaoMalha(context).avisoVisto)
            assertTrue(PreferenciasPosicaoMalha(context).compartilharPorIntermediarios)
            assertFalse(PreferenciasPosicaoMalha(context).avisoIntermediariosVisto)
            PreferenciasPosicaoMalha(context).confirmarIntermediarios()
            assertTrue(PreferenciasPosicaoMalha(context).avisoIntermediariosVisto)
            PreferenciasPosicaoMalha(context).compartilharPorIntermediarios = false
            assertFalse(PreferenciasPosicaoMalha(context).compartilharPorIntermediarios)
            PreferenciasPosicaoMalha(context).aceitarAviso(false)
            assertFalse(PreferenciasPosicaoMalha(context).compartilhar)
            assertTrue(PreferenciasPosicaoMalha(context).avisoVisto)
            PreferenciasPosicaoMalha(context).compartilhar = true
            assertTrue(PreferenciasPosicaoMalha(context).compartilhar)
        } finally {
            prefs.edit().clear().commit()
        }
    }
}
