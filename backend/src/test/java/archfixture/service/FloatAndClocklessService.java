package archfixture.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Exemplo para o ArchitectureTest: dinheiro em double (quebra CS-05) e "hoje" sem o Clock (quebra CS-06). */
public class FloatAndClocklessService {

    double total;

    BigDecimal half() {
        return BigDecimal.valueOf(1.5);
    }

    LocalDate today() {
        return LocalDate.now();
    }
}
