---
title: "Rastro — Relatório final da AV2"
subtitle: "GAT108 Automação Avançada · Projeto Integrador · Capacidades 6 a 10"
date: "Rascunho de 06/12/2026 · os números vêm da coleta de 28/11 a 05/12"
---

<!--
Fonte do relatório. O script scripts/gerar_documentos_av2.py troca cada marcador
"incluir: caminho" pelo arquivo que o EvidenciasAv2Test gera a partir dos registros reais
(caminhos relativos a docs/evidencias; aceita * no nome; "| primeiro" pega só o primeiro
arquivo, "| demais" os outros). Enquanto o arquivo não existe, aparece um aviso de pendência.
Nenhum número medido é digitado neste texto.
-->

# 1. Identificação

| | |
|---|---|
| Grupo | Rastro (trio) |
| Integrantes | Juliano Cesar Ferreira Ramos · Andre Bueno Ocanha · João Paulo Silva |
| Repositório | https://github.com/AlphaFNTZ/rastro |
| Commit entregue | informado no corpo do e-mail de entrega (um commit não pode conter o próprio hash) |
| Domínio | Comunicação descentralizada em áreas sem cobertura: rede mesh entre celulares Android, com SOS |
| Grandezas físicas | Posição e velocidade GNSS com a acurácia informada pelo receptor; aceleração, giro e orientação da IMU; temperatura e carga da bateria |
| Aparelhos | Samsung SM-S926B (Juliano, com o modelo) · Samsung Galaxy S25 Ultra SM-S938B/DS (Andre; Android 17, arm64-v8a) · LG LM-X120 (antigo, do Juliano, sem giroscópio) |
| Modelo local | `Gemma3-1B-IT_multi-prefill-seq_q4_ekv4096.litertlm` (557 MiB): Gemma 3 1B instruído, da Google, quantizado em 4 bits no formato do LiteRT-LM; fica fora do Git, no celular do Juliano |

**Papel de cada integrante nas semanas 6 a 10.** Os três trabalharam juntos em praticamente todas as
partes; a frente principal de cada um foi esta. **João Paulo Silva**: o código das capacidades 6 a 10,
a integração no serviço e no painel AV2, as evidências, o relatório e os slides. **Juliano Cesar
Ferreira Ramos**: o mapa da malha e a reconexão do Nearby, o modelo local no celular dele, a coleta
nesse celular e no LG e, em 06/12, o ensaio cego, as janelas de 60 s, o speedup e o SOS fundido.
**Andre Bueno Ocanha**: escreveu e conferiu com João Paulo Silva as capacidades 6 a 10, fez a coleta
no celular dele e, em 06/12, a calibração do giroscópio, as janelas de 60 s e o speedup.

# 2. O que foi implementado

Na AV1 o nó sentia, corrigia e detectava. Nesta fase ele passou a aprender onde e quando encontra
outros nós, a decidir quanto procurar vizinhos, a cifrar o que é pessoal e a cooperar com os outros
nós no SOS. Tudo roda no aparelho. O código novo está no pacote `com.example.rastro.av2`, salvo
indicação.

| Capacidade | Classes | O que mudam no aplicativo |
|---|---|---|
| 6 | `Perfilador`, `MedidorTarefa`, `EstatisticaTempo`, `AnaliseEscalonabilidade`, `TarefasCsv` | Medem as dez tarefas periódicas e calculam o tempo de resposta; o consumidor IMU passou a taxa fixa (D-22, D-39). |
| 7 | `DetectorMovimento`, `AgrupadorLugares`, `ModeloEncontros`, `Aprendiz`, `AvaliacaoPredicao`, `PlanoAnonimo`, `ObservacaoCsv` | Uma observação por minuto; lugares e probabilidade de contato aprendidos em memória constante (D-34). |
| 8 | `Agente`, `RuleEngine`, `Ferramenta`, `ValidadorSaida`, `JsonMinimo`, `MotorLocalLiteRt`, `DecisaoCsv` | A cada 30 s o agente escolhe o perfil do rádio e do GNSS; o modelo pode ser desligado em execução (D-35). |
| 9 | `CofreAesGcm`, `RegistroCifrado`, `CofreAndroid`, `EscritorRegistro`, `ArquivosAv2`, `SincroniaRelogio`, `QuadroRelogio`, `FusorSos`, `RelogioCsv`, `FusaoCsv` | Registros com posição cifrados; diferença de relógio entre vizinhos; o mesmo SOS vira um alerta (D-36, `docs/AMEACAS.md`). |
| 10 | `EnsaioCego`, `MetricasEnsaio`, `Validacao`, `Amdahl`, `EnsaioSpeedup`, `SpeedupCsv` | Ensaio cego dos dois motores e speedup com cinco repetições (D-37). |
| Malha térmica | `LimitesAparelho`, `ControleTermico`, `RegistroControle`, `ControleCsv` | A temperatura da bateria limita o perfil, o GNSS e a inferência (D-40). |
| IMU inteira | `sensors/OrientacaoSource`, `Orientacao`, `Bussola`, `SetaView`, `SetaSosActivity`, `ReconciliadorRumo`, `CalibracaoGiro`, `AvaliacaoRumo`, `GiroCsv` | Seta até quem pediu socorro; restrição de rumo com o giroscópio (D-33, D-44). |
| Integração | `Av2Runtime`, `PainelAv2Activity`; mudanças em `RastroService`, `NearbyTransport`, `MeshRouter`, `GravadorAquisicao`, `MainActivity`, `ConfiguracaoActivity` | Painel AV2; busca do rádio em ciclo; posição reconciliada no SOS (D-41); permissão de segundo plano pedida no app (D-42); modo coleta (D-43). |
| Mapa da malha | `network/PosicoesDiretas`, `PosicoesPorMalha`, `ChavePosicaoMalha`, `PreferenciasPosicaoMalha`, `PoliticaReconexao`, `mapa/MapaRastro` | Posição recente de vizinhos diretos e, por intermediários, até 4 saltos, com atualizações assinadas e aviso antes do primeiro envio; reconexão automática do Nearby (D-45, `docs/RECUPERACAO_NEARBY.md`). |
| Evidências | `AnalisesAv2`, `GraficoSvg`, `EvidenciasAv2Test`, `scripts/av2_evidencias.ps1`, `scripts/gerar_documentos_av2.py` | Tabelas e figuras da seção 4 geradas a partir dos registros. |

Testes de unidade novos: `Capacidades6e7Test`, `Capacidades8a10Test`, `RumoTest` e
`EvidenciasAv2Test` (contagem na seção 4.2). Quem escreveu, revisou e comitou cada parte está na
seção 6.

