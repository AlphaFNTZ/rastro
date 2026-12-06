# Capacidade 8 — agente, catálogo, saída inválida, recuo e abstenção

Gerado por `EvidenciasAv2Test` (`./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"`) a partir de: `juliano/decisoes_20261128_164914.csv`, `juliano/decisoes_20261206_100528.csv`, `juliano/decisoes_20261206_102422.csv`, `juliano/ensaio_cego_decisoes_20261206_100940.csv`.

**Catálogo de ferramentas** (o único caminho pelo qual um motor age; a saída de qualquer motor passa pelo mesmo validador):

| Ferramenta | O que faz | Argumentos |
|---|---|---|
| `definir_perfil_radio` | Escolhe o perfil de busca do rádio e de amostragem do GNSS. | `{"perfil": "ECONOMICO" | "NORMAL" | "INTENSO", "motivo": texto curto}` |
| `manter_configuracao` | Mantém o perfil atual. | `{"motivo": texto curto}` |
| `declarar_evidencia_insuficiente` | Abstém-se: os dados não sustentam uma decisão. | `{"motivo": texto curto}` |

## juliano

Decisões registradas (ensaio cego, juliano):

| Situação | Decisões | Pelo modelo | Saída inválida | Estouro de tempo | Exceção | Modelo ocupado | Abstenções | Latência p50 (ms) | p95 (ms) | máx (ms) |
|---|---|---|---|---|---|---|---|---|---|---|
| regras (sem modelo) | 120 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| com modelo carregado | 120 | 39 | 81 | 0 | 0 | 0 | 10 | 3316 | 3688 | 3879 |

**Taxa de saída inválida do modelo:** 81 de 120 respostas dentro do orçamento = 68%.

Trechos do registro mostrando o recuo seguro e a abstenção:

```
02/12/2026 02:15:14 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=NORMAL 2244 ms recuo="ferramenta desconhecida: manter_configurimento" saída="{"ferramenta":"manter_configurimento","argumentos":{"motivo":"texto curto"}} "
02/12/2026 02:58:14 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 2320 ms recuo="ferramenta desconhecida: manter_configuração" saída="{"ferramenta":"manter_configuração","argumentos":{"motivo":"texto curto"}} "
02/12/2026 03:41:14 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 2417 ms recuo="ferramenta desconhecida: manter_configuridade" saída="{"ferramenta":"manter_configuridade","argumentos":{"motivo":"texto curto"}} "
02/12/2026 05:07:15 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 2457 ms recuo="ferramenta desconhecida: manter_configuração" saída="{"ferramenta":"manter_configuração","argumentos":{"motivo":"texto curto"}} "
03/12/2026 12:26:15 MODELO motor=modelo:Gemma3-1B-IT_multi-prefill-seq_q4_ekv409 ferramenta=declarar_evidencia_insuficiente perfil=NORMAL 3379 ms saída="{"ferramenta":"declarar_evidencia_insuficiente","argumentos":{"motivo":"texto curto"}} "
03/12/2026 17:47:15 MODELO motor=modelo:Gemma3-1B-IT_multi-prefill-seq_q4_ekv409 ferramenta=declarar_evidencia_insuficiente perfil=NORMAL 3474 ms saída="{"ferramenta":"declarar_evidencia_insuficiente","argumentos":{"motivo":"texto curto"}} "
```

### Operação ao vivo

#### Sessão de 28/11/2026 16:49

Decisões registradas (ao vivo, juliano, sessão de 28/11/2026 16:49):

| Situação | Decisões | Pelo modelo | Saída inválida | Estouro de tempo | Exceção | Modelo ocupado | Abstenções | Latência p50 (ms) | p95 (ms) | máx (ms) |
|---|---|---|---|---|---|---|---|---|---|---|
| com modelo carregado | 82 | 0 | 1 | 1 | 0 | 80 | 0 | 0 | 0 | 8002 |

**Taxa de saída inválida do modelo:** 1 de 1 respostas dentro do orçamento = 100% (**menos de 100 decisões: o roteiro pede pelo menos 100**).

Trechos do registro mostrando o recuo seguro e a abstenção:

