# Melhorias 04 — Dispositivos da malha no mapa

**Status:** etapas 1 e 2 implementadas. A validação física da rota de dois saltos ainda precisa de três aparelhos com a versão atual.

## Objetivo e escopo

Mostrar no mapa da tela principal a última posição recente recebida de outros aparelhos que estejam usando o Rastro. O primeiro incremento cobre vizinhos conectados diretamente. O segundo cobre aparelhos alcançáveis por intermediários enquanto houver uma rota ativa. As coordenadas trafegam pelo Nearby sem internet. Para ver o fundo do mapa sem internet, o usuário pode preparar a região offline antes de sair.

A posição vem da localização informada pelo Android do próprio aparelho remoto. A descoberta Nearby, a qualidade do enlace e o alcance estimado do rádio não permitem deduzir coordenadas. A feature é um acompanhamento por atualizações periódicas, com atrasos possíveis por causa do GPS, das permissões, do modo de aquisição e do enlace.

## Compartilhamento e privacidade

- Adicionar **Configurações → Compartilhar minha posição na malha**, **ativado por padrão** em instalações novas e na primeira atualização que introduzir a opção. Uma escolha anterior, inclusive desligada, deve ser respeitada ao reiniciar ou atualizar o app.
- Informar no fluxo de ativação do Rastro, antes do primeiro envio, que a opção vem ligada, quem pode receber a posição e onde desligá-la. Em uma atualização com o serviço já ativo, exibir o aviso antes de iniciar a transmissão desta feature. Mostrar também um indicador de compartilhamento no app.
- Enviar somente enquanto o Rastro estiver ativo, a opção estiver ligada e houver uma leitura recente permitida pelo Android. Usar as permissões e a aquisição já existentes. Caso o app receba apenas localização aproximada, compartilhar somente a precisão disponibilizada pelo sistema. A opção não substitui a permissão do Android.
- No primeiro incremento, vizinhos diretos com uma versão compatível podem receber a posição sem cadastro por QR Code. Desligar a transmissão local não impede receber posições de outros participantes.
- Ao desligar a opção, interromper o envio imediatamente e, quando houver enlace, emitir um aviso para retirar o marcador remoto. Se o aviso não chegar, o marcador some por expiração ou desconexão. O app não pode apagar dados que outro aparelho já recebeu ou copiou.
- Manter apenas a posição mais recente de cada nó em memória. Não guardar trilha, nem incluir as posições recebidas nos CSVs da AV1/AV2, no histórico ou na fila dos portadores.
- O padrão ligado cobre o compartilhamento **direto e por intermediários**. O primeiro envio por intermediários depende do aviso sobre quem pode receber as coordenadas. A escolha de desligar é preservada. O repasse é aberto aos nós compatíveis dentro do limite de saltos. Compartilhar só com contatos escolhidos permanece uma evolução possível.

## Etapa 1 — Vizinhos diretos

| Componente | Mudança proposta |
| --- | --- |
| Protocolo e `NearbyTransport` | Criar um quadro versionado de posição, separado de presença, SOS e chat. Enviar apenas pelo enlace direto, com um caminho de recebimento que não passe pelo reenvio automático do roteador. Manter o protocolo atual de presença para pares antigos. |
| `RastroService` e `EstadoRastro` | Reaproveitar a leitura local que o serviço já possui. Enviar a posição e o aviso de retirada. Validar os quadros recebidos, manter um estado por UUID, publicar as mudanças para o mapa e eliminar entradas ao desconectar, desativar o Rastro ou expirar. |
| Configurações | Persistir a preferência de compartilhamento e explicar quem recebe a posição. |
| `MapaRastro` | Adicionar uma fonte GeoJSON com um ponto por aparelho e uma camada separada dos marcadores de posição própria e SOS. Atualizar a fonte existente quando as posições mudarem, inclusive após recarregar o estilo do mapa. |