# 3. Fundamentação

## 3.1 Tarefas periódicas, prazos e escalonabilidade

O nó tem dez tarefas periódicas, todas com prazo igual ao período ($D_i = T_i$):

| Tarefa | $T_i$ | Thread |
|---|---|---|
| aquisição do acelerômetro | 20 ms | `rastro-imu-50hz` (retorno do `SensorManager`) |
| aquisição do giroscópio | 20 ms | `rastro-orientacao` |
| consumidor IMU | 1 s | `rastro-consumidor-imu` (taxa fixa) |
| registro de aquisição | 1 s | `rastro-registro-1hz` (taxa fixa) |
| fixo GNSS | 1 s | principal (retorno do `LocationManager`) |
| presença na malha | 5 s | principal (`Handler`) |
| controle térmico | 10 s | `rastro-av2` (taxa fixa) |
| agente | 30 s | `rastro-av2`; a inferência roda em `rastro-inferencia` |
| relógio da frota | 30 s | `rastro-av2` |
| aprendizado | 60 s | `rastro-av2` |

Não usamos corrotinas: cada tarefa tem thread conhecida, como a tabela mostra. A D-02 previa
corrotinas no agente; a D-35 registra a troca por um executor de uma thread com `Future.get(8 s)`,
porque o projeto não tem a biblioteca de corrotinas e o cancelamento delas também não interrompe a
chamada nativa do modelo (roteiro, 6.4).

O tempo de resposta vem da recorrência de prioridade fixa por Rate Monotonic (Burns e Wellings, 2009):

$$R_i = C_i + B_i + \sum_{j \in hp(i)} \left\lceil \frac{R_i}{T_j} \right\rceil C_j$$

em que $R_i$ é o tempo de resposta da tarefa $i$ (da liberação ao fim), $C_i$ o tempo de execução
dela, $B_i$ o bloqueio, $hp(i)$ o conjunto das tarefas de prioridade maior (período menor) e
$T_j$, $C_j$ o período e o tempo de execução de cada uma delas. A recorrência começa em
$R_i = C_i + B_i$ e para quando $R_i$ não muda; a tarefa cumpre o prazo se $R_i \le D_i$. Usamos o
$C_i$ **máximo** medido, não a média, porque o prazo é perdido no pior caso. O bloqueio aparece
porque tarefas da mesma thread não se interrompem: o controle térmico pode esperar o agente, que
segura a thread `rastro-av2` até o orçamento de 8 s do modelo. Por isso $B_i$ é o maior $C$ de
menor prioridade na mesma thread (D-39), e o **controle térmico é a tarefa mais perto do prazo**.
A utilização é

$$U = \sum_{i=1}^{n} \frac{C_i}{T_i} \le n\left(2^{1/n} - 1\right)$$

com $n$ o número de tarefas; abaixo do limite de Liu e Layland (1973), o conjunto é escalonável
(condição suficiente). O Android escalona por CFS, não por prioridade fixa, e o aparelho tem vários
núcleos: a análise é o **modelo**, e os prazos perdidos contados no aparelho são a **verificação**.
Para as quatro tarefas de `rastro-av2`, a resposta medida conta da liberação nominal na grade da
taxa fixa, então o atraso causado por outra tarefa entra nela. O jitter é o desvio do intervalo entre
ativações em relação ao período. As medidas de 4.3 vêm dos botões "Medir 60 s" do painel, com a tela
ligada, sem carga e com 4 threads de reconciliação em laço: numa sessão de dias, a suspensão do
aparelho contamina a medida (seção 7).

## 3.2 Aprendizado online sob memória constante

O padrão recorrente que importa à malha é **onde e quando o nó encontra outros nós**: procurar
vizinhos custa bateria, e procurar onde ninguém aparece é desperdício. A cada minuto entra uma
observação: posição num plano anônimo (origem sorteada e rotação, guardadas cifradas: D-34),
movimento, número de vizinhos, bateria e temperatura.

**Lugares.** Agrupamento incremental pelo líder (Hartigan, 1975): a observação parada entra no
lugar mais próximo se estiver a até 75 m dele; senão, vira um lugar novo. São no máximo 16 lugares,
e o menos visitado é reciclado. Cada observação custa $O(L)$, com $L \le 16$.

**Encontros.** Para cada célula (lugar ou "em trânsito", faixa de 4 h, dia útil ou fim de semana),
a probabilidade de contato é atualizada por

$$p \leftarrow p + \eta\,(x - p), \qquad \eta = \max\!\left(\frac{1}{n},\ \eta_{\min}\right)$$

em que $p$ é a probabilidade de haver vizinho naquela célula, $x \in \{0, 1\}$ diz se houve vizinho
neste minuto, $n$ é o número de observações da célula e $\eta_{\min} = 0{,}05$. Com $\eta = 1/n$, $p$
é a média exata; o piso faz o modelo esquecer devagar uma rotina que mudou. São 17 × 6 × 2 = 204
células, cada uma com $p$ e $n$, mais as faixas e o total: 434 valores, do primeiro ao último dia.
Com menos de 5 observações na célula, a previsão recua para a faixa e depois para o total. Só minutos
com o rádio em busca contínua ensinam "sem contato" (modo coleta, D-43): com a busca desligada, não
achar vizinho não diz nada.

**Validação.** A separação foi congelada antes de avaliar: de 28/11 a 01/12 é treino e, de 02/12 em
diante, retido (a coleta foi até 05/12); a data de corte está em `docs/evidencias/dados/av2/corte.txt`, comitado antes de rodar
a avaliação (o histórico do Git prova a ordem). Nos dias retidos o modelo fica congelado e prevê cada
minuto antes de vê-lo. A métrica é o escore de Brier e o ganho sobre a linha de base:

$$\mathrm{BS} = \frac{1}{N}\sum_{k=1}^{N}\left(p_k - x_k\right)^2, \qquad \mathrm{BSS} = 1 - \frac{\mathrm{BS}_{\text{modelo}}}{\mathrm{BS}_{\text{base}}}$$

em que $N$ é o número de minutos retidos, $p_k$ a probabilidade prevista para o minuto $k$, $x_k$ o
que aconteceu (1 se houve vizinho) e $\mathrm{BS}_{\text{base}}$ o escore de quem prevê sempre a
frequência de contato do treino. $\mathrm{BSS} > 0$ quer dizer que o modelo prevê melhor que essa
constante.