```
28/11/2026 16:49:34 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 3186 ms recuo="ferramenta desconhecida: define_perfil_radio" saída="```json {   "ferramenta": "define_perfil_radio",   "argumentos": {     "perfil": "ECONOMICO",     "motivo": "gasta menos"
28/11/2026 16:49:38 RECUO_TEMPO motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 8002 ms recuo="orçamento de 8000 ms estourado"
28/11/2026 16:49:59 RECUO_OCUPADO motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 0 ms recuo="inferência anterior ainda em execução"
28/11/2026 16:50:01 RECUO_OCUPADO motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 0 ms recuo="inferência anterior ainda em execução"
```

#### Sessão de 06/12/2026 10:05

Decisões registradas (ao vivo, juliano, sessão de 06/12/2026 10:05):

| Situação | Decisões | Pelo modelo | Saída inválida | Estouro de tempo | Exceção | Modelo ocupado | Abstenções | Latência p50 (ms) | p95 (ms) | máx (ms) |
|---|---|---|---|---|---|---|---|---|---|---|
| com modelo carregado | 32 | 11 | 21 | 0 | 0 | 0 | 3 | 2283 | 3844 | 4868 |

**Taxa de saída inválida do modelo:** 21 de 32 respostas dentro do orçamento = 66% (**menos de 100 decisões: o roteiro pede pelo menos 100**).

Trechos do registro mostrando o recuo seguro e a abstenção:

```
06/12/2026 10:06:02 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 2222 ms recuo="ferramenta desconhecida: manter_configuridade" saída="{"ferramenta":"manter_configuridade","argumentos":{"motivo":"texto curto"}} "
06/12/2026 10:06:13 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 2273 ms recuo="ferramenta desconhecida: manter_configururação" saída="{"ferramenta":"manter_configururação","argumentos":{"motivo":"texto curto"}} "
06/12/2026 10:06:14 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 2326 ms recuo="ferramenta desconhecida: manter_configuridade" saída="{"ferramenta":"manter_configuridade","argumentos":{"motivo":"texto curto"}} "
06/12/2026 10:06:23 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 2248 ms recuo="ferramenta desconhecida: manter_configuridade" saída="{"ferramenta":"manter_configuridade","argumentos":{"motivo":"texto curto"}} "
06/12/2026 10:05:43 MODELO motor=modelo:Gemma3-1B-IT_multi-prefill-seq_q4_ekv409 ferramenta=declarar_evidencia_insuficiente perfil=NORMAL 2734 ms saída="{"ferramenta":"declarar_evidencia_insuficiente","argumentos":{"motivo":"texto curto"}} "
06/12/2026 10:06:10 MODELO motor=modelo:Gemma3-1B-IT_multi-prefill-seq_q4_ekv409 ferramenta=declarar_evidencia_insuficiente perfil=NORMAL 2312 ms saída="{"ferramenta":"declarar_evidencia_insuficiente","argumentos":{"motivo":"texto curto"}} "
```

#### Sessão de 06/12/2026 10:24

Decisões registradas (ao vivo, juliano, sessão de 06/12/2026 10:24):

| Situação | Decisões | Pelo modelo | Saída inválida | Estouro de tempo | Exceção | Modelo ocupado | Abstenções | Latência p50 (ms) | p95 (ms) | máx (ms) |
|---|---|---|---|---|---|---|---|---|---|---|
| com modelo carregado | 9 | 1 | 8 | 0 | 0 | 0 | 0 | 2655 | 3700 | 3700 |

**Taxa de saída inválida do modelo:** 8 de 9 respostas dentro do orçamento = 89% (**menos de 100 decisões: o roteiro pede pelo menos 100**).

Trechos do registro mostrando o recuo seguro e a abstenção:

```
06/12/2026 10:25:37 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 2319 ms recuo="ferramenta desconhecida: manter_configuridade" saída="{"ferramenta":"manter_configuridade","argumentos":{"motivo":"texto curto"}} "
06/12/2026 10:33:07 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 3258 ms recuo="ferramenta desconhecida: manter_configurência" saída="{"ferramenta":"manter_configurência","argumentos":{"motivo":"texto curto"}} "
06/12/2026 10:33:37 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 2655 ms recuo="ferramenta desconhecida: manter_configuridade" saída="{"ferramenta":"manter_configuridade","argumentos":{"motivo":"texto curto"}} "
06/12/2026 10:34:07 RECUO_INVALIDA motor=regras ferramenta=definir_perfil_radio perfil=ECONOMICO 3700 ms recuo="ferramenta desconhecida: manter_configuridade" saída="{"ferramenta":"manter_configuridade","argumentos":{"motivo":"texto curto"}} "
```

