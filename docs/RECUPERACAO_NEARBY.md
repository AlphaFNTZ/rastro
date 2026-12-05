# Recuperação automática do Nearby

O transporte continua usando `P2P_CLUSTER`. O nó com UUID menor solicita a conexão assim que descobre o outro. O segundo aguarda 3 s e tenta por conta própria se nenhum enlace ou tentativa estiver ativo. Cada tentativa tem prazo de 12 s. Após falha, o intervalo local cresce de 1 a 8 s, com 3 s adicionais no lado alternativo. Ao perder um enlace, o transporte tenta novamente se o nó ainda estiver na lista da janela atual de descoberta, inclusive quando o reencontro muda o endpoint Nearby.

Falhas ao iniciar o anúncio ou a descoberta são repetidas após 3 s ou 2 s, respectivamente. A descoberta e as novas solicitações respeitam a janela do perfil AV2. Durante a pausa, o anúncio e os enlaces existentes continuam, e a tela principal informa que a busca está pausada. Os limites de temperatura e bateria da AV2 permanecem os mesmos. Parar o Rastro cancela os agendamentos e invalida os callbacks da sessão encerrada.

## Validação

- Build debug e 11 testes JVM direcionados passaram. As suítes cobriram a política de espera, o roteamento e a posição dos vizinhos diretos.
- O APK final foi instalado no LG LM-X120 e no Samsung SM-A256E. Na ativação LG → Samsung, o log do LG registrou 5,9 s entre a solicitação e a conclusão da conexão. Depois de desativar e reativar o Rastro no Samsung, o LG voltou a solicitar após cerca de 0,14 s e registrou conexão cerca de 4,7 s após a desconexão, incluindo o intervalo em que o outro serviço ficou desligado.
- São amostras de uma sessão em bancada, sem isolamento dos demais nós e sem controlar o meio escolhido pelo Nearby. Não constituem comparação de latência nem medição de alcance. O teste não induziu falhas de anúncio ou busca, nem reproduziu perda por distância ou redução térmica.

Use `adb -s <serial> logcat -s RastroNearby:I` para observar janela de busca, descoberta, pedido, conexão, falha e desconexão. Para comparar versões, repita com os mesmos aparelhos, perfis e condições de rádio e meça separadamente descoberta, estabelecimento e reconexão.
