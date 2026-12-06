# Capacidade 6 — tarefas, tempo de resposta e escalonabilidade (andre)

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `andre/tarefas_20261206_144938.csv`, `andre/tarefas_20261206_150333.csv`.

**Carga: sem_carga** (medido em 06/12/2026 14:50:58, andre)

| Tarefa | T (ms) | D (ms) | Ativações | C média ± dp (ms) | C p99 (ms) | C máx (ms) | Jitter dp (ms) | Jitter máx (ms) | R máx medido (ms) | Prazos perdidos |
|---|---|---|---|---|---|---|---|---|---|---|
| aquisicao-acelerometro | 20 | 20 | 6942 | 0.031 ± 0.055 | 0.172 | 1.377 | 9.81 | 20.00 | 1.38 | 0 |
| aquisicao-giroscopio | 20 | 20 | 2777 | 0.002 ± 0.012 | 0.003 | 0.628 | 0.66 | 7.27 | 0.63 | 0 |
| consumidor-imu | 1000 | 1000 | 60 | 1.295 ± 1.717 | 12.876 | 12.876 | 0.19 | 0.70 | 13.12 | 0 |
| registro-1hz | 1000 | 1000 | 60 | 2.667 ± 0.848 | 5.460 | 5.460 | 0.55 | 3.14 | 6.24 | 0 |
| fixo-gnss | 1000 | 1000 | 4 | 18.131 ± 3.314 | 23.051 | 23.051 | 12089.59 | 24711.32 | 23.05 | 0 |
| presenca-malha | 5000 | 5000 | 12 | 14.745 ± 1.881 | 16.899 | 16.899 | 2.18 | 17.57 | 16.90 | 0 |
| controle-termico | 10000 | 10000 | 6 | 8.787 ± 1.195 | 9.734 | 9.734 | 0.08 | 0.12 | 10.10 | 0 |
| agente | 30000 | 30000 | 2 | 0.055 ± 0.003 | 0.057 | 0.057 | 0.00 | 0.19 | 0.77 | 0 |
| relogio-frota | 30000 | 30000 | 2 | 0.032 ± 0.001 | 0.032 | 0.032 | 0.00 | 0.05 | 0.64 | 0 |
| aprendizado | 60000 | 60000 | 1 | 20.040 ± 0.000 | 20.040 | 20.040 | 0.00 | 0.00 | 20.66 | 0 |

Tempo de resposta calculado por prioridade fixa (Rate Monotonic, período menor = prioridade maior), num processador, com o C **máximo** medido. Tarefas que dividem uma thread não se interrompem: controle térmico, agente, relógio da frota e aprendizado ("rastro-av2"); fixo GNSS e presença (thread principal). Cada uma pode esperar a de menor prioridade da mesma thread que já começou (bloqueio B).

| Prioridade | Tarefa | C máx (ms) | B (ms) | T = D (ms) | R calculado (ms) | R ≤ D? |
|---|---|---|---|---|---|---|
| 1 | aquisicao-acelerometro | 1.377 | 0.000 | 20 | 1.377 | sim |
| 2 | aquisicao-giroscopio | 0.628 | 0.000 | 20 | 2.005 | sim |
| 3 | consumidor-imu | 12.876 | 0.000 | 1000 | 14.881 | sim |
| 4 | fixo-gnss | 23.051 | 16.899 | 1000 | 58.841 | sim |
| 5 | registro-1hz | 5.460 | 0.000 | 1000 | 47.401 | sim |
| 6 | presenca-malha | 16.899 | 0.000 | 5000 | 66.306 | sim |
| 7 | controle-termico | 9.734 | 20.040 | 10000 | 98.085 | sim |
| 8 | agente | 0.057 | 20.040 | 30000 | 98.142 | sim |
| 9 | relogio-frota | 0.032 | 20.040 | 30000 | 98.174 | sim |
| 10 | aprendizado | 20.040 | 0.000 | 60000 | 98.174 | sim |

Utilização U = Σ Cᵢ/Tᵢ = 0.1463; limite de Liu e Layland para 10 tarefas: 0.718. **Conclusão: o conjunto é escalonável** pela análise de tempo de resposta. Prazos perdidos medidos: 0.

