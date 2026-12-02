import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.IvParameterSpec;

/*
 * =====================================================================================
 *  MISSAO DELTA-INFO - Recuperacao do codigo secreto (IV) por forca bruta
 * =====================================================================================
 *
 *  1. INFORMACOES DE INTELIGENCIA (decodificacao do alfabeto fonetico)
 *
 *     Os numeros foram ditados em portugues (UNO, DOIS, OITO, CINCO, ZERO, NOVE):
 *
 *       00: ALFA ECHO SIERRA UNO DOIS OITO          -> AES128
 *       01: CHARLIE BETA CHARLIE                    -> CBC
 *       02: PAPA KILO CHARLIE SIERRA CINCO          -> PKCS5
 *       03: KEY SEED                                -> semente da chave
 *       04: SKYWALKER DOIS ZERO UNO NOVE            -> SKYWALKER2019
 *       05: INDIA VICTOR                            -> IV
 *       07: PAPA ROMA NOVEMBER GOLF                 -> PRNG
 *       08: SIERRA HOTEL ALFA UNO                   -> SHA1  (07+08 = SHA1PRNG)
 *
 *     Conclusao: transformacao "AES/CBC/PKCS5Padding", chave AES de 128 bits gerada por um
 *     KeyGenerator alimentado por SecureRandom "SHA1PRNG" com semente "SKYWALKER2019".
 *
 *     Relatorios do setor de investigacao:
 *       (i)   o texto plano contem "Star Wars: Episode";
 *       (ii)  o codigo secreto e o IV do criptograma;
 *       (iii) o IV e formado apenas por caracteres ASCII '0'..'9' (16 bytes, bloco do AES).
 *
 *  2. POR QUE A CHAVE PODE SER RECONSTRUIDA
 *
 *     O SHA1PRNG do provider SUN e deterministico quando recebe setSeed() ANTES de gerar
 *     qualquer byte: a semente substitui a entropia do sistema. Assim, a mesma semente gera
 *     sempre a mesma sequencia e, portanto, a mesma chave AES em qualquer JVM (Java 8+).
 *
 *  3. POR QUE NAO TESTAR OS 10^16 IVs E O QUE FAZER NO LUGAR
 *
 *     Sao 16 posicoes com 10 digitos cada: 10^16 IVs. A ~10^7 decifracoes/s isso levaria
 *     ~30 anos, muito alem do prazo de 48h. A forca bruta ingenua e inviavel.
 *
 *     A estrutura do CBC resolve isso. Na decifracao:
 *
 *         P1 = D_K(C1) XOR IV
 *         Pi = D_K(Ci) XOR C(i-1)        para i >= 2
 *
 *     Consequencias usadas pelo programa:
 *       a) O IV so afeta o PRIMEIRO bloco. Os blocos 2..n podem ser decifrados sem conhece-lo
 *          (servem para validar a chave e para ler o restante da mensagem).
 *       b) Dentro do primeiro bloco, o byte IV[j] so afeta o byte P1[j]. As 16 posicoes sao
 *          independentes, e a busca vira "para cada posicao, testar os 10 digitos":
 *          16 x 10 = 160 tentativas em vez de 10^16. Continua sendo forca bruta (exaustiva
 *          sobre o espaco de digitos), so que aplicada posicao a posicao.
 *       c) Um digito e aceito na posicao j se D_K(C1)[j] XOR digito for igual ao byte do texto
 *          conhecido (crib) naquela posicao.
 *
 *  4. LIMITACAO IMPORTANTE (e como foi contornada)
 *
 *     O texto conhecido so fixa o IV se cobrir o PRIMEIRO bloco. Neste criptograma,
 *     "Star Wars: Episode" aparece no byte 114 (bloco 8), entao QUALQUER IV de 16 digitos
 *     produz uma decifracao valida contendo esse texto. Por (a), so o bloco 1 muda.
 *     Matematicamente, a semente e "Star Wars: Episode" nao bastam para determinar o IV.
 *
 *     Por isso o programa trabalha em duas etapas, com o mesmo codigo:
 *
 *       ETAPA 1 - texto parcial do relatorio ("Star Wars: Episode"):
 *         confirma que a chave/semente esta correta (padding PKCS5 valido e texto encontrado)
 *         e mostra os blocos 2..n, que nao dependem do IV:
 *             " the Force is a pathway to many abilities some consider to be unnatural.
 *               - Chancellor Palpatine - Star Wars: Episode III - Revenge of the Sith, 2005 -"
 *         Tambem imprime a tabela da forca bruta por posicao (o que cada digito gera no bloco 1).
 *
 *       ETAPA 2 - crib completado pela inteligencia obtida na etapa 1:
 *         a frase e a citacao classica de Palpatine: "The dark side of the Force is a pathway
 *         to many abilities...". O bloco 1 (16 bytes) e exatamente "The dark side of".
 *         Rodando com o texto parcial "The dark side of the Force", o programa:
 *           - usa "The dark side of" para fixar cada digito do IV (unico em todas as posicoes);
 *           - confere que " the Force" bate com o inicio do bloco 2. Isso independe do IV e
 *             evita aceitar um crib inventado.
 *         A decifracao completa com o IV encontrado tem padding valido e contem
 *         "Star Wars: Episode", ou seja, e consistente com todos os relatorios.
 *
 *     A tabela da etapa 1 tambem confirma o resultado: lendo a coluna do digito correto em
 *     cada posicao, forma-se "The dark side of".
 *
 *  5. EXECUCAO (Java 8 ou superior)
 *
 *       javac BruteForceIV.java
 *       java BruteForceIV SKYWALKER2019 "Star Wars: Episode"         <criptograma hex>
 *       java BruteForceIV SKYWALKER2019 "The dark side of the Force" <criptograma hex>
 *
 *     Codigos de saida: 0 = IV unico encontrado; 1 = argumentos invalidos;
 *                       2 = chave valida, mas o texto parcial nao fixa o IV; 3 = chave invalida.
 *
 *  6. RESULTADO
 *
 *       Chave AES-128 : 91839f1aac177cad0df8fc3b242bbfb5
 *       Codigo secreto: 0000000697160126
 * =====================================================================================
 */
