package archfixture.domain.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/** Exemplo para o ArchitectureTest: entidade que o EntityLeakingController devolve (CS-04). */
@Entity
public class FixtureEntity {

    @Id
    Long id;
}
