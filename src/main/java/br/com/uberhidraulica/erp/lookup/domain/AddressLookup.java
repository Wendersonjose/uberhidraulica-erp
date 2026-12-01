package br.com.uberhidraulica.erp.lookup.domain;

/**
 * Endereço de um CEP, no vocabulário do cadastro.
 *
 * @param ibgeCode código do município no IBGE (7 dígitos), quando o provedor informa; não é o código da Receita
 * @param generic  CEP geral de município: sem logradouro nem bairro, que o operador completa à mão
 * @param provider quem respondeu ({@code BRASILAPI} ou {@code VIACEP})
 */
public record AddressLookup(String zipCode, String street, String district, String city, String state, String ibgeCode,
                            boolean generic, String provider) {}