**Formato mínimo.** A versão do quadro distingue atualização de retirada. Cada quadro leva UUID do nó, identificador da sessão e sequência crescente. A atualização inclui latitude, longitude, precisão horizontal quando disponível e idade da leitura no envio. Exibir o nome conhecido pela lista de dispositivos. Validar coordenadas finitas e dentro dos limites, precisão e idade não negativas, versão e tamanho do quadro. No enlace direto, aceitar o UUID apenas se corresponder ao vizinho conectado que enviou o quadro. Isso limita atribuição indevida no recebimento direto e não torna a localização declarada uma prova de onde está o aparelho.

**Compatibilidade e ordenação.** Confirmar no despachante Nearby que um par antigo ignora o novo quadro sem desconectar ou quebrar presença, SOS ou chat. Se o caminho atual não garantir isso, adicionar identificação de suporte antes de enviar. Ignorar duplicatas e mensagens fora de ordem. Vincular a sessão ao enlace e invalidá-la ao reconectar. A retirada deve entrar na mesma sequência das atualizações, para que um pacote anterior atrasado não recrie o marcador.

**Atualização e expiração.** Começar com envio limitado a uma vez a cada **5 s** por vizinho compatível, usando leituras novas, e expirar a posição ao atingir **30 s** de idade como parâmetro inicial. Somar a idade informada pelo emissor ao tempo decorrido desde a recepção, medido pelo relógio monotônico do receptor. Evitar subtrair horários de parede de celulares diferentes. Reenviar a mesma leitura não deve reiniciar sua idade. O limite de envio não obriga o GPS a produzir novos fixos nesse ritmo. Remover de imediato o ponto do vizinho direto quando o enlace for encerrado. A expiração precisa ocorrer mesmo quando nenhum pacote novo chega.

**Experiência no mapa.** Usar uma cor estável derivada do UUID e iniciais no marcador, com contorno legível nos temas claro e escuro. Cor não é o único identificador. Ao tocar, mostrar nome, condição **Conectado diretamente**, precisão se disponível e há quanto tempo a leitura foi atualizada. Usar um identificador curto quando houver nomes iguais. Não mover a câmera a cada atualização. Um aparelho descoberto, conectando ou sem posição recente continua na lista, sem ponto no mapa.

## Etapa 2 — Aparelhos alcançáveis por intermediários

Em **Configurações → Compartilhar também por intermediários**, é possível desligar a ampliação da visibilidade. O controle vem ligado e depende do compartilhamento direto estar ativo. Um aparelho pode repassar posições de terceiros sem divulgar a própria. A negociação RPL1 distingue aparelhos que conseguem repassar esse quadro; a presença, a posição direta, o SOS e o chat continuam em seus fluxos próprios.

Os quadros são limitados a quatro enlaces. A origem assina posição, idade, horário, UUID e identificador da atualização com ECDSA e chave privada do Android Keystore. O receptor verifica a assinatura e mantém em memória a primeira chave aceita e a atualização mais nova por origem, com armazenamento limitado. A assinatura detecta alterações depois que a chave é conhecida. A primeira chave não tem certificação nem vínculo com os contatos do chat: um intermediário malicioso ainda pode se passar por uma origem no primeiro contato. As coordenadas são legíveis pelos intermediários.

A validade de 30 s combina idade no emissor e tempo desde a emissão, com tolerância de 5 s para um relógio à frente. Depois da recepção, a idade avança pelo relógio monotônico local. Ajustes grandes de relógio podem causar descarte ou distorcer a estimativa de idade. O ponto indireto só aparece se a rota de presença estiver válida e indicar o vizinho que encaminhou aquela atualização. O desligamento tenta enviar uma retirada assinada; se ela se perder, vale a expiração. A rota direta prevalece no mapa.

Exibir **Via malha** no marcador e, quando conhecido, o número de saltos. Exigir posição recente e rota válida. A presença indireta no serviço atual expira em **16 s**. Se a rota expirar antes da posição, remover o ponto indireto. Se houver enlace direto com o mesmo UUID, manter um único marcador e indicar o caminho direto. A circulação de coordenadas é efêmera e não cria mensagens ou recibos nas caixas de portadores. Se a malha se partir, nenhum aparelho da outra parte recebe atualizações até existir um caminho novamente.

