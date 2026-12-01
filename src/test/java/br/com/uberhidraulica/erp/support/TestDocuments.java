package br.com.uberhidraulica.erp.support;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * CPF sintético válido para testes de integração (BUG-004: o cadastro de cliente confere o dígito verificador).
 *
 * <p>Cada "semente" (o número fictício que o teste já usava) vira sempre o mesmo CPF válido, e sementes diferentes
 * viram CPFs diferentes — a unicidade que os testes exercitavam continua a mesma. Nenhum é CPF de pessoa real
 * conhecida: a base é uma sequência a partir de 900.000.001.</p>
 */
public final class TestDocuments {
    private static final Map<String, String> CPFS = new ConcurrentHashMap<>();
    private static final AtomicInteger NEXT = new AtomicInteger(900_000_001);

    private TestDocuments() {}

    public static String cpf(String seed) {
        return CPFS.computeIfAbsent(seed, ignored -> withCheckDigits(String.format("%09d", NEXT.getAndIncrement())));
    }

    static String withCheckDigits(String base9) {
        int first = digit(base9, 9);
        int second = digit(base9 + first, 10);
        return base9 + first + second;
    }

    private static int digit(String value, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) sum += (value.charAt(i) - '0') * (length + 1 - i);
        int remainder = (sum * 10) % 11;
        return remainder == 10 ? 0 : remainder;
    }
}
