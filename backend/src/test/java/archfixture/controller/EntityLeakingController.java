package archfixture.controller;

import java.util.List;

import org.springframework.web.bind.annotation.RestController;

import archfixture.domain.entity.FixtureEntity;

/** Exemplo para o ArchitectureTest: devolve entidade na resposta em vez de DTO (quebra CS-04). */
@RestController
public class EntityLeakingController {

    public List<FixtureEntity> list() {
        return List.of();
    }
}