**Alternativas descartadas.** k-means sobre o histórico inteiro guarda o histórico (a memória
cresce); uma cadeia de Markov de lugares precisaria de muito mais dias. O que se perde com memória
constante: o modelo não revisita o passado, e o líder depende da ordem em que os lugares aparecem.

## 3.3 O agente, o catálogo e o modelo substituível

O agente é código nosso. A cada 30 s ele monta a percepção (movimento, bateria, temperatura,
probabilidade de contato com o número de amostras, vizinhos, idade do último fixo e perfil atual),
pede a um **motor** uma chamada de ferramenta em JSON, valida a chamada e a aplica. As ferramentas
são o único caminho pelo qual um motor age:

| Ferramenta | Efeito |
|---|---|
| `definir_perfil_radio` | ECONOMICO: busca 10 s a cada 120 s, GNSS a cada 30 s · NORMAL: 20 s a cada 60 s, GNSS a 5 s · INTENSO: busca contínua, GNSS a 1 s |
| `manter_configuracao` | mantém o perfil |
| `declarar_evidencia_insuficiente` | abstenção; o nó vai para o perfil seguro, NORMAL |

O `RuleEngine` decide por regras, nesta ordem: bateria até 15% → ECONOMICO; menos de 10 amostras na
previsão e sensores sem leitura recente → abstenção; já há vizinho → NORMAL; em movimento → INTENSO;
$p \ge 0{,}6$ → INTENSO; $p \le 0{,}2$ e parado → ECONOMICO; senão, NORMAL. O motor com modelo
(`MotorLocalLiteRt`) manda ao modelo local o catálogo e a percepção, com decodificação gulosa (o
mesmo estado dá a mesma resposta). A saída passa pelo mesmo validador das regras: extrai o trecho
entre a primeira e a última chave, confere a ferramenta no catálogo e o perfil. Tempo estourado,
saída inválida, exceção ou inferência anterior ainda rodando fazem o ciclo **recuar** para as regras,
e o registro diz qual recuo foi.

**Por que o modelo não entra na malha crítica.** A inferência leva segundos no processador: o
*prefill* (processar o prompt antes do primeiro token) cresce com o prompt e é a parte serial; um
modelo compacto erra o formato com frequência, e o validador conta cada erro. Desligar o modelo no
painel troca o motor pelas regras no ciclo seguinte; nada mais muda, e o rádio e o SOS seguem.

**Abstenção por limiar.** O paper propõe abstenção calibrada por predição conforme, com garantia de
cobertura (Angelopoulos e Bates, 2021); a nossa é por limiar e não tem essa garantia (roteiro, G.8).

## 3.4 Malha térmica: a grandeza física que reconfigura o software

A cada 10 s a temperatura da bateria $T_b$ decide o nível: sobe para REDUZIDO ao atingir
$T_r = 40\ ^\circ\mathrm{C}$ e para PAUSADO ao atingir $T_p = 45\ ^\circ\mathrm{C}$; só desce quando
esfria $h = 2\ ^\circ\mathrm{C}$ abaixo do limite que cruzou (histerese, para não oscilar). REDUZIDO
limita o perfil a NORMAL e o GNSS a 5 s; PAUSADO limita a ECONOMICO, o GNSS a 30 s e pausa a
inferência. Bateria até 15% força ECONOMICO e pausa a inferência. É um relé de três níveis com
histerese: menos fino que um controle proporcional, mas com três perfis não haveria o que modular
entre eles. Os limites são configuráveis no painel, e um botão põe o limite 1 °C abaixo da
temperatura atual para mostrar a malha atuando sem aquecer o aparelho (D-40).

## 3.5 Cifra autenticada e modelo de ameaça

Os registros com posição são cifrados linha a linha com AES-256-GCM, que dá sigilo e integridade
num só passo: a etiqueta de 16 bytes recusa qualquer bit alterado. A chave fica no AndroidKeyStore,
não exportável; cifrar e decifrar acontecem dentro dele. O **vetor de inicialização (IV)** de 12
bytes é sorteado pelo próprio Keystore a cada linha. Ele precisa variar porque, no GCM, repetir o IV
com a mesma chave revela o XOR das duas linhas em claro e permite forjar etiquetas. Com IV sorteado,
o NIST limita a $2^{32}$ cifragens por chave (Dworkin, 2007); a uma linha por segundo, isso daria
mais de um século. O nome do arquivo entra como dado autenticado: uma linha copiada para outro
arquivo não decifra. O modelo de ameaça (`docs/AMEACAS.md`, Apêndice B) diz o que fica em claro e
por quê: só registros sem posição e sem identidade.

## 3.6 Frota: relógio e evento fundido

Os nós cooperam pela própria malha, sem ponto de acesso: no domínio não há infraestrutura, e um
celular servindo de ponto de acesso seria um ponto único de falha (D-36). Os relógios dos nós
divergem porque cada celular conta o tempo com o próprio oscilador, e sem rede ninguém os corrige. A
cada 30 s, cada nó troca quatro carimbos com cada vizinho direto, como no NTP (Mills et al., 2010):

$$\theta = \frac{(t_1 - t_0) + (t_2 - t_3)}{2}, \qquad \delta = (t_3 - t_0) - (t_2 - t_1)$$

em que $t_0$ é o envio do pedido (relógio local), $t_1$ a chegada ao vizinho e $t_2$ a resposta
(relógio do vizinho), $t_3$ a chegada da resposta (relógio local), $\theta$ a diferença estimada
(vizinho menos local) e $\delta$ o atraso de ida e volta. Se a ida e a volta demoram o mesmo,
$\theta$ é exato; senão, o erro é no máximo $\delta/2$. A **deriva** é a inclinação da reta
$\theta \times$ tempo por mínimos quadrados, em partes por milhão. Na coleta, a frota teve três nós:
os celulares do Andre e do Juliano e um LG LM-X120 antigo do Juliano, que só encontrou o celular dele
(4.8).

O mesmo SOS chega a um nó por vários caminhos. Duas chegadas são o mesmo evento se vêm da mesma
origem e as emissões, levadas ao relógio local com $\theta$ quando a origem é vizinha direta, distam
até 2 min. A posição do alerta é a média ponderada pelo inverso da variância:

$$\hat{\mathbf{x}} = \frac{\sum_i \mathbf{x}_i / \sigma_i^2}{\sum_i 1 / \sigma_i^2}$$

em que $\mathbf{x}_i$ é a posição informada na mensagem $i$ e $\sigma_i$ a acurácia dela. O socorrista
vê um alerta por pessoa, com quantos caminhos o confirmaram. Não é consenso bizantino (Castro e
Liskov, 1999; roteiro, G.5): uma origem que mente sobre si mesma não é detectada.

