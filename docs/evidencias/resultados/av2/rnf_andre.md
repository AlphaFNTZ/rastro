# Requisitos não funcionais — térmica, energia, memória e tráfego (andre)

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `andre/controle_20261128_234313.csv`.

## Sessão controle_20261128_234313.csv

### Malha térmica

Registro de controle a cada 10 s (andre/controle_20261128_234313.csv): 60541 linhas de 28/11/2026 23:43:15 a 05/12/2026 23:53:16.

Temperatura da bateria: mín 24.3 °C, máx 39.2 °C. Transições do nível térmico: 0.

### Energia

Sessão de 10090.0 min (andre/controle_20261128_234313.csv). Bateria 50% → 39%: **0.1 %/h**.

Potência do aparelho inteiro (corrente × tensão da bateria): média 1.42 W, desvio 4.12 W, 60412 leituras. Energia por ciclo, estimada como potência média × período: 1.42 J por ciclo de 1 s (aquisição), 42.7 J por ciclo de 30 s do agente. A potência é do aparelho todo (tela, rádios e outros apps), não só do Rastro.

### Memória

Memória Java do aplicativo (andre/controle_20261128_234313.csv): mín 7565 KiB, mediana 20797 KiB, máx 74353 KiB em 168.2 h; tendência linear -16 KiB/h (o coletor de lixo faz a memória oscilar; crescimento linear apareceria como tendência positiva sustentada).

### Tráfego de rede

Tráfego IP do próprio aplicativo (TrafficStats do UID) durante 10090 min (andre/controle_20261128_234313.csv): **248973 bytes enviados e 606771 bytes recebidos**. O Nearby trafega pelo Google Play Services (outro UID) e fica fora desta conta; o conteúdo dele são as mensagens da malha, cifradas no chat.

![Malha térmica](termica_andre_controle_20261128_234313.svg)

