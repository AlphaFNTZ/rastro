# Capacidade 6 — tarefas, tempo de resposta e escalonabilidade (juliano)

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `juliano/tarefas_20261206_102422.csv`.

**Carga: sem_carga** (medido em 06/12/2026 10:25:32, juliano)

| Tarefa | T (ms) | D (ms) | Ativações | C média ± dp (ms) | C p99 (ms) | C máx (ms) | Jitter dp (ms) | Jitter máx (ms) | R máx medido (ms) | Prazos perdidos |
|---|---|---|---|---|---|---|---|---|---|---|
| aquisicao-acelerometro | 20 | 20 | 7506 | 0.036 ± 0.051 | 0.168 | 2.244 | 7.94 | 34.88 | 2.24 | 0 |
| aquisicao-giroscopio | 20 | 20 | 3002 | 0.029 ± 0.055 | 0.093 | 2.173 | 0.97 | 27.28 | 2.17 | 0 |
| consumidor-imu | 1000 | 1000 | 60 | 1.931 ± 0.524 | 3.054 | 3.054 | 0.17 | 0.45 | 3.52 | 0 |
| registro-1hz | 1000 | 1000 | 60 | 5.286 ± 1.622 | 7.745 | 7.745 | 0.28 | 0.90 | 8.17 | 0 |
| fixo-gnss | 1000 | 1000 | 3 | 21.125 ± 1.956 | 23.310 | 23.310 | 10284.21 | 21270.15 | 23.31 | 0 |
| presenca-malha | 5000 | 5000 | 12 | 8.631 ± 1.249 | 10.819 | 10.819 | 1.30 | 10.83 | 10.82 | 0 |
| controle-termico | 10000 | 10000 | 6 | 14.119 ± 6.591 | 21.589 | 21.589 | 0.48 | 0.85 | 22.09 | 0 |
| agente | 30000 | 30000 | 2 | 0.070 ± 0.047 | 0.104 | 0.104 | 0.00 | 0.28 | 1.11 | 0 |
| relogio-frota | 30000 | 30000 | 2 | 0.034 ± 0.021 | 0.049 | 0.049 | 0.00 | 0.24 | 1.08 | 0 |
| aprendizado | 60000 | 60000 | 1 | 36.458 ± 0.000 | 36.458 | 36.458 | 0.00 | 0.00 | 37.66 | 0 |

Tempo de resposta calculado por prioridade fixa (Rate Monotonic, período menor = prioridade maior), num processador, com o C **máximo** medido. Tarefas que dividem uma thread não se interrompem: controle térmico, agente, relógio da frota e aprendizado ("rastro-av2"); fixo GNSS e presença (thread principal). Cada uma pode esperar a de menor prioridade da mesma thread que já começou (bloqueio B).

| Prioridade | Tarefa | C máx (ms) | B (ms) | T = D (ms) | R calculado (ms) | R ≤ D? |
|---|---|---|---|---|---|---|
| 1 | aquisicao-acelerometro | 2.244 | 0.000 | 20 | 2.244 | sim |
| 2 | aquisicao-giroscopio | 2.173 | 0.000 | 20 | 4.417 | sim |
| 3 | consumidor-imu | 3.054 | 0.000 | 1000 | 7.470 | sim |
| 4 | fixo-gnss | 23.310 | 10.819 | 1000 | 50.432 | sim |
| 5 | registro-1hz | 7.745 | 0.000 | 1000 | 47.358 | sim |
| 6 | presenca-malha | 10.819 | 0.000 | 5000 | 58.177 | sim |
| 7 | controle-termico | 21.589 | 36.458 | 10000 | 133.891 | sim |
| 8 | agente | 0.104 | 36.458 | 30000 | 133.995 | sim |
| 9 | relogio-frota | 0.049 | 36.458 | 30000 | 134.044 | sim |
| 10 | aprendizado | 36.458 | 0.000 | 60000 | 134.044 | sim |

Utilização U = Σ Cᵢ/Tᵢ = 0.2599; limite de Liu e Layland para 10 tarefas: 0.718. **Conclusão: o conjunto é escalonável** pela análise de tempo de resposta. Prazos perdidos medidos: 0.

