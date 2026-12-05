# Rastro — Comunicação offline entre celulares Android

O **Rastro** conecta celulares próximos para trocar mensagens, enviar SOS e
compartilhar posições em locais sem cobertura móvel ou acesso à internet.
O projeto foi desenvolvido para a disciplina **GAT108 — Automação Avançada**
da Universidade Federal de Lavras (UFLA).

## O que o aplicativo faz

| Recurso | Como funciona |
| --- | --- |
| **Rede mesh offline** | O Nearby Connections (`P2P_CLUSTER`) descobre e conecta aparelhos automaticamente. A malha pode encaminhar pacotes por vizinhos conectados. Se um enlace cair, o app tenta recuperá-lo enquanto o vizinho estiver visível e o perfil de rádio permitir a busca. |
| **SOS e mapa** | O SOS manual pode incluir nome, horário e posição. O mapa mostra a localização própria, o último SOS recebido e a última posição recente de cada aparelho que a compartilha. Marcadores com iniciais diferenciam vizinhos diretos e aparelhos alcançados por intermediários. |
| **Conversas privadas** | Os participantes cadastram os contatos por QR Code. As mensagens são cifradas de ponta a ponta e podem seguir pela malha conectada ou por portadores que as guardam e repassam em encontros posteriores. A conversa distingue transporte em andamento de entrega confirmada. |
| **Sensores e análise no aparelho** | O serviço em primeiro plano coleta GNSS e dados inerciais. O aplicativo inclui reconciliação de posições, detecção de erros grosseiros em leituras GNSS e ferramentas de aquisição, aprendizado e avaliação da AV2. |

A entrega depende de conexões ou encontros viáveis entre os aparelhos. Para usar
o **mapa-base** sem internet, prepare a região offline com antecedência. O
serviço pode continuar com a tela bloqueada, conforme as permissões e as
condições do aparelho. A detecção automática de quedas está fora do escopo
desta entrega.

## Como usar

1. Instale a mesma versão do Rastro nos aparelhos do ensaio, conceda as
   permissões solicitadas e toque em **Ativar o modo rastro**.
2. Use **Dispositivos** para acompanhar a descoberta e a conexão dos vizinhos.
   Use o mapa principal para ver as posições disponíveis e **Enviar SOS** para
   emitir um alerta manual.
3. Para conversar, abra **Dispositivos → Conversas privadas** e cadastre o
   contato por QR Code nos dois aparelhos. Em **Caixa de correspondência**,
   habilite **Participar como portador** para transportar mensagens de terceiros.
4. Em **Configurações**, ajuste o compartilhamento de posição e o mapa offline.
   O compartilhamento direto e por intermediários vem ligado por padrão, com
   aviso antes do primeiro envio e opção para desligar. As coordenadas
   compartilhadas dessa forma podem ser lidas por nós participantes, inclusive
   intermediários.

[Mapa e SOS](docs/MELHORIAS_01_IMPLEMENTACAO.md) ·
[Chat privado](docs/MELHORIAS_02_PARTE1.md) ·
[Repasse entre portadores](docs/MELHORIAS_03_IMPLEMENTACAO.md) ·
[Posições na malha](melhorias-aplicativo-04.md) ·
[Recuperação de conexões](docs/RECUPERACAO_NEARBY.md)

## Compilar e instalar

Abra a raiz do repositório no Android Studio. O projeto usa **Kotlin**,
**Gradle 9.6.0**, **AGP 9.3.3**, **JDK 25** para o daemon Gradle e **Android SDK
37** para compilar. O APK requer **Android 8.0 (API 26)** ou superior e
**Google Play Services** para o Nearby. Configure o caminho do SDK pelo
Android Studio ou em `local.properties`, que é ignorado pelo Git.

No PowerShell, execute na raiz:

```powershell
.\gradlew.bat :app:assembleDebug
```

O APK fica em `app/build/outputs/apk/debug/app-debug.apk`. Com um aparelho
conectado e a depuração USB autorizada:

```powershell
.\gradlew.bat :app:installDebug
```

Para atualizar um aparelho específico preservando os dados, use
`adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk`
com um APK assinado pela mesma chave da instalação existente. Antes de
desinstalar ou limpar os dados do app, exporte os registros necessários. A
chave dos arquivos cifrados fica no Android Keystore do aparelho.

Para validar código e recursos:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

Em Linux ou macOS, use `./gradlew` no lugar de `.\gradlew.bat`. Os testes
instrumentados exigem um aparelho ou emulador conectado. Para comprovar um
caminho por rádio em dois saltos, use três aparelhos compatíveis e verifique
que A e C se comunicam somente pelo intermediário B.

## Avaliações e evidências

- **AV1:** aquisição com tela bloqueada, reconciliação GNSS, detecção de erro
  grosseiro e reprodução de ensaios com semente fixa. [Guia da AV1](docs/README_AV1.md) ·
  [Roteiro de ensaio](docs/ENSAIO_AV1.md) · [Relatório](docs/relatorio/RELATORIO_AV1.md)
- **AV2:** medição de tarefas, aprendizado de encontros, agente por regras com
  modelo local LiteRT-LM opcional, controle térmico, registros de posição
  cifrados, sincronização entre vizinhos e fusão de SOS. O **Painel AV2** fica em
  **Configurações → Diagnóstico** e concentra o modo de coleta, a exportação e
  os ensaios. [Relatório da AV2](docs/relatorio/RELATORIO_AV2.md) ·
  [Índice de resultados e pendências](docs/evidencias/resultados/av2/indice.md)

O código da AV2 está integrado ao app. O índice de evidências mostra quais
resultados já estão disponíveis no repositório. A geração das tabelas depende
dos registros selecionados para cada ensaio. Na coleta de vários dias, encerre
a sessão com **Desativar**, exporte os registros no Painel AV2 e guarde o
backup completo em `coleta_av2/<aparelho>/`, pasta ignorada pelo Git.
Separe para a avaliação apenas os arquivos previstos no guia. O GNSS bruto
da rotina contém coordenadas pessoais e deve ficar no backup privado.
[Guia dos dados da AV2](docs/evidencias/dados/av2/LEIAME.md) ·
[Modelo de ameaça e privacidade](docs/AMEACAS.md)

Para gerar as evidências da AV2 a partir dos dados preparados:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\av2_evidencias.ps1
```

## Organização do repositório

- `app/src/main` — código e recursos Android.
- `app/src/test`, `app/src/androidTest` e `app/src/sharedTest` — testes locais,
  instrumentados e cenários compartilhados.
- `scripts/` — scripts de validação e geração das evidências.
- `docs/` — [proposta acadêmica](docs/PROPOSAL.md), [decisões de arquitetura](docs/DECISIONS.md),
  relatórios, evidências e [apresentações](docs/presentations/).

## Integrantes

- **Juliano Cesar Ferreira Ramos** — [@AlphaFNTZ](https://github.com/AlphaFNTZ)
- **João Paulo Silva** — [@joaosilva86](https://github.com/joaosilva86)
- **Andre Bueno Ocanha** — [@AndreOcanha](https://github.com/AndreOcanha)
