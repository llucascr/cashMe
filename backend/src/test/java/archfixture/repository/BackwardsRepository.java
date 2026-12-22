package archfixture.repository;

import archfixture.controller.EntityLeakingController;

/** Exemplo para o ArchitectureTest: repositório que depende de controller (quebra CS-03). */
public class BackwardsRepository {

    EntityLeakingController controller;
}
