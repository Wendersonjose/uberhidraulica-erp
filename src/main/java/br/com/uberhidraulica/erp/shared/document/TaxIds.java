package br.com.uberhidraulica.erp.shared.document;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * CPF e CNPJ — fonte única de normalização, validação e máscara para cadastros, buscas e integrações.
 *
 * <p>O CNPJ aceita o formato alfanumérico da Receita Federal (IN RFB 2.229/2024, NT Conjunta 2025.001): 12 posições
 * alfanuméricas seguidas de dois dígitos verificadores numéricos, calculados pelo mesmo módulo 11 com o valor de cada
 * caractere igual ao seu código ASCII menos 48 — para algarismos é o próprio dígito, então o CNPJ numérico segue
 * idêntico. Letras minúsculas viram maiúsculas.</p>
 *
 * <p>Na normalização só saem os separadores de máscara ({@code . / -}) e espaços; qualquer outro caractere torna o
 * documento inválido em vez de ser descartado em silêncio. Nada aqui remove letras: um CNPJ alfanumérico continua
 * com as suas letras.</p>
 */
public final class TaxIds {
    private static final int[] CNPJ_WEIGHTS_1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final int[] CNPJ_WEIGHTS_2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final Pattern SEPARATORS = Pattern.compile("[./\\s-]");
    private static final Pattern CPF = Pattern.compile("[0-9]{11}");
    private static final Pattern CNPJ = Pattern.compile("[0-9A-Z]{12}[0-9]{2}");

    private TaxIds() {}

    /** Documento informado com caractere que não é algarismo, letra (CNPJ) nem separador de máscara. */
    public static final class InvalidCharacterException extends IllegalArgumentException {
        InvalidCharacterException() { super("Documento contém caracteres inválidos"); }
    }

    /**
     * Forma armazenada: sem máscara e em maiúsculas; {@code null} para ausente ou em branco.
     *
     * @throws InvalidCharacterException quando sobra algo além de algarismos e letras
     */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String stripped = SEPARATORS.matcher(raw).replaceAll("").toUpperCase(Locale.ROOT);
        if (!stripped.chars().allMatch(c -> (c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z'))) throw new InvalidCharacterException();
        return stripped.isEmpty() ? null : stripped;
    }

    /** Igual a {@link #normalize}, mas devolve {@code null} em vez de lançar; útil para busca e consulta. */
    public static String normalizeOrNull(String raw) {
        try {
            return normalize(raw);
        } catch (InvalidCharacterException invalid) {
            return null;
        }
    }

    public static boolean isValidCpf(String value) {
        String cpf = normalizeOrNull(value);
        if (cpf == null || !CPF.matcher(cpf).matches() || cpf.chars().distinct().count() == 1) return false;
        return cpf.charAt(9) - '0' == cpfDigit(cpf, 9) && cpf.charAt(10) - '0' == cpfDigit(cpf, 10);
    }

    public static boolean isValidCnpj(String value) {
        String cnpj = normalizeOrNull(value);
        if (cnpj == null || !CNPJ.matcher(cnpj).matches() || cnpj.chars().distinct().count() == 1) return false;
        return cnpj.charAt(12) - '0' == cnpjDigit(cnpj, 12, CNPJ_WEIGHTS_1) && cnpj.charAt(13) - '0' == cnpjDigit(cnpj, 13, CNPJ_WEIGHTS_2);
    }

    /** CNPJ alfanumérico: tem ao menos uma letra nas 12 primeiras posições. */
    public static boolean isAlphanumericCnpj(String value) {
        String cnpj = normalizeOrNull(value);
        return cnpj != null && CNPJ.matcher(cnpj).matches() && cnpj.chars().anyMatch(Character::isLetter);
    }

    /** {@code 000.000.000-00} ou {@code 00.000.000/0000-00}; outro tamanho volta normalizado, sem máscara. */
    public static String format(String value) {
        String id = normalizeOrNull(value);
        if (id == null) return value;
        if (id.length() == 14)
            return id.substring(0, 2) + "." + id.substring(2, 5) + "." + id.substring(5, 8) + "/" + id.substring(8, 12) + "-" + id.substring(12);
        if (id.length() == 11)
            return id.substring(0, 3) + "." + id.substring(3, 6) + "." + id.substring(6, 9) + "-" + id.substring(9);
        return id;
    }

    /** Para logs: só os dois últimos caracteres. */
    public static String redact(String value) {
        String id = normalizeOrNull(value);
        if (id == null) return null;
        return "*".repeat(Math.max(0, id.length() - 2)) + id.substring(Math.max(0, id.length() - 2));
    }

    private static int cnpjDigit(String cnpj, int length, int[] weights) {
        int sum = 0;
        for (int i = 0; i < length; i++) sum += (cnpj.charAt(i) - '0') * weights[i];
        int remainder = sum % 11;
        return remainder < 2 ? 0 : 11 - remainder;
    }

    private static int cpfDigit(String cpf, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) sum += (cpf.charAt(i) - '0') * (length + 1 - i);
        int remainder = (sum * 10) % 11;
        return remainder == 10 ? 0 : remainder;
    }
}
