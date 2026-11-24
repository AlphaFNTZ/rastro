package com.example.rastro.av2

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.util.AttributeSet
import android.view.Surface
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Rumo do aparelho para a seta até o SOS, a partir do vetor de rotação (acelerômetro + giroscópio +
 * magnetômetro fundidos pelo Android). Registra o sensor só enquanto a tela está visível.
 *
 * O rumo é suavizado no círculo (média de seno e cosseno), para não saltar ao passar por 0°/360°.
 * Já devolve o rumo da BORDA SUPERIOR DA TELA: soma a rotação da tela (paisagem = +90°).
 */
class Bussola(private val activity: Activity, private val aoMudar: (rumoMagneticoRad: Double, incertezaRad: Double?) -> Unit) : SensorEventListener {
    private val manager = activity.getSystemService(SensorManager::class.java)
    private val matriz = FloatArray(9)
    private var s = 0.0; private var c = 0.0; private var iniciado = false
    var disponivel = false; private set

    fun iniciar() {
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        disponivel = sensor != null && manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        iniciado = false
    }

    fun parar() { manager?.unregisterListener(this) }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matriz, event.values)
        val rumoAparelho = Orientacao.rumoDaMatriz(matriz)
        val rumo = rumoAparelho + Math.toRadians(rotacaoTelaGraus().toDouble())
        if (!iniciado) { s = sin(rumo); c = cos(rumo); iniciado = true }
        else { s += 0.25 * (sin(rumo) - s); c += 0.25 * (cos(rumo) - c) }
        // values[4]: incerteza estimada do rumo, em radianos, quando o aparelho informa (−1 = desconhecida).
        val incerteza = if (event.values.size > 4 && event.values[4] >= 0f) event.values[4].toDouble() else null
        aoMudar(atan2(s, c), incerteza)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @Suppress("DEPRECATION")
    private fun rotacaoTelaGraus(): Int {
        val r = if (Build.VERSION.SDK_INT >= 30) activity.display?.rotation ?: Surface.ROTATION_0 else activity.windowManager.defaultDisplay.rotation
        return when (r) { Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }
    }

    companion object {
        /** Declinação magnética no local e na data (rad, leste positivo): rumo verdadeiro = magnético + declinação. */
        fun declinacaoRad(lat: Double, lon: Double, tempoUtcMs: Long): Double =
            Math.toRadians(GeomagneticField(lat.toFloat(), lon.toFloat(), 0f, tempoUtcMs).declination.toDouble())
    }
}

/** Seta desenhada a partir do centro; ângulo 0 aponta para o topo da tela, crescendo no sentido horário. */
class SetaView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var anguloRad: Double = Double.NaN
        set(v) { field = v; contentDescription = if (v.isNaN()) "Direção indisponível" else "Direção do SOS: ${Math.round(Math.toDegrees(v))} graus"; invalidate() }
    var cor: Int = Color.rgb(198, 40, 40)
        set(v) { field = v; tinta.color = v; invalidate() }
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cor; style = Paint.Style.FILL }
    private val contorno = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GRAY; style = Paint.Style.STROKE; strokeWidth = 3f }
    private val caminho = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f; val cy = height / 2f; val r = min(width, height) / 2f * 0.9f
        canvas.drawCircle(cx, cy, r, contorno)
        if (anguloRad.isNaN()) {
            canvas.drawLine(cx - r * 0.4f, cy, cx + r * 0.4f, cy, contorno)
            return
        }
        canvas.save()
        canvas.rotate(Math.toDegrees(anguloRad).toFloat(), cx, cy)
        caminho.reset()
        caminho.moveTo(cx, cy - r * 0.85f)
        caminho.lineTo(cx + r * 0.42f, cy + r * 0.15f)
        caminho.lineTo(cx + r * 0.14f, cy + r * 0.10f)
        caminho.lineTo(cx + r * 0.14f, cy + r * 0.70f)
        caminho.lineTo(cx - r * 0.14f, cy + r * 0.70f)
        caminho.lineTo(cx - r * 0.14f, cy + r * 0.10f)
        caminho.lineTo(cx - r * 0.42f, cy + r * 0.15f)
        caminho.close()
        canvas.drawPath(caminho, tinta)
        canvas.restore()
    }
}

/** Texto e ângulo da seta para um SOS, a partir da posição local, da posição do SOS e do rumo do aparelho. */
object CalculoSeta {
    data class Resultado(val anguloRad: Double, val distanciaM: Double, val azimuteRad: Double, val declinacaoRad: Double)

    fun calcular(latLocal: Double, lonLocal: Double, latSos: Double, lonSos: Double, rumoMagneticoRad: Double, tempoUtcMs: Long): Resultado {
        val azimute = Orientacao.azimute(latLocal, lonLocal, latSos, lonSos)
        val declinacao = Bussola.declinacaoRad(latLocal, lonLocal, tempoUtcMs)
        return Resultado(Orientacao.anguloSeta(azimute, rumoMagneticoRad, declinacao), Orientacao.distanciaM(latLocal, lonLocal, latSos, lonSos), azimute, declinacao)
    }

    fun distanciaTexto(m: Double): String = when {
        m < 1000 -> "${Math.round(m)} m"
        else -> String.format(java.util.Locale.forLanguageTag("pt-BR"), "%.1f km", m / 1000)
    }
}