public class BruteForceIV {

    /** Tamanho do bloco do AES (e, portanto, do IV) em bytes. */
    private static final int BLOCK = 16;

    public static void main(String[] args) throws Exception {
        // ---------------------------------------------------------------------------------
        // Leitura dos argumentos: semente (args[0]), texto plano parcial (args[1]) e
        // criptograma em hexadecimal (args[2]), conforme o enunciado da missao.
        // ---------------------------------------------------------------------------------
        if (args.length != 3) {
            System.err.println("Uso: java BruteForceIV <semente> \"<texto plano parcial>\" <criptograma hex>");
            System.exit(1);
        }

        String seed = args[0];
        String knownText = args[1];
        byte[] known = knownText.getBytes(StandardCharsets.UTF_8);
        byte[] cipherText = hexToBytes(args[2]);

        // Com PKCS5Padding o criptograma tem sempre tamanho multiplo de 16 bytes.
        if (cipherText.length == 0 || cipherText.length % BLOCK != 0) {
            System.err.println("Criptograma invalido: " + cipherText.length
                    + " bytes (deve ser multiplo de " + BLOCK + ").");
            System.exit(1);
        }
        if (known.length == 0) {
            System.err.println("Texto plano parcial vazio.");
            System.exit(1);
        }

        // ---------------------------------------------------------------------------------
        // Reconstrucao da chave a partir da semente (ver secao 2 do cabecalho).
        // ---------------------------------------------------------------------------------
        SecretKey key = deriveKey(seed);
        System.out.println("Semente        : " + seed);
        System.out.println("Texto parcial  : \"" + knownText + "\"");
        System.out.println("Chave AES-128  : " + bytesToHex(key.getEncoded()));
        System.out.println("Criptograma    : " + cipherText.length + " bytes ("
                + (cipherText.length / BLOCK) + " blocos)");

        // ---------------------------------------------------------------------------------
        // Decifracao "crua" de todos os blocos: raw = D_K(C), sem o XOR do CBC.
        // ECB sem padding aplica so a funcao de bloco do AES, que e exatamente o D_K das
        // formulas do CBC. Com isso as duas etapas do CBC ficam explicitas no codigo.
        // ---------------------------------------------------------------------------------
        Cipher ecb = Cipher.getInstance("AES/ECB/NoPadding");
        ecb.init(Cipher.DECRYPT_MODE, key);
        byte[] raw = ecb.doFinal(cipherText);

        // Texto plano dos blocos 2..n: Pi = D_K(Ci) XOR C(i-1). Nao depende do IV.
        // Os primeiros 16 bytes do vetor ficam zerados (bloco 1, ainda desconhecido).
        byte[] tail = new byte[cipherText.length];
        for (int i = BLOCK; i < cipherText.length; i++) {
            tail[i] = (byte) (raw[i] ^ cipherText[i - BLOCK]);
        }

        // ---------------------------------------------------------------------------------
        // FASE 1 - Validacao da chave (independe do IV).
        // ---------------------------------------------------------------------------------
        if (!validateKey(key, cipherText)) {
            System.out.println("\nPadding PKCS5 invalido: a chave esta errada."
                    + " Verifique a semente (inclusive maiusculas/minusculas).");
            System.exit(3);
        }
        System.out.println("\n[Fase 1] Chave valida: padding PKCS5 do ultimo bloco esta correto.");
        if (cipherText.length > BLOCK) {
            System.out.println("Blocos 2..n (independentes do IV):");
            System.out.println("  \"" + printable(tail, BLOCK, tail.length) + "\"");
        }

        // ---------------------------------------------------------------------------------
        // FASE 2 - Forca bruta do IV, posicao a posicao (secao 3 do cabecalho).
        //
        // O texto parcial pode comecar em qualquer posicao do bloco 1 (offset 0..15). Para
        // cada alinhamento:
        //   1) a parte do texto que cai nos blocos 2..n e conferida com 'tail' (nao depende
        //      do IV). Se nao bater, o alinhamento e descartado;
        //   2) para cada posicao j do bloco 1, testam-se os 10 digitos '0'..'9'. Nas posicoes
        //      cobertas pelo texto, o digito so e aceito se gerar exatamente o byte esperado.
        //      Nas posicoes nao cobertas, aceita-se qualquer caractere plausivel (ambiguo);
        //   3) se alguma posicao ficar sem candidatos, o alinhamento e impossivel.
        // ---------------------------------------------------------------------------------
        long attempts = 0;
        byte[] solution = null;
        long solutionCombos = 0;

        for (int offset = 0; offset < BLOCK && solution == null; offset++) {
            if (!tailMatches(tail, known, offset)) {
                continue;
            }

            List<List<Character>> candidates = new ArrayList<List<Character>>();
            boolean feasible = true;

            for (int pos = 0; pos < BLOCK && feasible; pos++) {
                List<Character> digits = new ArrayList<Character>();
                int k = pos - offset; // indice correspondente dentro do texto conhecido
                for (char d = '0'; d <= '9'; d++) {
                    attempts++;
                    int p = (raw[pos] ^ d) & 0xFF; // byte de P1 que este digito produziria
                    boolean ok = (k >= 0 && k < known.length)
                            ? p == (known[k] & 0xFF)
                            : isPlausible(p);
                    if (ok) {
                        digits.add(d);
                    }
                }
                if (digits.isEmpty()) {
                    feasible = false;
                }
                candidates.add(digits);
            }

            if (!feasible) {
                continue;
            }

            // Numero de IVs compativeis = produto dos candidatos de cada posicao.
            long combos = 1;
            for (List<Character> c : candidates) {
                combos *= c.size();
            }

            System.out.println("\n[Fase 2] Alinhamento consistente: texto parcial no offset " + offset);
            if (combos > 1) {
                System.out.println("ATENCAO: " + combos
                        + " IVs possiveis (posicoes fora do texto conhecido sao ambiguas):");
                for (int pos = 0; pos < BLOCK; pos++) {
                    System.out.println("  IV[" + pos + "] in " + candidates.get(pos));
                }
            }

            // Escolhe o primeiro candidato de cada posicao (unico quando combos == 1).
            byte[] iv = new byte[BLOCK];
            for (int pos = 0; pos < BLOCK; pos++) {
                iv[pos] = (byte) candidates.get(pos).get(0).charValue();
            }
            solution = iv;
            solutionCombos = combos;
        }

        System.out.println("\nTentativas da forca bruta (digito x posicao): " + attempts);

        // ---------------------------------------------------------------------------------
        // Sem solucao: o texto parcial nao cobre o bloco 1 (caso da etapa 1).
        // Em vez de "chutar" um IV, o programa mostra o resultado da forca bruta por posicao
        // (todos os digitos e o caractere que cada um produz no bloco 1). A partir dela e
        // dos blocos 2..n, o analista completa o crib e roda a etapa 2.
        // ---------------------------------------------------------------------------------
        if (solution == null) {
            explainUndetermined(raw, tail, known);
            System.exit(2);
        }

        // ---------------------------------------------------------------------------------
        // Validacao final com a transformacao completa informada pelo agente Brasilia
        // (AES/CBC/PKCS5Padding) usando o IV encontrado: o padding precisa ser aceito e o
        // texto decifrado precisa conter o texto parcial.
        // ---------------------------------------------------------------------------------
        Cipher cbc = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cbc.init(Cipher.DECRYPT_MODE, key, new IvParameterSpec(solution));
        String plainText = new String(cbc.doFinal(cipherText), StandardCharsets.UTF_8);

        System.out.println("\n=== CODIGO SECRETO (IV) ===");
        System.out.println("ASCII : " + new String(solution, StandardCharsets.US_ASCII)
                + (solutionCombos > 1 ? "   (NAO unico: " + solutionCombos + " possibilidades)" : "   (unico)"));
        System.out.println("Hex   : " + bytesToHex(solution));
        System.out.println("\nTexto plano completo:\n" + plainText.trim());
        System.out.println("\nContem o texto parcial? " + plainText.contains(knownText));
    }