## Validação e critérios de aceite

1. **Preferência e desligamento:** verificar instalação nova e atualização sem configuração anterior. Confirmar opção ligada, aviso antes do envio e persistência da opção desligada após reinício. Verificar retirada quando a mensagem chega e expiração quando ela se perde.
2. **Estado e protocolo:** cobrir associação ao UUID, nomes repetidos, coordenadas inválidas, versão desconhecida, quadros atrasados, duplicatas, ausência de posição nova, retirada, reconexão e expiração com relógio controlado. Verificar que um cliente antigo preserva presença, chat e SOS.
3. **Dois aparelhos físicos:** desligar o acesso à internet, manter os rádios necessários ao Nearby ligados e usar uma região offline preparada. Com A e B conectados, mover B e confirmar que A atualiza o mesmo ponto, mostra idade e precisão e preserva os marcadores de SOS e de posição própria. Repetir com perda de enlace, permissão de localização negada, tela bloqueada e reabertura do mapa. Registrar atraso observado, tráfego e comportamento em segundo plano.
4. **Três aparelhos no segundo incremento:** montar A → B → C com B conectado aos dois e sem enlace direto A ↔ C. Confirmar no mapa de A que C aparece via malha, que os repasses duplicados não criam pontos extras e que o ponto some quando B sai ou quando a posição vence. Verificar que somente o público definido recebe ou consegue decifrar a localização.

Após os testes, registrar versões do APK, modelos, condições da coleta e limitações encontradas. Deixar para uma evolução posterior recursos como centralizar no dispositivo pela lista, agrupar marcadores e compartilhar a posição por tempo limitado.

## Validação da etapa 1

- A compilação debug e a suíte JVM passaram com **223 testes**. Os quatro novos cenários cobrem atualização e expiração pela idade original, retirada e replay, negociação e supressão de reenvios, e validação do formato.
- No **Samsung SM-A256E, Android 16**, passaram cinco testes instrumentados. O teste do mapa injetou posições controladas e verificou a aparição, a movimentação e a retirada do marcador nas camadas renderizadas. Os demais verificaram a preferência padrão e a persistência da escolha, as telas nos dois temas e a recriação do mapa.
- Somente o Samsung estava disponível pelo ADB. A recepção de coordenadas pelo rádio Nearby, a convivência com uma versão anterior no outro aparelho e a coleta em deslocamento sem internet ainda precisam do ensaio com dois celulares.

## Validação da etapa 2

A suíte JVM direcionada executou 13 testes de posição e roteamento. Os cenários de dois saltos foram executados também em cada aparelho físico conectado, com enlaces simulados, para verificar repasse A → B → C, expiração, retirada, preferência pelo caminho direto e rejeição de pacotes adulterados ou vencidos. A abertura de enlaces Nearby foi observada nos dois aparelhos atualizados. A prova de transmissão de posição por rádio com três aparelhos atualizados permanece pendente, pois o terceiro estava com a versão anterior.

## Referências no projeto

- [Serviço, presença e rotas](app/src/main/java/com/example/rastro/service/RastroService.kt)
- [Mensagens atuais](app/src/main/java/com/example/rastro/network/Mensagem.kt) e [roteamento](app/src/main/java/com/example/rastro/network/MeshRouter.kt)
- [Mapa da tela principal](app/src/main/java/com/example/rastro/mapa/MapaRastro.kt) e [lista de dispositivos](app/src/main/java/com/example/rastro/DispositivosActivity.kt)
- [Melhorias 01 — mapa e uso offline](docs/MELHORIAS_01_IMPLEMENTACAO.md)
- [Melhorias 03 — repasse persistente](docs/MELHORIAS_03_IMPLEMENTACAO.md)
