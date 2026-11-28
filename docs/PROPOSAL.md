# Proposta de trabalho — Grupo Rastro
- **Integrantes:** Juliano Cesar Ferreira Ramos, Andre Bueno Ocanha, João Paulo Silva
- **Data:** 30/08/2026
- **Domínio escolhido:** Segurança ciberfísica e comunicação descentralizada de trabalhadores remotos (Malha Mesh Otimizada por IA de Borda).

## 1. O problema
Trabalhadores em áreas remotas operam sem cobertura de redes móveis. Em caso de acidentes, pedidos de socorro dependem de rádios caros ou hardwares de satélite de acionamento manual (inúteis se a vítima estiver inconsciente). O diferencial técnico desta proposta é eliminar a dependência de infraestrutura externa criando uma rede mesh 100% offline (via conexões Ad-Hoc nativas) capaz de repassar o alerta entre dispositivos. Como o grande gargalo de redes descentralizadas é o esgotamento da bateria ao manter o rádio ativo, o sistema tratará o smartphone como uma planta física: uma IA de borda gerenciará dinamicamente a taxa de busca da rede cruzando dados de velocidade, bateria e isolamento para otimizar energia sem perder pacotes críticos de SOS.

## 2. O que é observado
- **Ativo ou processo:** Trabalhador em deslocamento em terreno remoto, interagindo com outros nós móveis.
- **Grandeza física medida:** Aceleração (3 eixos, m/s²) e Atitude (inclinação) para detecção determinística de queda, além de Posição/Velocidade (GNSS) para controle da malha de rede.
- **Sensor e origem da incerteza:** Acelerômetro e Giroscópio IMU (ruído de hardware e viés de integração) e GNSS (acurácia de posição e velocidade reportadas pelo sensor).
- **Período de amostragem pretendido e prazo associado:** Para a entrega S2, acelerômetro solicitado a 50 Hz (20 ms), com frequência efetiva medida pelos timestamps monotônicos. O período solicitado não é uma garantia de prazo do Android; atuador do rádio Wi-Fi reconfigurado dinamicamente na ordem de segundos.

### Recorte de implementação — S2 (22/09/2026)

Prioridade acordada: validar comunicação offline antes de refinar detecção de quedas.
A implementação S2 oferece aquisição IMU enquanto a tela está visível, buffer circular
protegido, covariância GNSS e demonstração Wi-Fi Direct/TCP com SOS manual e confirmação
entre **dois aparelhos**. O protocolo prepara identificadores e limite de saltos, mas
não implementa retransmissão. Comunicação direta não comprova a malha multi-hop.

O contrato de incerteza não foi dispensado: a API padrão do acelerômetro só reporta
qualidade categórica, sem sigma por eixo. O estado indisponível é explícito; eventual
calibração experimental exige alinhamento com o docente. Nenhuma variância é inventada.
Filtro de erro grosseiro, reconciliação de resíduos, foreground service, persistência
cifrada, IA e ensaio com três nós permanecem próximos incrementos das dez capacidades.
Roteiro, limitações e evidências: [README_Semana2.md](README_Semana2.md).

### Recorte de implementação — S3 (24/09/2026)

O transporte Wi-Fi Direct/TCP da prova S2 foi substituído por Nearby Connections
com `P2P_CLUSTER`. Cada nó anuncia e descobre simultaneamente, solicita conexões
automaticamente por uma regra determinística e mantém múltiplos vizinhos. Sobre os
enlaces diretos, `MeshRouter` implementa flooding de mensagens pequenas, TTL,
deduplicação e confirmação destinada à origem. Um serviço de primeiro plano mantém
rede e IMU ativas fora da tela.

Para o protótipo acadêmico, conexões com o mesmo `serviceId` são aceitas sem conferir
os dígitos de autenticação. Isso é uma limitação de segurança deliberada, não um
cumprimento da capacidade 9. Nearby fornece enlaces criptografados, mas autenticação
de nós, cifragem de dados em repouso e identidade ponta a ponta continuam futuras.
A lógica foi validada na JVM; descoberta e multi-hop ainda dependem de ensaio físico
com três aparelhos. Detalhes em [README_Semana3.md](README_Semana3.md).

## 3. Mapeamento das dez capacidades