## 3.7 Ensaio cego e Lei de Amdahl

**Ensaio cego.** Um aprendiz novo é treinado só com os dias de treino e congelado; as observações
retidas são reproduzidas, na mesma ordem, pelos dois motores. O agente decide o perfil do intervalo
seguinte com o que viu até o anterior e só enxerga um vizinho que já teria descoberto: a cada minuto
com contato, a chance de já estar conectado é $q \leftarrow q + (1 - q)\,f$, com $f$ a fração do
tempo em que o perfil escolhido busca vizinhos ($q$ volta a zero sem contato). As quatro métricas,
iguais para os dois motores (D-37): **contatos aproveitados** (média de $q$ nos minutos com
contato), **energia relativa do rádio** (média de $f$; busca contínua = 1), **taxa de abstenção** e
**latência p95** da decisão. Para caber o tempo de inferência, o ensaio limita o número de decisões
(120 por padrão, no painel) e amostra as observações retidas em passo fixo; os dois motores veem as
mesmas observações. O critério de "o modelo agregou" foi fixado
em 19/11/2026, antes da coleta: eficiência (contatos ÷ energia) ao menos 5% maior que a das regras,
sem perder mais de 5 pontos percentuais de contatos (`Validacao.modeloAgrega`).

**Amdahl.** O speedup com $n$ threads é

$$S(n) = \frac{T(1)}{T(n)} = \frac{1}{(1 - f) + f/n}$$

em que $T(n)$ é o tempo médio com $n$ threads e $f$ a fração paralelizável da carga. Como
$1/S(n) = 1 - f\,(1 - 1/n)$ é linear em $f$, a fração vem de mínimos quadrados sobre as
configurações medidas:

$$\hat{f} = \frac{\sum_i x_i\left(1 - 1/S_i\right)}{\sum_i x_i^2}, \qquad x_i = 1 - \frac{1}{n_i}$$

com $n_i$ o número de threads e $S_i$ o speedup medido da configuração $i$. A carga é reconciliar e
testar erro grosseiro nas janelas de uma caminhada, repartidas entre as threads; a montagem da lista
e a soma final são a parte serial. Cada configuração roda cinco vezes, depois de uma execução de
aquecimento descartada (compilação JIT). A fração estimada difere entre configurações porque
criar threads custa, os núcleos do celular não são iguais e o aparelho reduz a frequência ao
aquecer.

## 3.8 A IMU inteira: rumo, seta até o SOS e restrição de rumo

Na Apresentação I, o professor perguntou se usávamos só o acelerômetro. Agora a IMU é usada
inteira (D-33). O **acelerômetro** dá o estado de movimento (variância do módulo da aceleração em
1 s acima de 0,15 m²/s⁴), que o aprendizado e o agente usam. O **giroscópio** e o **vetor de
rotação** (fusão do Android de acelerômetro, giroscópio e magnetômetro) dão o rumo do aparelho, que
o GNSS não dá: o GNSS só informa a direção do deslocamento, e só em movimento.

**Seta até o SOS.** O ângulo da seta na tela é

$$\alpha = \beta - (\psi + D), \qquad \beta = \operatorname{atan2}\!\big(\sin\Delta\lambda\,\cos\varphi_2,\ \cos\varphi_1\sin\varphi_2 - \sin\varphi_1\cos\varphi_2\cos\Delta\lambda\big)$$

em que $\beta$ é o azimute de quem está com o celular até quem pediu socorro, $\varphi_1$ e
$\varphi_2$ as latitudes dos dois, $\Delta\lambda$ a diferença de longitude, $\psi$ o rumo magnético
do aparelho (da matriz de rotação, $\psi = \operatorname{atan2}(R_{12}, R_{22})$, com $R$ a matriz de
rotação do sensor) e $D$ a declinação magnética do lugar (modelo geomagnético do Android). Com
$\alpha = 0$ a seta aponta para o topo do aparelho. Funciona parado, porque não depende do GNSS em
movimento.

**Restrição de rumo (D-44).** Entre dois fixos, o quanto o rumo do GNSS girou tem que bater com o
quanto o giroscópio girou:

$$\theta(k+1) - \theta(k) - \Delta\psi_k = 0$$

em que $\theta(k)$ é o rumo do fixo $k$ pelo GNSS e $\Delta\psi_k$ o giro integrado pelo
giroscópio entre os fixos $k$ e $k+1$. A variância do giro vem de uma calibração com o aparelho
parado: o desvio $\sigma_{1\mathrm{s}}$ do incremento de 1 s, sem o viés, e
$\sigma^2_{\Delta\psi} = \sigma_{1\mathrm{s}}^2\,\Delta t$, com $\Delta t$ o intervalo entre os
fixos em segundos (ruído branco integrado). O histograma da calibração é comparado com a curva normal
(seção 4.12). A reconciliação é a da AV1, e o rumo reconciliado substitui o do GNSS na reconciliação
de posição; a seção 4.12 mede se os falsos alarmes nas curvas da AV1 diminuem. Roda no computador,
não no aparelho.

## 3.9 As matrizes da reconciliação num exemplo de três fixos

Esta seção responde à outra pergunta da Apresentação I: o que são as matrizes. Numa janela de três
fixos, cada fixo $k$ traz quatro medidas: posição leste e norte, $p_{E,k}$ e $p_{N,k}$ (m), e
velocidade leste e norte, $v_{E,k}$ e $v_{N,k}$ (m/s). O vetor de medidas tem as 12:

$$\mathbf{y} = \left(p_{E,1},\ p_{N,1},\ v_{E,1},\ v_{N,1},\ p_{E,2},\ \dots,\ v_{N,3}\right)^{\mathsf T}$$

A restrição física da AV1, por eixo, é
$p(k+1) - p(k) - \tfrac{1}{2}\big(v(k) + v(k+1)\big)\Delta t_k = 0$, com $\Delta t_k$ o intervalo
entre os fixos $k$ e $k+1$ em segundos. Com três fixos há duas restrições por eixo, quatro no total.
A matriz $A$ tem **uma linha por restrição e uma coluna por medida**; cada número diz com que peso
aquela medida entra naquela equação:

$$A = \begin{pmatrix}
-1 & 0 & -\tfrac{\Delta t_1}{2} & 0 & 1 & 0 & -\tfrac{\Delta t_1}{2} & 0 & 0 & 0 & 0 & 0\\
0 & -1 & 0 & -\tfrac{\Delta t_1}{2} & 0 & 1 & 0 & -\tfrac{\Delta t_1}{2} & 0 & 0 & 0 & 0\\
0 & 0 & 0 & 0 & -1 & 0 & -\tfrac{\Delta t_2}{2} & 0 & 1 & 0 & -\tfrac{\Delta t_2}{2} & 0\\
0 & 0 & 0 & 0 & 0 & -1 & 0 & -\tfrac{\Delta t_2}{2} & 0 & 1 & 0 & -\tfrac{\Delta t_2}{2}
\end{pmatrix}$$

As quatro primeiras colunas são o fixo 1, as quatro seguintes o fixo 2 e as últimas o fixo 3. A
primeira linha é a restrição leste entre os fixos 1 e 2; o fixo 3 não aparece nela, por isso os
zeros. O resíduo $\mathbf{r} = A\,\mathbf{y}$ tem quatro números: quantos metros cada restrição é
violada pelas medidas brutas.

A matriz de covariância $\Sigma$ (12 × 12) diz quanto confiar em cada medida. Ela é diagonal por
blocos, um bloco 4 × 4 por fixo, porque fixos diferentes têm erros independentes:

$$\Sigma = \begin{pmatrix} \Sigma_1 & 0 & 0\\ 0 & \Sigma_2 & 0\\ 0 & 0 & \Sigma_3 \end{pmatrix}, \qquad
\Sigma_k = \begin{pmatrix} \sigma_{p,k}^2 & 0 & 0 & 0\\ 0 & \sigma_{p,k}^2 & 0 & 0\\ 0 & 0 & \sigma_{EE,k} & \sigma_{EN,k}\\ 0 & 0 & \sigma_{EN,k} & \sigma_{NN,k} \end{pmatrix}$$

em que $\sigma_{p,k}^2 = r_{68,k}^2 / (-2\ln 0{,}32)$ é a variância da posição por eixo, com
$r_{68,k}$ o raio de 68% que o receptor informa, e o bloco de velocidade vem da acurácia da
velocidade e do rumo propagada para leste e norte (AV1, 3.2). Daí saem:

$$V = A\,\Sigma\,A^{\mathsf T}, \qquad \hat{\mathbf{y}} = \mathbf{y} - \Sigma\,A^{\mathsf T}\,V^{-1}\,\mathbf{r}$$

$V$ (4 × 4) é a covariância do resíduo: na diagonal, quanto cada restrição pode ser violada só pelo
ruído; fora dela, a correlação entre restrições que dividem um fixo (a primeira e a terceira linhas
dividem o fixo 2). $V^{-1}\mathbf{r}$ diz quanto cada restrição "puxa"; $A^{\mathsf T}$ leva esse
puxão às medidas que aparecem nela; e $\Sigma$ faz a medida mais incerta mover mais. As medidas
reconciliadas $\hat{\mathbf{y}}$ satisfazem $A\,\hat{\mathbf{y}} = \mathbf{0}$.

Na restrição de rumo (3.8), com três fixos, as medidas são
$\mathbf{y} = (\theta_1, \theta_2, \theta_3, \Delta\psi_1, \Delta\psi_2)^{\mathsf T}$ e

$$A = \begin{pmatrix} -1 & 1 & 0 & -1 & 0\\ 0 & -1 & 1 & 0 & -1 \end{pmatrix}, \qquad
\Sigma = \operatorname{diag}\!\left(\sigma_{\theta,1}^2,\ \sigma_{\theta,2}^2,\ \sigma_{\theta,3}^2,\ \sigma_{1\mathrm{s}}^2\,\Delta t_1,\ \sigma_{1\mathrm{s}}^2\,\Delta t_2\right)$$

com $\sigma_{\theta,k}$ a acurácia do rumo que o receptor informa para o fixo $k$; o resíduo é
reduzido ao intervalo $(-\pi, \pi]$ antes de reconciliar.

**A curva normal.** Se $\Sigma$ estiver certa, o resíduo normalizado de cada medida,
$z_j = a_j / \sqrt{W_{jj}}$, segue a normal padrão, em que $a_j$ é o ajuste da medida $j$ (medida
menos reconciliada) e $W = \Sigma A^{\mathsf T} V^{-1} A \Sigma$ a covariância dos ajustes. É isso
que o histograma da seção 4.13 compara com a curva normal, nas caminhadas reais.

# 4. Evidências

Comandos: `powershell -ExecutionPolicy Bypass -File scripts\av2_evidencias.ps1` roda a suíte e o
`EvidenciasAv2Test`, que lê `docs/evidencias/dados/av2` (estrutura no `LEIAME.md` da pasta) e grava
`docs/evidencias/resultados/av2`; `python scripts/gerar_documentos_av2.py` monta este relatório e os
slides. Coleta: `docs/evidencias/dados/av2/LEIAME.md`.

## 4.1 Telas implementadas

::: lado

<!-- figura: telas/av2_01_agente_json.jpg | Figura 1 — Painel AV2, agente: a decisão com o JSON da chamada de ferramenta e o motor que a tomou. -->

<!-- figura: telas/av2_08_saida_invalida.jpg | Figura 2 — Uma saída inválida do modelo, recusada pelo validador. -->

:::

## 4.2 Saída do comando de teste

<!-- incluir: resultados/av2/testes_unidade.md | resumo -->

## 4.3 Tabela de tarefas e escalonabilidade (capacidade 6)

Uma tabela por aparelho (Andre e Juliano).

_Tabelas e figuras completas, geradas pelo `EvidenciasAv2Test`, no Apêndice A.0._

## 4.4 Padrão recorrente e predição em dados retidos (capacidade 7)

_Tabelas e figuras completas, geradas pelo `EvidenciasAv2Test`, no Apêndice A.1._

A tabela acima é a do celular do Andre; a do Juliano está no Apêndice A.1. Nos dois, o estado ficou
com o mesmo número de valores do primeiro ao último dia. No Andre, a previsão ganhou da linha de base;
no Juliano, perdeu, porque o vizinho que dominava o treino (o LG, em casa) quase não apareceu depois
do corte: o modelo aprendeu uma rotina que mudou (seção 7).

## 4.5 Catálogo, saída inválida, recuo e abstenção (capacidade 8)

_Tabelas e figuras completas, geradas pelo `EvidenciasAv2Test`, no Apêndice A.5._

## 4.6 Ensaio cego: os dois motores nos mesmos dados (capacidade 10)

_Tabelas e figuras completas, geradas pelo `EvidenciasAv2Test`, no Apêndice A.6._

