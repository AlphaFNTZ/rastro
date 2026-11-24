# Reconciliação da AV1 contra a curva normal

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `movimento/gnss_20261022_155728.csv`.

Reconciliação de posição da AV1 em 85 janelas de 10 fixos (movimento/gnss_20261022_155728.csv), sem nada injetado. Para cada medida, z = a/√W, com a o ajuste (medida menos reconciliada) e W a variância desse ajuste, que vem da covariância Σ montada com a acurácia do receptor.

| Medida | Esperado se Σ estiver certa | Medido |
|---|---|---|
| Desvio robusto de z (1.4826 × mediana dos desvios absolutos) | 1 | 0.69 |
| Desvio-padrão amostral de z (sensível à cauda) | 1 | 0.86 |
| Fração com abs(z) > 1.96 | 5% | 3% |
| Fração com abs(z) acima do limiar de Šidák (3.22) | 0.13% | 0.21% |
| γ/m médio por janela | 1 | 0.24 |
| Medidas com abs(z) > 5 (fora do gráfico) | — | 0 |

Leitura: desvio robusto acima de 1 quer dizer que as medidas violam a restrição mais do que a acurácia informada prevê (o receptor é otimista); abaixo de 1, menos do que ela prevê. Uma causa conhecida para ficar abaixo de 1: o erro do GNSS é correlacionado no tempo, a acurácia informada descreve o erro absoluto, e a restrição compara fixos consecutivos, em que a parte lenta do erro se cancela. Os z de uma mesma janela são correlacionados (nas pontas, as quatro medidas do fixo têm o mesmo z): o histograma é um diagnóstico, não um teste de independência.

![Resíduo normalizado contra a normal](reconciliacao_normal.svg)
