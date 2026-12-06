# Capacidade 7 — padrão de encontros aprendido e predição em dados retidos (juliano)

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `juliano/observacoes_20261128_091200.csv`, `juliano/observacoes_20261128_142206.csv`, `juliano/observacoes_20261128_150841.csv`, `juliano/observacoes_20261128_164914.csv`.

Separação congelada em **corte.txt = 02/12/2026 00:00** (arquivo `corte.txt`, comitado antes de rodar esta avaliação): treino até 01/12/2026 23:59:59, retido a partir de 02/12/2026 00:00:00.

| | Treino | Retido |
|---|---|---|
| Observações (1 por minuto) | 4848 | 5431 |
| Válidas (rádio em busca contínua) | 4726 | 5220 |
| Frequência de contato | 28% | 2% |
| Período | 28/11/2026 09:13:00 a 01/12/2026 23:59:14 | 02/12/2026 00:00:14 a 05/12/2026 18:30:15 |

**Padrão recorrente descoberto** (lugares por agrupamento incremental, raio de 75 m; 14 lugar(es)):

| Lugar | Faixa | Dia | P(contato) | Observações |
|---|---|---|---|---|
| lugar 9 | 16–20 h | dia útil | 100% | 116 |
| lugar 10 | 16–20 h | dia útil | 100% | 13 |
| lugar 13 | 16–20 h | dia útil | 100% | 17 |
| lugar 1 | 12–16 h | fim de semana | 100% | 285 |
| lugar 1 | 08–12 h | fim de semana | 100% | 199 |
| lugar 1 | 20–24 h | fim de semana | 100% | 461 |
| em trânsito | 08–12 h | fim de semana | 63% | 24 |
| em trânsito | 20–24 h | fim de semana | 42% | 12 |
| em trânsito | 08–12 h | dia útil | 26% | 26 |
| lugar 2 | 08–12 h | fim de semana | 12% | 17 |

**Predição nos dados retidos** (prevê antes de ver cada observação; o modelo fica congelado):

| Métrica | Modelo aprendido | Linha de base (frequência do treino) |
|---|---|---|
| Brier (menor é melhor; 0,25 = moeda) | 0.1188 | 0.0861 |
| Acurácia com corte em 0,5 | 89% | 98% |

Ganho sobre a linha de base (Brier skill score): **-38%**.

**Memória constante:** o estado tem 434 valores do começo ao fim (tabela de tamanho fixo). Tamanho serializado ao fim de cada dia de treino:

| Dia | Observações até aqui | Valores no estado | Bytes serializados |
|---|---|---|---|
| 28/11/2026 | 528 | 434 | 2471 |
| 29/11/2026 | 1968 | 434 | 2522 |
| 30/11/2026 | 3408 | 434 | 2615 |
| 01/12/2026 | 4848 | 434 | 2905 |

![Previsão num dia retido](cap7_juliano.svg)