**O modelo agregou alguma coisa?** Não, pelo critério fixado antes da coleta (3.7). Nos mesmos dados
retidos, os dois motores aproveitaram os mesmos contatos, mas o modelo gastou mais energia de rádio,
então a eficiência caiu em vez de subir. O custo foi de segundos de latência por decisão e de saída
inválida na maior parte das chamadas, que terminaram no recuo para as regras. O agente cumpriu o papel dele: nenhuma decisão inválida chegou ao rádio, e o sistema seguiu
pelas regras sempre que o modelo falhou. Um modelo de 1 bilhão de parâmetros, sem ajuste fino, não escolheu o
perfil melhor que as regras.

## 4.7 Registro cifrado e decifrado (capacidade 9)

<!-- incluir: resultados/av2/cap9_cifra.md -->

## 4.8 Frota: deriva medida e evento fundido (capacidade 9)

_Tabelas e figuras completas, geradas pelo `EvidenciasAv2Test`, no Apêndice A.7._

O SOS de 06/12 saiu do celular do Juliano (nó `b4c27c32`), com dois celulares de fora do grupo por
perto. Um deles, um Samsung SM-A256E, recebeu o mesmo SOS duas vezes: direto da origem e, logo
depois, retransmitido pelo nó `f2aa3f2c`, o outro celular. As duas chegadas têm a mesma origem e a
mesma emissão corrigida, e viraram um alerta confirmado por dois caminhos. Do SM-A256E vieram só os
registros de fusão, e o outro receptor ficou indisponível; por isso a tabela de deriva só tem os pares
da coleta de vários dias.

## 4.9 Speedup e fração paralelizável (capacidade 10)

_Tabelas e figuras completas, geradas pelo `EvidenciasAv2Test`, no Apêndice A.8._

## 4.10 Malha térmica, energia, memória e tráfego

A curva da grandeza física (temperatura da bateria) contra o parâmetro que ela reconfigura (perfil
e período do GNSS) está na figura desta seção; a sessão de energia é de 30 min.

_Tabelas e figuras completas, geradas pelo `EvidenciasAv2Test`, no Apêndice A.2._

## 4.11 Classificação TRL, nível a nível

| Nível | Definição | No Rastro | Situação |
|---|---|---|---|
| 1 | Princípios básicos observados | Malha sem infraestrutura, reconciliação sob restrição cinemática, aprendizado em fluxo | atingido |
| 2 | Conceito formulado | Proposta (31/08) e registro de decisões | atingido |
| 3 | Prova de conceito experimental | Testes de unidade de cada capacidade com dados sintéticos e falhas injetadas (4.2) | atingido |
| 4 | Validação em laboratório | Componentes integrados num aplicativo, rodando nos três celulares, com dados reais e falha provocada (4.3 a 4.10) | atingido |
| 5 | Validação em ambiente relevante | O ambiente relevante é uma área sem cobertura, com pessoas a distâncias reais por dias; testamos no campus e na rotina de três pessoas, com cobertura (que o app não usa) | parcial |
| 6 | Demonstração em ambiente relevante | Protótipo do sistema inteiro em campo, com usuários que não são os autores | não atingido |
| 7 | Protótipo em ambiente operacional | Uso por trabalhadores remotos reais | não atingido |
| 8 | Sistema completo e qualificado | Testes de qualificação, vários fabricantes, publicação | não atingido |
| 9 | Sistema comprovado em operação | Uso continuado com resultado medido | não atingido |

**Classificação: TRL 4**, com o nível 5 parcial. Para o 5 faltam: ensaio numa área sem cobertura,
com distâncias reais entre as pessoas, mais aparelhos e fabricantes, e dias seguidos de uso.

## 4.12 IMU: calibração do giroscópio e restrição de rumo

_Tabelas e figuras completas, geradas pelo `EvidenciasAv2Test`, no Apêndice A.3._

## 4.13 Reconciliação contra a curva normal (pergunta da Apresentação I)

_Tabelas e figuras completas, geradas pelo `EvidenciasAv2Test`, no Apêndice A.9._

## 4.14 Requisitos não funcionais

| Requisito | Onde está a evidência |
|---|---|
| Desempenho | latência do ciclo de cada tarefa (4.3) e da decisão (4.5, 4.6) |
| Escalonabilidade | tabela de tarefas com e sem carga, $R_i$ calculado e prazos perdidos (4.3) |
| Energia | ensaio de 30 min: %/h e joules por ciclo estimados (4.10) |
| Aquecimento | malha térmica atuando, com a curva (4.10) |
| Proteção do aparelho | limites de temperatura, bateria e núcleos configuráveis no painel; inferência pausada e retomada (3.4, 4.10) |
| Segurança | cifra autenticada, IV variável, chave no Keystore (4.7, Apêndice B) |
| Privacidade | tráfego IP do aplicativo medido (4.10); o modelo de ameaça diz o que sai e por quê (Apêndice B) |
| Degradação graciosa | modelo desligado em execução, sistema segue pelas regras (4.1, 4.5) |
| Memória | aprendizado com 434 valores do começo ao fim (4.4); memória do app ao longo da sessão (4.10) |
| Confiabilidade | sementes fixas nos testes e no ensaio sintético; falhas injetadas (saída inválida, tempo, percepção sem evidência) (4.2, 4.5) |
| Observabilidade | painel AV2 com o estado de cada capacidade (4.1) e registros locais |
| Portabilidade | minSdk 26; roda no emulador sem o modelo, com o agente pelo `RuleEngine` (roteiro, 5.1) |

# 5. Integração

O projeto é independente: não consumimos código de outras duplas. Usamos bibliotecas externas: o
LiteRT-LM (Google) para o modelo local, o Nearby Connections (Google Play Services) para a malha, o
Tink para o chat e o MapLibre com os mapas do OpenFreeMap. Não há fakes em uso no aplicativo. Nos
testes, a malha roda sobre transportes em memória, e as capacidades 6 a 10 têm um gerador de rotina
sintética com semente (`SinteticoAv2`) só para os testes de unidade; as evidências da seção 4 vêm
dos registros reais. A única discrepância foi de versão: o LiteRT-LM 0.19.1 traz uma biblioteca
padrão do Kotlin mais nova que o compilador embutido no plugin Android, resolvida pela D-38.

# 6. Autoria por integrante

Pelo `git log --format="%h %an <%ae> %s"` do ramo `origin/joao`, de 09/11 a 06/12: João Paulo Silva é
autor de 26 commits, todos com Juliano Cesar Ferreira Ramos e Andre Bueno Ocanha como coautores
(`Co-authored-by` com o e-mail @estudante.ufla.br de cada um); Juliano é autor de mais 5. O ramo vai
para a `main` por pull request revisada por outro integrante, com merge commit.

