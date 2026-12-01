/**
 * Núcleo compartilhado: regras puras, sem estado nem persistência, que mais de um módulo precisa aplicar
 * exatamente do mesmo jeito (ex.: CPF e CNPJ). Não depende de nenhum outro módulo.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Núcleo compartilhado", type = org.springframework.modulith.ApplicationModule.Type.OPEN)
package br.com.uberhidraulica.erp.shared;