| # | Capacidade | O que significa no nosso domínio | Teste de aceitação |
|---|---|---|---|
| 1 | Domínio, contratos e estruturas | Estruturas imutáveis para Posição, IMURead (Aceleração e Atitude) e Trajeto da rede. Validação de acurácia e restrições temporais. | O modelo rejeita construtores com acurácia inválida e devolve o histórico cinemático em tempo linear O(n). |
| 2 | Incerteza e reconciliação | Covariância oriunda da acurácia do GPS/IMU. Filtro de erro grosseiro para descartar saltos irreais de posição. | Resíduo cinemático diminui em 3 janelas de testes. O sistema detecta falha injetada no GNSS isolando a medição. |
| 3 | Concorrência e região crítica | Buffer circular conectando a aquisição de tempo real com o serviço em background que administra os pacotes mesh. | 10 execuções do teste de corrida (multithread) sem falha, provando que o buffer sempre retorna cópias defensivas. |
| 4 | Aquisição periódica em tempo real | *Foreground Service* sobrevivendo ao modo *Doze* do sistema operacional para monitorar a aceleração ininterruptamente. | Ao vivo: 30 min de aquisição sob tela bloqueada, validando a persistência do monitoramento. |
| 5 | Ensaio reprodutível e injeção de falhas | Gravação offline de perfis de caminhada variados e reprodução determinística para simular perdas de pacotes na malha. | Tabela documentando o ponto exato em que a taxa de ruído ou perda de pacotes colapsa o envio do SOS. |
| 6 | Instrumentação e escalonabilidade | Medição do tempo de CPU consumido pelo serviço de detecção e pelo reconfigurador de rádio. | Tabela com tempo medido, jitter e prazo. Conclusão matemática via *Rate Monotonic* de que as malhas não perdem o deadline. |
| 7 | Aprendizado online sob memória constante | IA aprende o padrão de velocidade, encontros de rede e consumo de bateria (estado de isolamento do usuário). | O modelo prevê a janela ideal de conexão em dados retidos, respeitando os limites da RAM (memória constante). |
| 8 | Agente e modelo substituível | IA avalia cinemática/bateria e usa a ferramenta de reconfigurar a rede para alterar o rádio (ação em malha fechada). | *Degradação graciosa*: Se o modelo for removido, o `RuleEngine` fixa a busca da rede em 10s e emite o SOS baseado em cinemática pura (pico de aceleração seguido de atitude horizontal). |
| 9 | Criptografia e frota multi-nó | Cifragem local de SOS via AES-GCM (chaves no *Keystore*). Sincronização temporal entre aparelhos para alinhar as janelas de escuta do rádio (*duty cycle*). | 2 ou mais aparelhos reconciliam a deriva do relógio e fundem o recebimento do mesmo SOS em alerta único. |
| 10| Validação cega, TRL e Lei de Amdahl | Medir a diferença de sucesso na entrega de pacotes e consumo energético entre a IA dinâmica e o `RuleEngine` estático. | Ensaio cego reportando a fração paralelizável (*speedup* de Amdahl em 5 repetições) da inferência e a viabilidade do TRL. |

## 4. Dados
- **Como serão obtidos:** Simulações com os celulares dos integrantes em velocidades distintas (a pé, correndo, em veículo) para capturar o tempo real de contato da rede mesh e leituras de acelerômetro simulando quedas.
- **Quantos dias:** 5 a 7 dias de coletas físicas cruzadas.
- **Congelamento:** Uma porção das coletas de rede e cinemática (último dia) ficará isolada no repositório para evitar *data leakage* (vazamento de dados) nos testes da Camada 7.

## 5. Riscos e Desafios de Engenharia
A complexidade reside em balancear estabilidade offline com física de redes (Descoberta vs. Energia):

| Risco | Probabilidade | Plano B / Mitigação Ciberfísica |
|---|---|---|
| Otimizar bateria falhar na entrega do SOS (janela de escuta do celular seguro ser maior que o tempo de contato físico do resgate). | Alta | A taxa de busca da rede não é fixa; o Agente a calcula com base na velocidade relativa (GNSS). Maior velocidade = taxa de busca maior. Acidentados transmitem em *broadcast* contínuo. |
| O sistema operacional (Xiaomi, Motorola) derrubar o *Foreground Service* ou bloquear o Wi-Fi Direct em segundo plano. | Alta | Empregar rede HTTP nativa ponta-a-ponta (NodeServer) sob `foregroundServiceType` declarado e validar nos aparelhos de Android mais "puro" da equipe. |
| Tempo de *prefill* do modelo LLM estourar a janela de malha crítica do acelerômetro. | Média | Isolar a predição da rede mesh em thread separada do núcleo de tempo real e depender do *RuleEngine* para a detecção de queda em milissegundos. |