## 6.1 João Paulo Silva

Capacidades 6 a 10 no pacote `av2` (seção 2): medidores e escalonabilidade (`8e9326b`), aprendizado
online (`a058bcd`), agente, validador e abstenção (`854c1f1`), motor com o modelo local (`8e35ec6`,
`e325528`), cifra, relógio e SOS fundido (`c018c8c`), malha térmica, seta e posição do SOS
(`0e31cd3`), ensaio cego e Amdahl (`375cf94`), restrição de rumo (`92d5d15`), testes (`4ce5c4e`),
integração no serviço, no rádio e no painel (`abf5615`, `cf3fae8`, `7bb2b57`), gerador de evidências
(`0512374`), integração contínua (`bdd1e36`), decisões D-33 a D-44 (`5cf053e`), a grade de liberação
(`db9c763`), os dados, as evidências, o relatório e os slides (`674fccd` a `e8ec828`).

## 6.2 Juliano Cesar Ferreira Ramos

Mapa da malha (D-45): `PosicoesDiretas`, `PreferenciasPosicaoMalha` e `MapaRastro` (`dd4f286`),
`PosicoesPorMalha` e `ChavePosicaoMalha` (`27b3cd3`), tamanho dos marcadores (`7f351bb`), com o teste
instrumentado `PosicaoMalhaDeviceTest`; reconexão automática do Nearby, `PoliticaReconexao` e
`NearbyTransport` (`222d799`); captura de tela no chat e na custódia (`8359fea`). Coautor dos 26
commits da seção 6.1; os registros do celular dele e do LG estão em `6640c4e`.

## 6.3 Andre Bueno Ocanha

Coautor dos 26 commits da seção 6.1, escrevendo e conferindo o código e os testes das capacidades 6 a
10 com João Paulo Silva. Os registros do celular dele (coleta, janelas de 60 s, speedup e calibração
do giroscópio) estão em `6640c4e`.

# 7. Limitações

- **O cancelamento depende do motor nativo.** Desde a revisão de 28/11 (D-35), estourar o orçamento
  chama `cancelProcess()` da conversa do LiteRT-LM; enquanto a chamada nativa não para, os ciclos
  seguintes registram "modelo ocupado" e seguem pelas regras (roteiro, 6.4).
- **O prefill não é medido separado.** A latência medida é a da decisão inteira (prefill e geração);
  sem a resposta em fluxo, não separamos o tempo até o primeiro token.
- **Abstenção por limiar, não conforme.** Não há garantia de cobertura (3.3).
- **Speedup da reconciliação, não da inferência.** A API do LiteRT-LM não expõe o número de threads,
  e por isso o limite de núcleos do painel não se aplica à inferência (D-37).
- **O Android não é tempo real.** O CFS não usa prioridade fixa e o aparelho tem vários núcleos: a
  análise de 3.1 é um modelo, verificado pelos prazos perdidos medidos. O trabalho da interface na
  thread principal, que divide a thread com o GNSS e a presença, não é medido.
- **O ensaio cego estima a descoberta.** Os contatos aproveitados vêm de um modelo de descoberta
  proporcional à busca, não do rádio real; a energia do ensaio é a do rádio, relativa, sem a da
  inferência (essa aparece na latência e na potência de 4.10).
- **Poucos dados.** Oito dias (28/11 a 05/12), duas pessoas carregando três aparelhos (o LG antigo
  ficou com o Juliano); "contato" é ter um vizinho do Rastro conectado, o que só acontece entre os
  integrantes.
- **SOS sem assinatura.** A fusão confia no que a origem diz de si; o relógio só é corrigido quando a
  origem é vizinha direta (Apêndice B).
- **Rumo.** A restrição supõe o celular parado em relação ao corpo; a variância do giro vem de
  calibração parada, sem o erro de fator de escala em movimento; roda só no computador.
- **Energia.** A potência é a do aparelho inteiro, e a bateria em % tem resolução de 1%.
- **Temperatura.** É a da bateria; a do processador não é exposta sem privilégio.
- **Mapas.** Os blocos do mapa vêm da internet e revelam a região vista (Apêndice B).
- **Chave presa ao aparelho.** Desinstalar o aplicativo apaga a chave, e os registros cifrados
  ficam ilegíveis.
- **Rotina que muda.** No celular do Juliano, o vizinho mais frequente do treino era o LG, em casa;
  depois do corte ele ficou quase sempre desligado, e a previsão perdeu para a linha de base
  (Apêndice A.1). Com memória constante e esquecimento lento ($\eta_{\min} = 0{,}05$, em que
  $\eta_{\min}$ é o menor passo de atualização da probabilidade), o modelo demora a acompanhar uma
  rotina que mudou.
- **Suspensão do aparelho numa sessão longa.** As tarefas de taxa fixa contam a liberação nominal
  com `SystemClock.elapsedRealtimeNanos()`, que continua andando com o aparelho suspenso, mas o
  executor agenda pelo `System.nanoTime()`, que para: cada suspensão soma um atraso falso que não
  sai mais, e uma suspensão no meio de uma execução infla o C medido. Por isso a tabela da semana
  fica só no registro bruto e a de 4.3 vem das janelas de 60 s. A correção é usar o relógio do
  executor na grade de liberação.
- **Relógio de parede.** A diferença entre nós usa `System.currentTimeMillis()`, que o Android corrige
  pela rede quando há sinal: a deriva medida (4.8) inclui essas correções, e não só a do oscilador.
- **Sem caminhada.** A coleta foi de rotina, sem trecho de GNSS a 1 s em movimento: a restrição de
  rumo não foi avaliada em movimento, e o LG não tem giroscópio. A calibração parada do giroscópio
  (4.12) foi feita só no celular do Andre.
- **Modelo em um aparelho.** Só o celular do Juliano tem o arquivo do modelo; o ensaio cego roda nele.

# 8. Declaração de uso de IA

**Ferramenta.** Claude (Anthropic), de 09/11 a 06/12/2026, a pedido de João Paulo Silva.

**Em que partes.** O plano da AV2; todo o código das capacidades 6 a 10, da malha térmica, da seta e
da restrição de rumo (seção 2); as mudanças no serviço, no transporte e nas telas; os testes de
unidade; o gerador de evidências; os scripts; as decisões D-33 a D-44; o adendo da proposta; o modelo
de ameaça; o rascunho deste relatório, dos slides e do e-mail. O assistente compilou e rodou os testes
puros na JVM do ambiente dele e, com permissão, usou o Android Studio no computador de João Paulo
Silva para compilar o aplicativo e rodar a suíte inteira. Ele não teve acesso aos celulares; os
números da seção 4 vêm dos registros reais, pelo `EvidenciasAv2Test`.