**Carga: carga_4_threads** (medido em 06/12/2026 15:29:08, andre)

| Tarefa | T (ms) | D (ms) | Ativações | C média ± dp (ms) | C p99 (ms) | C máx (ms) | Jitter dp (ms) | Jitter máx (ms) | R máx medido (ms) | Prazos perdidos |
|---|---|---|---|---|---|---|---|---|---|---|
| aquisicao-acelerometro | 20 | 20 | 6942 | 0.019 ± 0.038 | 0.095 | 1.645 | 9.82 | 20.00 | 1.64 | 0 |
| aquisicao-giroscopio | 20 | 20 | 2777 | 0.016 ± 0.029 | 0.081 | 0.740 | 0.65 | 8.18 | 0.74 | 0 |
| consumidor-imu | 1000 | 1000 | 60 | 0.614 ± 0.593 | 2.737 | 2.737 | 0.58 | 2.10 | 3.13 | 0 |
| registro-1hz | 1000 | 1000 | 60 | 1.181 ± 0.439 | 2.906 | 2.906 | 0.26 | 0.90 | 3.97 | 0 |
| fixo-gnss | 1000 | 1000 | 4 | 19.446 ± 3.987 | 25.022 | 25.022 | 13011.87 | 25267.36 | 25.02 | 0 |
| presenca-malha | 5000 | 5000 | 12 | 7.901 ± 2.010 | 11.314 | 11.314 | 1.94 | 11.76 | 11.31 | 0 |
| controle-termico | 10000 | 10000 | 6 | 2.665 ± 0.545 | 3.369 | 3.369 | 0.21 | 0.45 | 3.52 | 0 |
| agente | 30000 | 30000 | 2 | 0.027 ± 0.017 | 0.040 | 0.040 | 0.00 | 0.05 | 0.42 | 0 |
| relogio-frota | 30000 | 30000 | 2 | 0.009 ± 0.003 | 0.011 | 0.011 | 0.00 | 0.01 | 0.33 | 0 |
| aprendizado | 60000 | 60000 | 1 | 8.125 ± 0.000 | 8.125 | 8.125 | 0.00 | 0.00 | 8.45 | 0 |

Tempo de resposta calculado por prioridade fixa (Rate Monotonic, período menor = prioridade maior), num processador, com o C **máximo** medido. Tarefas que dividem uma thread não se interrompem: controle térmico, agente, relógio da frota e aprendizado ("rastro-av2"); fixo GNSS e presença (thread principal). Cada uma pode esperar a de menor prioridade da mesma thread que já começou (bloqueio B).

| Prioridade | Tarefa | C máx (ms) | B (ms) | T = D (ms) | R calculado (ms) | R ≤ D? |
|---|---|---|---|---|---|---|
| 1 | aquisicao-acelerometro | 1.645 | 0.000 | 20 | 1.645 | sim |
| 2 | aquisicao-giroscopio | 0.740 | 0.000 | 20 | 2.385 | sim |
| 3 | consumidor-imu | 2.737 | 0.000 | 1000 | 5.122 | sim |
| 4 | fixo-gnss | 25.022 | 11.314 | 1000 | 46.227 | sim |
| 5 | registro-1hz | 2.906 | 0.000 | 1000 | 35.435 | sim |
| 6 | presenca-malha | 11.314 | 0.000 | 5000 | 49.134 | sim |
| 7 | controle-termico | 3.369 | 8.125 | 10000 | 63.012 | sim |
| 8 | agente | 0.040 | 8.125 | 30000 | 63.051 | sim |
| 9 | relogio-frota | 0.011 | 8.125 | 30000 | 63.063 | sim |
| 10 | aprendizado | 8.125 | 0.000 | 60000 | 63.063 | sim |

Utilização U = Σ Cᵢ/Tᵢ = 0.1526; limite de Liu e Layland para 10 tarefas: 0.718. **Conclusão: o conjunto é escalonável** pela análise de tempo de resposta. Prazos perdidos medidos: 0.

