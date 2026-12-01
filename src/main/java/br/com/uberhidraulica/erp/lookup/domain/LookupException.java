package br.com.uberhidraulica.erp.lookup.domain;

/** Falha de consulta com código estável para a interface; a mensagem é exibível ao operador. */
public class LookupException extends RuntimeException {
    public enum Kind { INVALID, NOT_FOUND, RATE_LIMITED, UNAVAILABLE }

    private final String code;
    private final Kind kind;

    public LookupException(String code, Kind kind, String message) {
        super(message);
        this.code = code;
        this.kind = kind;
    }

    public String code() { return code; }

    public Kind kind() { return kind; }
}
