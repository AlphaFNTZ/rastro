# Capacidade 10 — speedup com 5 repetições e Lei de Amdahl

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `andre/speedup_20261206_150545.csv`, `juliano/speedup_20261206_103238.csv`.

Carga: reconciliar e testar erro grosseiro em todas as janelas do registro GNSS do aparelho que tem mais janelas (uma caminhada a 1 s), repartidas entre n threads. A preparação da lista de trabalho e a soma final ficam fora das threads: são a fração serial.

| Aparelho | Threads | Tempo médio (ms) | Desvio (ms) | Speedup | Desvio do speedup | Fração paralelizável por esta configuração |
|---|---|---|---|---|---|---|
| andre (SM-S938B) | 1 | 201.1 | 19.5 | 1.00 | 0.14 | — |
| andre (SM-S938B) | 2 | 116.6 | 6.3 | 1.72 | 0.19 | 0.84 |
| andre (SM-S938B) | 4 | 72.0 | 5.8 | 2.79 | 0.35 | 0.86 |
| andre (SM-S938B) | ajuste | | | | | **f = 0.85** (mínimos quadrados em 1/S) |
| juliano (SM-S926B) | 1 | 275.9 | 7.7 | 1.00 | 0.04 | — |
| juliano (SM-S926B) | 2 | 176.0 | 8.7 | 1.57 | 0.09 | 0.72 |
| juliano (SM-S926B) | 4 | 112.1 | 7.2 | 2.46 | 0.17 | 0.79 |
| juliano (SM-S926B) | ajuste | | | | | **f = 0.77** (mínimos quadrados em 1/S) |

![Speedup](cap10_speedup.svg)