    /**
     * Gera a chave AES-128 exatamente como o emissor: KeyGenerator("AES") inicializado com
     * 128 bits e um SecureRandom "SHA1PRNG" cuja semente e definida antes de qualquer uso.
     * O setSeed() precisa vir antes do primeiro nextBytes(). Se viesse depois, o SHA1PRNG
     * misturaria entropia do sistema e a chave seria aleatoria.
     */
    private static SecretKey deriveKey(String seed) throws Exception {
        SecureRandom prng = SecureRandom.getInstance("SHA1PRNG");
        prng.setSeed(seed.getBytes(StandardCharsets.UTF_8));
        KeyGenerator keyGen = KeyGenerator.getInstance("AES");
        keyGen.init(128, prng);
        return keyGen.generateKey();
    }

    /**
     * Confere a chave pelo padding PKCS5. O ultimo bloco decifrado depende so de D_K(Cn) e de
     * C(n-1), e nao do IV (quando ha 2 ou mais blocos). Por isso decifrar com um IV qualquer
     * (zeros) basta: chave errada gera padding invalido com probabilidade ~255/256. Com um
     * unico bloco o padding depende do IV, e o teste nao e conclusivo (retorna true).
     */
    private static boolean validateKey(SecretKey key, byte[] cipherText) throws Exception {
        if (cipherText.length <= BLOCK) {
            return true;
        }
        Cipher cbc = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cbc.init(Cipher.DECRYPT_MODE, key, new IvParameterSpec(new byte[BLOCK]));
        try {
            cbc.doFinal(cipherText);
            return true;
        } catch (BadPaddingException e) {
            return false;
        }
    }

