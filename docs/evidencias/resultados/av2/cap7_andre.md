# Capacidade 7 — padrão de encontros aprendido e predição em dados retidos (andre)

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `andre/observacoes_20261128_232855.csv`, `andre/observacoes_20261128_234313.csv`.

Separação congelada em **corte.txt = 02/12/2026 00:00** (arquivo `corte.txt`, comitado antes de rodar esta avaliação): treino até 01/12/2026 23:59:59, retido a partir de 02/12/2026 00:00:00.

| | Treino | Retido |
|---|---|---|
| Observações (1 por minuto) | 4345 | 5754 |
| Válidas (rádio em busca contínua) | 4345 | 5754 |
| Frequência de contato | 4% | 1% |
| Período | 28/11/2026 23:29:55 a 01/12/2026 23:59:14 | 02/12/2026 00:00:14 a 05/12/2026 23:53:14 |

**Padrão recorrente descoberto** (lugares por agrupamento incremental, raio de 75 m; 16 lugar(es)):

| Lugar | Faixa | Dia | P(contato) | Observações |
|---|---|---|---|---|
| lugar 3 | 16–20 h | dia útil | 100% | 13 |
| lugar 15 | 16–20 h | dia útil | 81% | 55 |
| em trânsito | 12–16 h | dia útil | 5% | 19 |
| em trânsito | 16–20 h | dia útil | 5% | 186 |
| lugar 1 | 00–04 h | dia útil | 0% | 480 |
| lugar 1 | 00–04 h | fim de semana | 0% | 239 |
| lugar 1 | 04–08 h | dia útil | 0% | 415 |
| lugar 1 | 04–08 h | fim de semana | 0% | 240 |
| lugar 1 | 08–12 h | dia útil | 0% | 248 |
| lugar 1 | 08–12 h | fim de semana | 0% | 239 |

**Predição nos dados retidos** (prevê antes de ver cada observação; o modelo fica congelado):

| Métrica | Modelo aprendido | Linha de base (frequência do treino) |
|---|---|---|
| Brier (menor é melhor; 0,25 = moeda) | 0.0118 | 0.0128 |
| Acurácia com corte em 0,5 | 99% | 99% |

Ganho sobre a linha de base (Brier skill score): **7%**.

**Memória constante:** o estado tem 434 valores do começo ao fim (tabela de tamanho fixo). Tamanho serializado ao fim de cada dia de treino:

| Dia | Observações até aqui | Valores no estado | Bytes serializados |
|---|---|---|---|
| 28/11/2026 | 25 | 434 | 2428 |
| 29/11/2026 | 1465 | 434 | 2486 |
| 30/11/2026 | 2905 | 434 | 2895 |
| 01/12/2026 | 4345 | 434 | 2963 |

![Previsão num dia retido](cap7_andre.svg)
