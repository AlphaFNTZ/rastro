# Capacidade 10 — ensaio cego nos dados retidos

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `juliano/ensaio_cego_20261206_100940.csv`.

## juliano — ensaio_cego_20261206_100940.csv

Ensaio cego nos dados retidos (juliano, corte em 02/12/2026 00:00:00). As quatro métricas são as mesmas para os dois motores:

| Motor | Decisões | Contatos aproveitados ↑ | Energia relativa do rádio ↓ | Taxa de abstenção | Latência p95 (ms) ↓ | Saída inválida | Recuos |
|---|---|---|---|---|---|---|---|
| regras | 120 | 16% | 25% | 0% | 0 | — | 0 |
| modelo:Gemma3-1B-IT_multi-prefill-seq_q4_ekv409 | 120 | 16% | 29% | 8% | 3664 | 68% | 81 |
| busca contínua (referência, sem agente) | — | 100% | 100% | — | — | — | — |

Reprodutibilidade: o mesmo ensaio do motor de regras refeito no computador (JVM), com os mesmos dados retidos, dá contatos 16%, energia 25% e abstenção 0% em 120 decisões (a latência é do computador e não se compara).

**O modelo agregou alguma coisa?** Eficiência (contatos aproveitados por unidade de energia): regras 0.64, modelo 0.54; contatos 16% × 16%; energia 25% × 29%; latência p95 0 ms × 3664 ms. Critério fixado em 19/11/2026, antes da coleta (D-37): o modelo agrega se a eficiência for ao menos 5% maior que a das regras SEM perder mais de 5 pontos percentuais de contatos aproveitados. **Por esse critério, nestes dados o modelo não agregou**, e custou a latência p95 de 3664 ms, contra menos de 1 ms das regras.

