# Capacidade 9 — frota: deriva de relógio e evento fundido

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `andre/relogio_20261128_234313.csv`, `juliano/relogio_20261128_164914.csv`, `juliano-lm-x120/relogio_20261128_230230.csv`, `samsung-sm-a256e/fusao_20261206_131639.csv`.

## andre

Diferença de relógio medida por troca de quatro carimbos a cada 30 s (andre). Diferença > 0: o vizinho está adiantado.

| Vizinho | Medidas | Período | Diferença mediana (ms) | Atraso de ida e volta mediano (ms) | Incerteza (atraso/2, ms) | Deriva (ppm) | Desvio do ajuste (ms) |
|---|---|---|---|---|---|---|---|
| b4c27c32 | 455 | 01/12/2026 15:58:24 a 15:41:54 | -59.5 | 33.0 | 16.5 | 0.4 | 72.9 |

Sem SOS recebidos.

## juliano

Diferença de relógio medida por troca de quatro carimbos a cada 30 s (juliano). Diferença > 0: o vizinho está adiantado.

| Vizinho | Medidas | Período | Diferença mediana (ms) | Atraso de ida e volta mediano (ms) | Incerteza (atraso/2, ms) | Deriva (ppm) | Desvio do ajuste (ms) |
|---|---|---|---|---|---|---|---|
| 11879377 | 2325 | 28/11/2026 23:01:25 a 13:14:55 | -2343.5 | 217.0 | 108.5 | 2.1 | 248.1 |
| 5090eeef | 455 | 01/12/2026 15:58:24 a 15:41:55 | 62.0 | 29.0 | 14.5 | -0.1 | 88.8 |
| d66de118 | 68 | 04/12/2026 21:12:25 a 21:48:25 | 651.5 | 255.0 | 127.5 | 14.9 | 199.3 |

Sem SOS recebidos.

## juliano-lm-x120

Diferença de relógio medida por troca de quatro carimbos a cada 30 s (juliano-lm-x120). Diferença > 0: o vizinho está adiantado.

| Vizinho | Medidas | Período | Diferença mediana (ms) | Atraso de ida e volta mediano (ms) | Incerteza (atraso/2, ms) | Deriva (ppm) | Desvio do ajuste (ms) |
|---|---|---|---|---|---|---|---|
| b4c27c32 | 2322 | 28/11/2026 23:02:41 a 13:14:40 | 2386.0 | 255.0 | 127.5 | -0.9 | 353.6 |

Sem SOS recebidos.

## samsung-sm-a256e

Sem trocas de relógio registradas.

**Antes da fusão:** cada chegada de SOS a este nó (samsung-sm-a256e).

| Recebido (BRT) | SOS | Origem | Via | Emitido (relógio da origem) | Diferença de relógio (ms) | Emitido corrigido | Alerta |
|---|---|---|---|---|---|---|---|
| 06/12/2026 13:17:40 | adfc6497 | b4c27c32 | b4c27c32 | 06/12/2026 13:17:40 | 157 | 06/12/2026 13:17:40 | 1 |
| 06/12/2026 13:17:40 | adfc6497 | b4c27c32 | f2aa3f2c | 06/12/2026 13:17:40 | 157 | 06/12/2026 13:17:40 | 1 |

**Depois da fusão:** 2 chegada(s) viraram 1 alerta(s).

| Alerta | Chegadas | SOS distintos | Vias |
|---|---|---|---|
| 1 | 2 | 1 | 2 |