    /**
     * Para um alinhamento 'offset', verifica se a parte do texto conhecido que cai nos blocos
     * 2..n confere com o texto ja decifrado desses blocos. Essa checagem independe do IV e
     * impede aceitar um crib que so "encaixa" no bloco 1 por coincidencia.
     */
    private static boolean tailMatches(byte[] tail, byte[] known, int offset) {
        for (int k = 0; k < known.length; k++) {
            int pos = offset + k;
            if (pos < BLOCK) {
                continue; // posicao do bloco 1: sera tratada pela forca bruta
            }
            if (pos >= tail.length || tail[pos] != known[k]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Mostra por que o IV nao foi determinado e imprime a tabela da forca bruta por posicao
     * (digito -> caractere gerado no bloco 1). Ela permite completar o crib manualmente.
     */
    private static void explainUndetermined(byte[] raw, byte[] tail, byte[] known) {
        String rest = new String(tail, BLOCK, tail.length - BLOCK, StandardCharsets.ISO_8859_1);
        int idx = rest.indexOf(new String(known, StandardCharsets.ISO_8859_1));

        if (idx >= 0) {
            System.out.println("\nTexto parcial encontrado no byte " + (idx + BLOCK) + " (bloco "
                    + ((idx + BLOCK) / BLOCK + 1) + "), fora do 1o bloco.");
            System.out.println("Como o IV so afeta o 1o bloco, QUALQUER IV numerico gera uma decifracao"
                    + " contendo esse texto: ele valida a chave, mas nao fixa o IV.");
        } else {
            System.out.println("\nO texto parcial nao aparece nos blocos 2..n e nao encaixa no 1o bloco"
                    + " com digitos ASCII.");
        }

        System.out.println("\nForca bruta por posicao do 1o bloco (digito -> caractere de P1):");
        for (int pos = 0; pos < BLOCK; pos++) {
            StringBuilder line = new StringBuilder(String.format("  P1[%2d]: ", pos));
            for (char d = '0'; d <= '9'; d++) {
                int p = (raw[pos] ^ d) & 0xFF;
                line.append(d).append("->").append(isPlausible(p) ? "'" + (char) p + "'" : "---").append("  ");
            }
            System.out.println(line);
        }
        System.out.println("\nProximo passo: completar o inicio da mensagem a partir dos blocos 2..n e"
                + " rodar de novo passando esse trecho (de preferencia ultrapassando o byte 16, para"
                + " que o bloco 2 confirme o crib) como texto parcial.");
    }

    /** Caracteres esperados em texto em ingles: letras, digitos, espaco e pontuacao comum. */
    private static boolean isPlausible(int b) {
        return (b >= 'A' && b <= 'Z') || (b >= 'a' && b <= 'z') || (b >= '0' && b <= '9')
                || " .,;:!?'\"()-".indexOf(b) >= 0;
    }

    /** Converte um trecho de bytes em texto legivel, trocando controles (ex.: padding) por '.'. */
    private static String printable(byte[] data, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            int b = data[i] & 0xFF;
            sb.append(b >= 0x20 && b <= 0x7E ? (char) b : '.');
        }
        return sb.toString();
    }

    /** Converte hexadecimal em bytes, ignorando espacos/quebras de linha coladas no argumento. */
    private static byte[] hexToBytes(String hex) {
        String h = hex.replaceAll("\\s", "");
        if (h.length() % 2 != 0) {
            throw new IllegalArgumentException("Hex com numero impar de digitos.");
        }
        byte[] out = new byte[h.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    /** Converte bytes em hexadecimal minusculo (2 digitos por byte). */
    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
