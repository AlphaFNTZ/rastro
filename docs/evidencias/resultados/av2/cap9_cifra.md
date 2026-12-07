# Capacidade 9 — amostra de registro cifrado e decifrado

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `andre/observacoes_20261128_232855.csv.cif`, `andre/observacoes_20261128_232855.csv`.

Amostra de `observacoes_20261128_232855.csv.cif` (primeira linha de dados). No disco, Base64 de IV (12 bytes) ‖ texto cifrado ‖ etiqueta GCM (16 bytes):

```
EveJcVqt0mHBSPjyiO74xycdMoHf2dkadHHyhPmZFS7kb6awYrovpINCuo6uZfqPNUB4MXfGgQF2ZA9Jv8QaLeaG9ttmk8OP+Z8=
```

A mesma linha decifrada pela exportação do aplicativo (chave no AndroidKeyStore, não exportável):

```
1795919395937,-2327.1,1470.3,3.8,0,0,51,32.2,1
```
