# Modelo de ameaça do Rastro (AV2, capacidade 9)

Rascunho de 19/11/2026, redigido com assistente de IA a partir do código; o grupo confere antes da entrega.
Decisões relacionadas: D-03, D-25, D-34 e D-36.

## 1. O que protegemos

| Ativo | Onde fica | Por que importa |
|---|---|---|
| Rastro de deslocamento (fixos GNSS, um por segundo) | `registros/gnss_*.csv.cif` | Dado pessoal sob a LGPD: revela casa, trabalho e rotina. |
| Observações do aprendizado (posição por minuto, vizinhos, bateria) | `registros/observacoes_*.csv.cif` | O mesmo rastro, mais com quem a pessoa esteve. |
| O que foi aprendido (lugares e horários de encontro) | `files/aprendizado.cif` | Resume a rotina inteira em poucos KiB. |
| Origem e rotação do plano anônimo | preferências, cifradas | Com elas, as observações voltam a latitude e longitude. |
| Registro de SOS fundidos (quem pediu socorro, quando, por onde chegou) | `registros/fusao_*.csv.cif` | Evento de segurança de uma pessoa identificável. |
| Conversas | banco `rastro-chat.db`: corpo das mensagens cifrado com AES-GCM do Keystore (alias `rastro.chat.v1`, D-03); em trânsito, HPKE e assinatura ECDSA (Tink) | Conteúdo privado. |
| Chave dos registros | AndroidKeyStore, alias `rastro.registros.v1` | Quem tem a chave lê tudo acima. |

## 2. Quem pode atacar e o que conseguimos impedir

| Adversário | O que ele consegue | O que o Rastro faz | Resíduo |
|---|---|---|---|
| Quem copia os arquivos do aparelho (USB, adb, app com acesso à pasta) | Ler `Android/data/com.example.rastro/files` | Registros com posição cifrados linha a linha com AES-256-GCM; chave no Keystore, não exportável, usada só dentro dele. Sem a chave, o arquivo é ruído; uma linha alterada ou trocada de arquivo não decifra (etiqueta GCM com o nome do arquivo como dado autenticado). | Os registros sem posição ficam em claro (seção 3). |
| Quem tem o aparelho desbloqueado nas mãos | Abrir o app e usar a chave por ele | Nada impede: a exportação em claro é um botão do painel. | Fora do nosso alcance; dependemos da tela de bloqueio do Android. |
| Vizinho da malha (nó honesto ou curioso) | Receber e repassar SOS e presença | O SOS é feito para ser lido por quem puder ajudar: vai com nome e posição em claro dentro do enlace (o Nearby cifra o enlace, mas cada nó lê o que repassa). O chat é cifrado de ponta a ponta (HPKE + ECDSA, Tink). | Qualquer nó vê quem pediu socorro e onde. É o objetivo do SOS, e está dito na tela. |
| Nó malicioso | Forjar um SOS em nome de outro, mentir o próprio relógio | A fusão agrupa por origem e janela de 2 min; a diferença de relógio é medida, não declarada. | O SOS não é assinado: um nó pode forjar a origem. Não há consenso bizantino (Anexo G.5 do roteiro); a fusão confia no que a origem diz de si. |
| Rede IP / servidor | Ver o que o app envia pela internet | Nenhum dado pessoal sai por IP: a malha é Nearby (Bluetooth e Wi-Fi direto), o modelo roda no aparelho, e o `controle_*.csv` mede os bytes IP do app. | Os mapas baixam blocos de `tiles.openfreemap.org`: o pedido revela a REGIÃO que o mapa mostra (não a posição exata). Mitigação: baixar a região offline antes e usar o modo avião com Bluetooth e Wi-Fi ligados. |
| Google Play Services | Executa o Nearby | Fora do nosso controle. | Dependência fechada na camada de transporte (ver a leitura em camadas do relatório). |

## 3. O que fica em claro no armazenamento, e por quê

| Arquivo | Conteúdo | Por que em claro |
|---|---|---|
| `aquisicao_*.csv` | contagem e taxa da IMU, bateria, temperatura, se a tela estava ligada | Sem posição e sem identidade; é a evidência da capacidade 4 e precisa ser lida por adb na demonstração. |
| `giro_*.csv` | giro acumulado e rumo magnético do aparelho | Sem posição: diz para onde o aparelho apontava, não onde estava. |
| `controle_*.csv` | temperatura, bateria, perfil do rádio, memória, bytes de rede | Sem posição e sem identidade. |
| `decisoes_*.csv`, `ensaio_cego_*` | percepção do agente (movimento, bateria, probabilidade de contato), chamada escolhida | Sem posição; a probabilidade de contato é agregada. |
| `tarefas_*.csv`, `speedup_*.csv` | tempos de execução | Sem dado pessoal. |
| `relogio_*.csv` | 8 primeiros caracteres do identificador do vizinho, diferença de relógio | Pseudônimo de nó, sem posição nem conteúdo. |
| `registros/exportados/*` | registros decifrados para análise | Ato deliberado no painel, com aviso; apagar logo depois de copiar ("Apagar exportados"). |

## 4. Decisões de cifra

- **AES-256-GCM** (cifra autenticada): confidencialidade e integridade num só passo.
- **IV de 12 bytes novo a cada linha**, sorteado pelo próprio Keystore (ele recusa IV escolhido pelo app). Repetir o IV com a mesma chave em GCM revela o XOR de duas linhas e permite forjar a etiqueta; o teste `CofreTest` cifra 1000 vezes a mesma linha e confere que nenhum IV se repete.
- **Linha a linha**: o registro cresce um fixo por segundo; cifrar o arquivo inteiro exigiria reescrevê-lo a cada fixo. Custo: 28 bytes por linha (IV e etiqueta) mais o Base64.
- **Nome do arquivo como dado autenticado (AAD)**: uma linha copiada para outro arquivo não decifra.
- **Chave não exportável**: se o app for desinstalado, a chave some e os `.cif` ficam ilegíveis. Antes de desinstalar, exportar.

## 5. LGPD

Base: consentimento dos próprios integrantes, que são os titulares dos dados coletados. Finalidade: avaliar o sistema na disciplina. Minimização: o aprendizado usa uma posição por minuto, num plano anônimo. Publicação no repositório público: só observações no plano anônimo, registros sem posição e caminhadas feitas no campus (como na AV1, D-25).

O plano anônimo esconde onde a pessoa está, não a forma dos trajetos: a rotação e a translação preservam as distâncias, e com muitos dias a forma de um trajeto repetido pode ser casada com um mapa. É um risco residual que aceitamos porque os titulares são os próprios integrantes; para dados de terceiros, seria preciso mais (por exemplo, publicar só os lugares e as probabilidades aprendidas, sem as observações).
