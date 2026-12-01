package br.com.uberhidraulica.erp.purchasing.domain.nfe;

import br.com.uberhidraulica.erp.shared.document.TaxIds;

import java.util.Locale;

/**
 * CPF e CNPJ. O CNPJ aceita o formato alfanumérico (NT Conjunta 2025.001): 12 posições alfanuméricas seguidas de
 * dois dígitos verificadores numéricos, calculados com o mesmo módulo 11 usando como valor de cada caractere o
 * código ASCII menos 48 — para números o valor é o próprio dígito, então CNPJ numérico segue idêntico.
 *
 * <p>Leitura de XML de NF-e: a normalização aqui é tolerante (o XML já vem sem máscara). Validação e máscara
 * delegam a {@link TaxIds}, a regra única do sistema; cadastros usam {@link TaxIds#normalize}, que é estrita.</p>
 */
public final class BrazilianTaxId {

    private BrazilianTaxId() {}

    /** Remove máscara e normaliza para maiúsculas; null permanece null. */
    public static String normalize(String raw) {
        if (raw == null) return null;
        return raw.replaceAll("[^0-9A-Za-z]", "").toUpperCase(Locale.ROOT);
    }

    public static boolean isValidCnpj(String value) { return TaxIds.isValidCnpj(normalize(value)); }

    public static boolean isValidCpf(String value) { return TaxIds.isValidCpf(normalize(value)); }

    /** CNPJ (14 posições) ou CPF (11 dígitos) válido. */
    public static boolean isValid(String value) { return isValidCnpj(value) || isValidCpf(value); }

    public static String format(String value) { return TaxIds.format(normalize(value)); }
}