**Carga: carga_4_threads** (medido em 06/12/2026 10:29:37, juliano)

| Tarefa | T (ms) | D (ms) | Ativações | C média ± dp (ms) | C p99 (ms) | C máx (ms) | Jitter dp (ms) | Jitter máx (ms) | R máx medido (ms) | Prazos perdidos |
|---|---|---|---|---|---|---|---|---|---|---|
| aquisicao-acelerometro | 20 | 20 | 7482 | 0.027 ± 0.092 | 0.142 | 3.484 | 8.01 | 36.59 | 3.48 | 0 |
| aquisicao-giroscopio | 20 | 20 | 2993 | 0.015 ± 0.060 | 0.070 | 2.015 | 1.53 | 40.40 | 2.02 | 0 |
| consumidor-imu | 1000 | 1000 | 60 | 0.512 ± 0.321 | 1.802 | 1.802 | 1.07 | 4.02 | 4.62 | 0 |
| registro-1hz | 1000 | 1000 | 60 | 1.913 ± 0.782 | 4.652 | 4.652 | 0.86 | 3.29 | 5.99 | 0 |
| fixo-gnss | 1000 | 1000 | 4 | 36.045 ± 6.418 | 41.711 | 41.711 | 15623.96 | 28003.17 | 41.71 | 0 |
| presenca-malha | 5000 | 5000 | 12 | 11.350 ± 2.400 | 16.195 | 16.195 | 2.42 | 17.15 | 16.20 | 0 |
| controle-termico | 10000 | 10000 | 6 | 6.743 ± 1.658 | 9.251 | 9.251 | 0.44 | 0.53 | 9.89 | 0 |
| agente | 30000 | 30000 | 2 | 0.049 ± 0.050 | 0.084 | 0.084 | 0.00 | 0.19 | 1.46 | 0 |
| relogio-frota | 30000 | 30000 | 2 | 0.010 ± 0.001 | 0.010 | 0.010 | 0.00 | 0.19 | 0.96 | 0 |
| aprendizado | 60000 | 60000 | 1 | 13.580 ± 0.000 | 13.580 | 13.580 | 0.00 | 0.00 | 14.43 | 0 |

Tempo de resposta calculado por prioridade fixa (Rate Monotonic, período menor = prioridade maior), num processador, com o C **máximo** medido. Tarefas que dividem uma thread não se interrompem: controle térmico, agente, relógio da frota e aprendizado ("rastro-av2"); fixo GNSS e presença (thread principal). Cada uma pode esperar a de menor prioridade da mesma thread que já começou (bloqueio B).

| Prioridade | Tarefa | C máx (ms) | B (ms) | T = D (ms) | R calculado (ms) | R ≤ D? |
|---|---|---|---|---|---|---|
| 1 | aquisicao-acelerometro | 3.484 | 0.000 | 20 | 3.484 | sim |
| 2 | aquisicao-giroscopio | 2.015 | 0.000 | 20 | 5.500 | sim |
| 3 | consumidor-imu | 1.802 | 0.000 | 1000 | 7.301 | sim |
| 4 | fixo-gnss | 41.711 | 16.195 | 1000 | 87.206 | sim |
| 5 | registro-1hz | 4.652 | 0.000 | 1000 | 70.163 | sim |
| 6 | presenca-malha | 16.195 | 0.000 | 5000 | 91.858 | sim |
| 7 | controle-termico | 9.251 | 13.580 | 10000 | 125.688 | sim |
| 8 | agente | 0.084 | 13.580 | 30000 | 125.772 | sim |
| 9 | relogio-frota | 0.010 | 13.580 | 30000 | 125.782 | sim |
| 10 | aprendizado | 13.580 | 0.000 | 60000 | 125.782 | sim |

Utilização U = Σ Cᵢ/Tᵢ = 0.3275; limite de Liu e Layland para 10 tarefas: 0.718. **Conclusão: o conjunto é escalonável** pela análise de tempo de resposta. Prazos perdidos medidos: 0.

