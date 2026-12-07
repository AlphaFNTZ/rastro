# Requisitos não funcionais — térmica, energia, memória e tráfego (juliano)

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `juliano/controle_20261128_164914.csv`.

## Sessão controle_20261128_164914.csv

### Malha térmica

Registro de controle a cada 10 s (juliano/controle_20261128_164914.csv): 61092 linhas de 28/11/2026 16:49:16 a 05/12/2026 18:31:07.

Temperatura da bateria: mín 25.4 °C, máx 42.5 °C. Transições do nível térmico: 14.

| Instante | Temperatura | Nível antes → depois | Perfil aplicado | GNSS (s) | Inferência |
|---|---|---|---|---|---|
| 28/11/2026 16:52:36 | 40.9 °C | NORMAL → REDUZIDO | NORMAL | 5 | permitida |
| 28/11/2026 16:57:06 | 37.3 °C | REDUZIDO → NORMAL | INTENSO | 1 | permitida |
| 28/11/2026 23:51:36 | 40.3 °C | NORMAL → REDUZIDO | NORMAL | 30 | permitida |
| 28/11/2026 23:57:26 | 38.0 °C | REDUZIDO → NORMAL | INTENSO | 30 | permitida |
| 01/12/2026 22:10:56 | 40.0 °C | NORMAL → REDUZIDO | NORMAL | 30 | permitida |
| 02/12/2026 02:13:56 | 38.0 °C | REDUZIDO → NORMAL | INTENSO | 30 | permitida |
| 02/12/2026 13:22:07 | 40.1 °C | NORMAL → REDUZIDO | NORMAL | 30 | permitida |
| 02/12/2026 13:50:47 | 38.0 °C | REDUZIDO → NORMAL | INTENSO | 30 | permitida |
| 03/12/2026 13:14:57 | 40.9 °C | NORMAL → REDUZIDO | NORMAL | 30 | permitida |
| 03/12/2026 13:33:27 | 37.9 °C | REDUZIDO → NORMAL | INTENSO | 30 | permitida |
| 04/12/2026 13:17:17 | 40.2 °C | NORMAL → REDUZIDO | NORMAL | 30 | permitida |
| 04/12/2026 13:23:07 | 37.9 °C | REDUZIDO → NORMAL | INTENSO | 30 | permitida |

### Energia

Sessão de 10181.8 min (juliano/controle_20261128_164914.csv). Bateria 60% → 52%: **0.0 %/h**.

Potência do aparelho inteiro (corrente × tensão da bateria): média 0.00 W, desvio 0.00 W, 59509 leituras. Energia por ciclo, estimada como potência média × período: 0.00 J por ciclo de 1 s (aquisição), 0.1 J por ciclo de 30 s do agente. A potência é do aparelho todo (tela, rádios e outros apps), não só do Rastro.

### Memória

Memória Java do aplicativo (juliano/controle_20261128_164914.csv): mín 7088 KiB, mediana 20104 KiB, máx 34920 KiB em 169.7 h; tendência linear 6 KiB/h (o coletor de lixo faz a memória oscilar; crescimento linear apareceria como tendência positiva sustentada).

### Tráfego de rede

Tráfego IP do próprio aplicativo (TrafficStats do UID) durante 10182 min (juliano/controle_20261128_164914.csv): **64291 bytes enviados e 458033 bytes recebidos**. O Nearby trafega pelo Google Play Services (outro UID) e fica fora desta conta; o conteúdo dele são as mensagens da malha, cifradas no chat.

![Malha térmica](termica_juliano_controle_20261128_164914.svg)

