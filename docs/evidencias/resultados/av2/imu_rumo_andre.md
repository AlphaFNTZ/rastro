# IMU — calibração do giroscópio e restrição de rumo (andre)

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `andre/giro_20261206_143739.csv`.

## Calibração estática

Calibração estática do giroscópio (andre/giro_20261206_143739.csv): 684 incrementos de ~1 s com o aparelho parado. Viés -2.8 °/h (-1.38e-05 rad/s), retirado antes da reconciliação; σ₁ₛ = 0.0040° por √s. Num intervalo de Δt segundos o giro integrado tem σ = σ₁ₛ·√Δt. A figura compara o histograma com a normal de mesmo desvio: é a hipótese de ruído branco que a covariância usa.

![Calibração do giroscópio](imu_calibracao_andre.svg)