**O que cada integrante verificou por conta própria.** Juliano rodou no celular dele o ensaio cego,
as janelas de 60 s, o speedup e o SOS com três aparelhos, e conferiu os resultados na tela. Andre
rodou no celular dele as janelas de 60 s, o speedup e a calibração do giroscópio. João Paulo Silva
acompanhou no computador dele a geração das evidências (`scripts\av2_evidencias.ps1`, 233 testes, 0
falhas) e revisou o relatório e os slides.

# 9. Leitura em camadas

Usamos a Figura 13 do roteiro (de Miranda Neto, 2026b, como resumida no Anexo G) para dizer o que o
Rastro toma e onde depende de outros.

| Camada | No Rastro |
|---|---|
| L7 Regime transfronteiriço | Fora do escopo. |
| L6 Confiança institucional | Substrato parcial: o alerta tem proveniência (origem, caminhos, relógio corrigido), as decisões ficam registradas com a saída bruta do motor, e há abstenção. A confiança em si não se constrói num semestre. |
| L5 Hipótese e julgamento | Fora do software: o critério de "o modelo agregou" foi escrito por nós antes da coleta. |
| L4 Recuperação e síntese | Toma em parte: lugares e encontros aprendidos no aparelho. O modelo não aprende nada; o conhecimento do domínio está nas regras e no prompt. |
| L3 Inferência | Toma integralmente: o modelo roda no processador do celular, sem conta, sem nuvem e sem interface externa. |
| L2 Modelos fundacionais | Usa, não produz: pesos abertos baixados prontos, sem pós-treinamento nosso. |
| L1 Computação e corpora | Dependência de gênese: celulares, chips e os dados de treino do modelo são de outros. |

**A cascata (Figura 14 do roteiro).**

| Degrau | Paper (Apêndice A.4) | Rastro |
|---|---|---|
| 1 | Inferência local | `RuleEngine` ou modelo local, no aparelho, com orçamento de 8 s |
| 2 | Malha de pares | Só em parte: os nós trocam SOS e relógio pela malha, mas o agente não consulta o que os vizinhos aprenderam |
| 3 | Internet | Removido das decisões: o dado é rastro de uma pessoa identificável |
| 4 | Abstenção | `declarar_evidencia_insuficiente`, com perfil seguro |

**Onde ficamos aquém do Anexo G.** Abstenção por limiar, sem a cobertura da predição conforme; sem
consulta ao conhecimento dos pares; sem cache semântico. E há dependências que as sete camadas não
mostram: a malha depende do Google Play Services (o Nearby é fechado), e o mapa baixa blocos da
internet. Trocar o modelo é uma linha no painel; trocar o Nearby seria reescrever o transporte.

**Onde discordamos do paper.** Num sistema de conhecimento, abster-se é não responder, e o paper
trata "não saber" como resposta válida e segura (seção 7 e Apêndice A.7, conforme o Anexo G.8 do
roteiro). Numa malha fechada, não existe "não agir": o rádio continua em algum perfil, e cada perfil
tem custo físico (bateria) e risco (contato perdido). Por isso a nossa abstenção precisa de um
perfil seguro, escolhido por nós, e a taxa de abstenção é uma das métricas do ensaio cego, não uma
virtude. A garantia de cobertura da predição conforme limita quantas vezes a resposta erra, não o
custo do que acontece quando o sistema se abstém. Não usamos as figuras 7, 8, 9, 14 e 16 do paper,
que são simulações com parâmetros sintéticos (roteiro, G.6); nenhum número deste relatório vem delas.

# Referências

AMDAHL, G. M. Validity of the single processor approach to achieving large scale computing
capabilities. AFIPS Spring Joint Computer Conference, 1967.

ANGELOPOULOS, A. N.; BATES, S. A Gentle Introduction to Conformal Prediction and Distribution-Free
Uncertainty Quantification. arXiv:2107.07511, 2021.

BRIER, G. W. Verification of forecasts expressed in terms of probability. Monthly Weather Review,
v. 78, n. 1, 1950.

BURNS, A.; WELLINGS, A. Real-Time Systems and Programming Languages. 4. ed. Addison-Wesley, 2009.

CASTRO, M.; LISKOV, B. Practical Byzantine Fault Tolerance. OSDI, 1999.

DE MIRANDA NETO, A. Central Brains and the Decentralization Frontier. Universidade Federal de
Lavras, 2026b. Working draft.

DWORKIN, M. Recommendation for Block Cipher Modes of Operation: Galois/Counter Mode (GCM) and GMAC.
NIST SP 800-38D, 2007.

HARTIGAN, J. A. Clustering Algorithms. Wiley, 1975.

LIU, C. L.; LAYLAND, J. W. Scheduling Algorithms for Multiprogramming in a Hard-Real-Time
Environment. Journal of the ACM, v. 20, n. 1, 1973.

MILLS, D. et al. Network Time Protocol Version 4: Protocol and Algorithms Specification. RFC 5905,
2010.

NARASIMHAN, S.; JORDACHE, C. Data Reconciliation and Gross Error Detection. Gulf Publishing, 2000.

# Apêndice A — Tabelas completas por aparelho

## A.0 Tarefas e escalonabilidade

<!-- incluir: resultados/av2/cap6_tarefas_*.md -->

## A.1 Aprendizado e predição

<!-- incluir: resultados/av2/cap7_*.md -->

## A.2 Malha térmica, energia, memória e tráfego

<!-- incluir: resultados/av2/rnf_*.md -->

## A.3 IMU

<!-- incluir: resultados/av2/imu_rumo_*.md -->

## A.4 Testes de unidade, por classe

<!-- incluir: resultados/av2/testes_unidade.md -->

## A.5 Agente (capacidade 8)

<!-- incluir: resultados/av2/cap8_agente.md -->

## A.6 Ensaio cego (capacidade 10)

<!-- incluir: resultados/av2/cap10_ensaio_cego.md -->

## A.7 Frota (capacidade 9)

<!-- incluir: resultados/av2/cap9_frota.md -->

## A.8 Speedup (capacidade 10)

<!-- incluir: resultados/av2/cap10_speedup.md -->

## A.9 Reconciliação contra a curva normal

<!-- incluir: resultados/av2/reconciliacao_normal.md -->

# Apêndice B — Modelo de ameaça

<!-- incluir: ../AMEACAS.md -->
