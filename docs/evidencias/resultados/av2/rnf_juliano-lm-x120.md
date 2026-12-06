# Requisitos não funcionais — térmica, energia, memória e tráfego (juliano-lm-x120)

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `juliano-lm-x120/controle_20261128_230230.csv`.

## Sessão controle_20261128_230230.csv

### Malha térmica

Registro de controle a cada 10 s (juliano-lm-x120/controle_20261128_230230.csv): 44613 linhas de 28/11/2026 23:02:32 a 04/12/2026 02:57:52.

Temperatura da bateria: mín 25.4 °C, máx 34.5 °C. Transições do nível térmico: 0.

### Energia

Sessão de 7435.3 min (juliano-lm-x120/controle_20261128_230230.csv). Bateria 96% → 100%: **-0.0 %/h**.

Potência do aparelho inteiro (corrente × tensão da bateria): média 0.05 W, desvio 0.25 W, 39465 leituras. Energia por ciclo, estimada como potência média × período: 0.05 J por ciclo de 1 s (aquisição), 1.5 J por ciclo de 30 s do agente. A potência é do aparelho todo (tela, rádios e outros apps), não só do Rastro.

### Memória

Memória Java do aplicativo (juliano-lm-x120/controle_20261128_230230.csv): mín 4384 KiB, mediana 7479 KiB, máx 12180 KiB em 123.9 h; tendência linear 1 KiB/h (o coletor de lixo faz a memória oscilar; crescimento linear apareceria como tendência positiva sustentada).

### Tráfego de rede

Tráfego IP do próprio aplicativo (TrafficStats do UID) durante 7435 min (juliano-lm-x120/controle_20261128_230230.csv): **40101 bytes enviados e 278358 bytes recebidos**. O Nearby trafega pelo Google Play Services (outro UID) e fica fora desta conta; o conteúdo dele são as mensagens da malha, cifradas no chat.

![Malha térmica](termica_juliano-lm-x120_controle_20261128_230230.svg)

