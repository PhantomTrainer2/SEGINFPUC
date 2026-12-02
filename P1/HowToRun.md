# Como rodar o BruteForceIV

Roteiro para compilar e conferir o programa localmente antes do envio.

## 1. Pré-requisitos

- JDK 8 ou superior no `PATH`:

```powershell
java -version
javac -version
```

- Terminal aberto na pasta `P1`:

```powershell
cd "C:\Users\Breno Gallo\Desktop\Projetos Breno\SEGINFPUC\P1"
```

## 2. Compilar

```powershell
javac BruteForceIV.java
```

Para garantir compatibilidade com Java 8 usando um JDK mais novo:

```powershell
javac --release 8 -Xlint:-options BruteForceIV.java
```

Sem saída e sem erro = compilou (`BruteForceIV.class` aparece na pasta).

## 3. Guardar o criptograma numa variável

Evita colar o hex inteiro em cada comando.

**PowerShell (Windows):**

```powershell
$CT = "bdb20010dad5988633790c9008849c2ff68a00d12a97575659b7c2a49f3fc11de40963dab37addd90f30939c3a342cd03da5a88aea72061cc1d7f2622cf831b93e2eae0e9a8a039ad4aee67e9c593bb6fa431064789b91b5b0bfa280039edf9f3d932a1eb14ba1e55840ead3967a70f8acf6962f126b606fd9e535ccd169f406adada65e16caf4891c7c260acaebccf3b09cffefc64550033c93a417fe5842c94d7d809a191d782ea8a1415e39f3e641"
```

**Bash (Pop!_OS / Git Bash):**

```bash
CT="bdb20010dad5988633790c9008849c2ff68a00d12a97575659b7c2a49f3fc11de40963dab37addd90f30939c3a342cd03da5a88aea72061cc1d7f2622cf831b93e2eae0e9a8a039ad4aee67e9c593bb6fa431064789b91b5b0bfa280039edf9f3d932a1eb14ba1e55840ead3967a70f8acf6962f126b606fd9e535ccd169f406adada65e16caf4891c7c260acaebccf3b09cffefc64550033c93a417fe5842c94d7d809a191d782ea8a1415e39f3e641"
```

> Nos comandos abaixo, em Bash troque `$CT` por `"$CT"`.

## 4. Etapa 1: texto parcial do relatório

```powershell
java BruteForceIV SKYWALKER2019 "Star Wars: Episode" $CT
```

**Esperado:**

- `Chave AES-128  : 91839f1aac177cad0df8fc3b242bbfb5`
- `[Fase 1] Chave valida: padding PKCS5 do ultimo bloco esta correto.`
- Blocos 2..n: `" the Force is a pathway to many abilities ... Star Wars: Episode III - Revenge of the Sith, 2005 -"`
- `Texto parcial encontrado no byte 114 (bloco 8), fora do 1o bloco.`
- Tabela `P1[ 0]` … `P1[15]` com o caractere gerado por cada dígito. Seguindo os dígitos do código secreto (`0000000697160126`), lê-se `The dark side of`.
- Código de saída **2**, porque o texto parcial valida a chave mas não fixa o IV.

## 5. Etapa 2: crib completado ("The dark side of the Force")

```powershell
java BruteForceIV SKYWALKER2019 "The dark side of the Force" $CT
```

**Esperado:**

```text
[Fase 2] Alinhamento consistente: texto parcial no offset 0

Tentativas da forca bruta (digito x posicao): 160

=== CODIGO SECRETO (IV) ===
ASCII : 0000000697160126   (unico)
Hex   : 30303030303030363937313630313236

Texto plano completo:
The dark side of the Force is a pathway to many abilities some consider to be unnatural. - Chancellor Palpatine - Star Wars: Episode III - Revenge of the Sith, 2005 -

Contem o texto parcial? true
```

Código de saída **0**.

## 6. Conferir o código de saída

| Etapa | Esperado |
|---|---|
| Etapa 1 | `2` |
| Etapa 2 | `0` |
| Semente errada | `3` |
| Argumentos faltando | `1` |

PowerShell, logo após rodar o comando:

```powershell
$LASTEXITCODE
```

Bash:

```bash
echo $?
```

## 7. Testes negativos (opcionais)

Semente com caixa errada. Deve acusar `Padding PKCS5 invalido` e sair com `3`:

```powershell
java BruteForceIV Skywalker2019 "Star Wars: Episode" $CT
```

Crib falso que encaixa no bloco 1 mas não confere no bloco 2. Deve ser rejeitado, sem IV, e sair com `2`:

```powershell
java BruteForceIV SKYWALKER2019 "The dark side of the Sith" $CT
```

Sem argumentos. Deve mostrar a mensagem de uso e sair com `1`:

```powershell
java BruteForceIV
```

## 8. Limpeza

```powershell
Remove-Item BruteForceIV.class
```

## Problemas comuns

| Sintoma | Causa / solução |
|---|---|
| `javac` não reconhecido | JDK fora do `PATH`. Instale o JDK (não só o JRE) e reabra o terminal. |
| `unmappable character for encoding` | Caractere acentuado no fonte. Mantenha o arquivo só com ASCII ou compile com `javac -encoding UTF-8 BruteForceIV.java`. |
| `Could not find or load main class` | Rode `java` na mesma pasta do `.class`, sem a extensão: `java BruteForceIV`. |
| Mensagem de uso apesar de passar o texto | O texto parcial tem espaços. Coloque-o entre aspas. |
| `Criptograma invalido` | Hex incompleto ao colar. Devem ser 352 dígitos (176 bytes, 11 blocos). |
