# E-mail de entrega da AV2

Enviado por **João Paulo Silva**, do endereço institucional joao.silva86@estudante.ufla.br (e-mail de
endereço pessoal não conta como recebido — roteiro, seção 10.1), para **arthur.miranda@ufla.br**,
até as **23h59 de terça-feira, 08/12/2026**, com o relatório em PDF anexado
(`docs/relatorio/RELATORIO_AV2.pdf`, até 15 páginas sem apêndices).

O hash entregue é o do último commit da `main` no momento do envio (`git rev-parse origin/main`), depois
de mesclada a pull request da AV2. Ele não pode estar escrito neste arquivo, porque um commit não contém o
próprio hash.

**Assunto:** [GAT108] Fragmented Learning – AV2 – Juliano Cesar Ferreira Ramos, Andre Bueno Ocanha, João Paulo Silva

**Corpo:**

Professor Arthur,

Segue a entrega da AV2 do grupo Rastro.

Integrantes e o que cada um implementou nesta fase (trabalhamos juntos em praticamente todas as partes;
abaixo, a frente principal de cada um):
- Juliano Cesar Ferreira Ramos — o mapa da malha, com a posição dos vizinhos diretos e por
  intermediários (D-45), a reconexão automática do Nearby e a captura de tela no chat e na custódia
  (autor de 5 commits); instalou e rodou o modelo local no celular dele, fez a coleta de 28/11 a 05/12
  nesse celular e no LG antigo (o terceiro nó) e, em 06/12, o ensaio cego, as janelas de 60 s, o
  speedup e o SOS fundido com três aparelhos; coautor de 26 commits.
- Andre Bueno Ocanha — trabalhou com João Paulo Silva nas capacidades 6 a 10, escrevendo e conferindo
  (coautor de 26 commits); fez a coleta de 28/11 a 05/12 no celular dele e, em 06/12, a calibração
  parada do giroscópio, as janelas de 60 s e o speedup nesse aparelho.
- João Paulo Silva — capacidades 6 a 10 no pacote av2: medidores e escalonabilidade, aprendizado
  online, agente com validador e abstenção, motor com o modelo local, cifra AES-GCM, relógio entre nós
  e SOS fundido, ensaio cego e Lei de Amdahl, malha térmica e restrição de rumo com o giroscópio;
  integração no serviço e no painel AV2, integração contínua, decisões D-33 a D-44, evidências,
  relatório e slides (autor de 26 commits, com Juliano e Andre como coautores).

O detalhamento por classe, método e commit está nas seções 2 e 6 do relatório.

Repositório: https://github.com/AlphaFNTZ/rastro
Commit entregue: (hash completo do último commit da main) — ramo main
Slides: docs/presentations/apresentacao_final_AV2.pdf
Evidências reproduzíveis: scripts\av2_evidencias.ps1 → docs/evidencias/resultados/av2
Modelo de ameaça: docs/AMEACAS.md

Atenciosamente,
João Paulo Silva
