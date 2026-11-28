# Registros reais da AV2

Gravados pelo aplicativo em `Android/data/com.example.rastro/files/registros` e copiados por USB.
O `EvidenciasAv2Test` lê esta pasta e grava as tabelas e figuras em `../../resultados/av2`
(`indice.md` diz o que já saiu e o que falta). Nenhum número do relatório é escrito à mão.

```
./gradlew testDebugUnitTest --tests "*EvidenciasAv2Test*"
```

## Estrutura

```
av2/
  corte.txt            data de corte treino/retido (D-34)
  <aparelho>/          uma pasta por celular (por exemplo: joao_paulo, juliano, andre)
    tarefas_*.csv      capacidade 6, botões "Medir 60 s" do painel
    observacoes_*.csv  capacidade 7, os EXPORTADOS (decifrados; posição no plano anônimo)
    decisoes_*.csv     capacidade 8, agente ao vivo
    ensaio_cego_*.csv  capacidade 10 (e ensaio_cego_decisoes_*.csv, capacidade 8)
    speedup_*.csv      capacidade 10
    relogio_*.csv      capacidade 9, diferença de relógio entre vizinhos
    fusao_*.csv        capacidade 9, os EXPORTADOS (decifrados)
    controle_*.csv     malha térmica, energia, memória e tráfego
    giro_*.csv         giroscópio: a sessão parada (calibração) e a caminhada
    gnss_*.csv         SÓ a caminhada no campus, exportada (decifrada)
    um par *.csv.cif + *.csv   o mesmo registro cifrado e exportado, para a amostra da capacidade 9
```

## corte.txt

Uma linha com a data e a hora de Brasília, no formato `dd/MM/aaaa HH:mm`; linhas que começam com
`#` são comentário. Exemplo:

```
# congelado em 28/11/2026, antes do primeiro dia da coleta e de rodar o ensaio cego
02/12/2026 00:00
```

O arquivo é comitado ANTES de rodar o ensaio cego no aparelho e o `EvidenciasAv2Test`: o histórico
do Git prova que a separação foi congelada antes de se olhar o resultado. A mesma data vai no campo
de corte do painel.

## Onde ficam os registros brutos

Cada celular tem a pasta `registros` inteira em `coleta_av2/<aparelho>/` na raiz do repositório,
que o `.gitignore` exclui. Dali saem, para esta pasta, só os arquivos da lista acima.

## O que NÃO entra aqui (o repositório é público)

- Os `gnss_*` da coleta de vários dias e da sessão parada: têm a posição real de onde cada um mora e
  trabalha. Só a caminhada no campus é publicada, como na AV1 (D-25).
- Os `*.cif` além do par da amostra: não servem para nada sem a chave, que fica no aparelho.
- O arquivo do modelo (`.litertlm`).
