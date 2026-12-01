package br.com.uberhidraulica.erp.crm.domain;

import java.util.List;
import java.util.Locale;

/**
 * Critério de busca de clientes.
 *
 * <p>O texto livre casa com nome/razão social (sem diferenciar maiúsculas) e com placa de veículo
 * vinculado; quando não contém letras, também com telefone. CPF/CNPJ casa com ou sem máscara, inclusive o CNPJ
 * alfanumérico, sempre que o texto for só algarismos, letras e separadores de documento e tiver algum algarismo.</p>
 */
public record CustomerSearch(String text, Customer.PersonType personType, Customer.Status status, int page, int size) {
    public static final int MAX_SIZE = 100;

    public CustomerSearch {
        text = text == null || text.isBlank() ? null : text.trim();
        if (page < 0) throw Customer.invalid("Página inválida");
        if (size < 1 || size > MAX_SIZE) throw Customer.invalid("Tamanho de página deve estar entre 1 e " + MAX_SIZE);
    }

    /** Dígitos para CPF/CNPJ e telefone; texto com letras (nome, placa) não busca por documento. */
    public String digits() {
        if (text == null || text.codePoints().anyMatch(Character::isLetter)) return null;
        return emptyToNull(text.replaceAll("[^0-9]", ""));
    }

    /** Documento sem máscara, em maiúsculas, para casar com o valor armazenado; nulo quando o texto não parece documento. */
    public String documentTerm() {
        if (text == null || !text.matches("[0-9A-Za-z./\\s-]+") || text.chars().noneMatch(Character::isDigit)) return null;
        return emptyToNull(text.replaceAll("[./\\s-]", "").toUpperCase(Locale.ROOT));
    }

    public String plate() { return text == null ? null : emptyToNull(text.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT)); }

    private static String emptyToNull(String value) { return value.isEmpty() ? null : value; }

    public record Page<T>(List<T> items, long totalItems, int page, int size) {
        public Page { items = List.copyOf(items); }
        public int totalPages() { return (int) ((totalItems + size - 1) / size); }
    }
}
