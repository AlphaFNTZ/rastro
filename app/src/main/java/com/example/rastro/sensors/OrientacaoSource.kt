package com.example.rastro.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import com.example.rastro.av2.MedidorTarefa
import com.example.rastro.av2.Orientacao

/**
 * O resto da IMU (AV2): giroscópio e vetor de rotação. O vetor de rotação é a fusão que o próprio
 * Android faz de acelerômetro, giroscópio e magnetômetro e dá a atitude do aparelho; dele sai o rumo
 * magnético (para onde o topo do aparelho aponta), que o GNSS não informa. O giroscópio dá a taxa de
 * giro, que é projetada na vertical e integrada entre uma leitura e outra.
 *
 * Tudo roda na thread "rastro-orientacao". As saídas são lidas por outras threads por [ler].
 */
class OrientacaoSource(context: Context, private val medidor: MedidorTarefa? = null) : SensorEventListener {
    /**
     * @property rumoMagneticoRad rumo do topo do aparelho, a partir do norte magnético, sentido horário; NaN sem leitura.
     * @property giroTotalRad giro em torno da vertical integrado desde o início (positivo = horário). A diferença
     *   entre duas leituras é a variação de rumo medida pelo giroscópio entre elas.
     * @property tempoGiroNs carimbo (relógio do sensor, base elapsedRealtimeNanos) da última amostra integrada.
     * @property amostrasGiro amostras do giroscópio integradas desde a leitura anterior.
     * @property acuracia SensorManager.SENSOR_STATUS_* do vetor de rotação.
     */
    data class Leitura(val rumoMagneticoRad: Double, val giroTotalRad: Double, val tempoGiroNs: Long, val amostrasGiro: Int, val acuracia: Int)

    private val manager = context.getSystemService(SensorManager::class.java)
    private var thread: HandlerThread? = null
    private val lock = Any()
    private val matriz = FloatArray(9).also { it[0] = 1f; it[4] = 1f; it[8] = 1f }
    private var temMatriz = false
    private var rumo = Double.NaN
    private var giro = 0.0
    private var tempoGiroNs = 0L
    private var amostras = 0
    private var anteriorNs = 0L
    private var acuracia = SensorManager.SENSOR_STATUS_UNRELIABLE
    var temGiroscopio = false; private set
    var temVetorRotacao = false; private set

    fun iniciar(): Boolean {
        if (thread != null) return true
        val worker = HandlerThread("rastro-orientacao").apply { start() }
        thread = worker
        val h = Handler(worker.looper)
        temVetorRotacao = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { manager.registerListener(this, it, 100_000, h) } ?: false
        temGiroscopio = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { manager.registerListener(this, it, 20_000, h) } ?: false
        if (!temVetorRotacao && !temGiroscopio) { parar(); return false }
        return true
    }

    fun parar() {
        manager.unregisterListener(this)
        thread?.quitSafely()
        thread = null
        synchronized(lock) { anteriorNs = 0L; temMatriz = false; rumo = Double.NaN; giro = 0.0; tempoGiroNs = 0L; amostras = 0 }
    }

    /** Devolve o estado; zera só a contagem de amostras (o giro total é cumulativo). */
    fun ler(): Leitura = synchronized(lock) { Leitura(rumo, giro, tempoGiroNs, amostras, acuracia).also { amostras = 0 } }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            val r = FloatArray(9)
            SensorManager.getRotationMatrixFromVector(r, event.values)
            synchronized(lock) { System.arraycopy(r, 0, matriz, 0, 9); temMatriz = true; rumo = Orientacao.rumoDaMatriz(r); acuracia = event.accuracy }
        } else if (event.sensor.type == Sensor.TYPE_GYROSCOPE && event.values.size >= 3) {
            val t0 = System.nanoTime()
            synchronized(lock) {
                if (anteriorNs != 0L && event.timestamp > anteriorNs && temMatriz) {
                    val dt = (event.timestamp - anteriorNs) / 1e9
                    // Giro anti-horário visto de cima é positivo no giroscópio; rumo cresce no sentido horário: troca o sinal.
                    if (dt < 1.0) giro -= Orientacao.giroVertical(matriz, event.values[0].toDouble(), event.values[1].toDouble(), event.values[2].toDouble()) * dt
                    tempoGiroNs = event.timestamp
                    amostras++
                }
                anteriorNs = event.timestamp
            }
            medidor?.registrar(t0, System.nanoTime())
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