## Adendo da AV2 — 19/11/2026

Redigido com assistente de IA a partir das decisões D-33 a D-44 (`DECISIONS.md`); vale depois de
confirmado pelos três integrantes. O texto acima continua sendo a proposta aprovada; este adendo
diz o que mudou na implementação e por quê.

**Grandeza física.** A IMU passa a ser usada inteira (D-33): o acelerômetro dá o estado de
movimento; o giroscópio e o vetor de rotação dão o rumo do aparelho, que o GNSS não dá. A detecção
de queda por pico de aceleração e atitude saiu do escopo (D-21), e com ela o SOS por cinemática pura
previsto na capacidade 8.

**Mapeamento das capacidades 6 a 10, como implementado.**

| # | O que significa no nosso domínio | Teste de aceitação | Onde está a evidência |
|---|---|---|---|
| 6 | Dez tarefas periódicas medidas no aparelho: acelerômetro e giroscópio (20 ms), consumidor IMU, registro e fixo GNSS (1 s), presença (5 s), controle térmico (10 s), agente e relógio da frota (30 s) e aprendizado (60 s) | Cᵢ medido com dispersão, Rᵢ calculado por Rate Monotonic, prazos perdidos contados, sem e com carga concorrente | `resultados/av2/cap6_tarefas_*.md` |
| 7 | Aprender onde e quando o nó encontra outros nós: lugares por agrupamento incremental e probabilidade de contato por lugar, faixa de 4 h e tipo de dia, em memória constante | Brier skill score da previsão nos dias retidos, depois da data de corte | `resultados/av2/cap7_*.md` |
| 8 | O agente escolhe o perfil do rádio (busca e GNSS) pelas ferramentas do catálogo; o `RuleEngine` tem quatro saídas; o modelo local fica atrás da interface `Motor` | Orçamento de 8 s, saída validada, abstenção acionada, modelo desligado em execução sem o sistema parar | `resultados/av2/cap8_agente.md` e a demonstração |
| 9 | Registros com posição cifrados com AES-256-GCM e chave no Keystore; diferença de relógio medida entre vizinhos; o mesmo SOS chegando por vários caminhos vira um alerta | IV diferente a cada linha, registro cifrado e decifrado, deriva medida, SOS fundido entre três aparelhos | `resultados/av2/cap9_*.md`, `AMEACAS.md` |
| 10 | Ensaio cego dos dois motores sobre os dias retidos; speedup da reconciliação de 1 a 8 threads; TRL | Quatro métricas nos dois motores, cinco repetições por configuração, TRL justificado nível a nível | `resultados/av2/cap10_*.md` e o relatório |

**O que mudou em relação à proposta.**

- Capacidade 8: o `RuleEngine` não fixa a busca em 10 s; ele escolhe entre três perfis pela
  previsão de contato, movimento, bateria e temperatura, e se abstém quando a evidência é fraca
  (D-35).
- Capacidade 9: não foi preciso alinhar as janelas de escuta pelos relógios. Só a descoberta entra
  em ciclo; o anúncio fica sempre ligado, então quem procura encontra quem anuncia a qualquer
  momento. A diferença de relógio medida serve à fusão do SOS (D-36).
- Capacidade 10: o speedup medido é o da reconciliação, não o da inferência, porque o LiteRT-LM não
  expõe o número de threads (D-37).
- Dados: seis dias de coleta nos três aparelhos (28/11 a 03/12), com 28/11 a 01/12 para treino e
  02 e 03/12 retidos; a data de corte é comitada em `docs/evidencias/dados/av2/corte.txt` antes da
  avaliação (D-34). A proposta previa isolar só o último dia.

## Parecer do docente
- [ ] Aprovada
- [ ] Aprovada com ressalva
- [ ] A refazer
- **Observações:**
