package com.cashme;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RestController;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.lang.syntax.elements.ClassesShouldConjunction;

import jakarta.persistence.Entity;

/**
 * Regras de código da casa que dá para checar no bytecode (spec 003, US-04). Cada regra roda no código da API e
 * também num exemplo que a quebra, em {@code src/test/java/archfixture/} (fora de com.cashme para o Spring e o
 * Hibernate não carregarem os exemplos): uma regra que parar de pegar o seu exemplo quebra o teste.
 */
class ArchitectureTest {

    static final JavaClasses API = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("com.cashme");
    static final JavaClasses FIXTURES = new ClassFileImporter().importPackages("archfixture");

    /** Controller falando direto com o repositório num CRUD sem regra é permitido (ADR-0001); o contrário não. */
    static final ArchRule CS03_LAYERS_DONT_GO_BACKWARDS = CompositeArchRule
            .of(noClasses().that().resideInAnyPackage("..service..", "..repository..")
                    .should().dependOnClassesThat().resideInAPackage("..controller.."))
            .and(noClasses().that().resideInAPackage("..repository..")
                    .should().dependOnClassesThat().resideInAPackage("..service.."))
            .because("CS-03: as camadas não andam para trás (controller → service → repository)");

    // Só os públicos viram resposta; helpers privados como CardController.findCard podem devolver a entidade.
    static final ArchRule CS04_NO_ENTITY_IN_RESPONSE = methods().that().arePublic().and().areDeclaredInClassesThat()
            .areAnnotatedWith(RestController.class)
            .should(new ArchCondition<JavaMethod>("não devolver entidade JPA") {
                @Override
                public void check(JavaMethod method, ConditionEvents events) {
                    method.getReturnType().getAllInvolvedRawTypes().stream()
                            .filter(type -> type.isAnnotatedWith(Entity.class))
                            .forEach(type -> events.add(SimpleConditionEvent.violated(method,
                                    method.getFullName() + " devolve a entidade " + type.getName())));
                }
            })
            .because("CS-04: a API responde com DTOs, nunca com entidades");

    static final Set<String> FLOATING_POINT = Set.of("double", "float", "java.lang.Double", "java.lang.Float");

    // shortcut: variável local não aparece no bytecode que o ArchUnit lê; se um double local virar problema, a revisão pega.
    static final ArchRule CS05_NO_FLOATING_POINT_MONEY = CompositeArchRule
            .of(classes().should(new ArchCondition<JavaClass>("não ter campo, parâmetro ou retorno em ponto flutuante") {
                @Override
                public void check(JavaClass javaClass, ConditionEvents events) {
                    for (JavaField field : javaClass.getFields()) {
                        if (FLOATING_POINT.contains(field.getRawType().getName())) {
                            events.add(SimpleConditionEvent.violated(field, field.getFullName() + " é ponto flutuante"));
                        }
                    }
                    for (JavaCodeUnit unit : javaClass.getCodeUnits()) {
                        if (FLOATING_POINT.contains(unit.getRawReturnType().getName())
                                || unit.getRawParameterTypes().stream().anyMatch(t -> FLOATING_POINT.contains(t.getName()))) {
                            events.add(SimpleConditionEvent.violated(unit, unit.getFullName() + " usa ponto flutuante"));
                        }
                    }
                }
            }))
            .and(noClasses().should().callMethodWhere(DescribedPredicate.describe(
                    "BigDecimal.doubleValue(), floatValue() ou valueOf(double)", ArchitectureTest::floatingPointConversion))
                    .orShould().callConstructor(BigDecimal.class, double.class))
            .because("CS-05: dinheiro é BigDecimal, nunca double ou float");

    /**
     * Exceções da CS-05, cada uma com o motivo (RF-09):
     * SpreadsheetParser.number: o POI só entrega célula numérica como double, e valueOf(double) usa a menor forma
     * decimal (12.9, não 12.899...). Aprovada pelo dono do projeto em 2026-12-22.
     */
    static final Set<String> CS05_EXCEPTIONS = Set.of(
            "com.cashme.importer.service.SpreadsheetParser.number(org.apache.poi.ss.usermodel.Cell)");

    private static boolean floatingPointConversion(JavaMethodCall call) {
        if (!call.getTargetOwner().isEquivalentTo(BigDecimal.class)
                || CS05_EXCEPTIONS.contains(call.getOrigin().getFullName())) {
            return false;
        }
        String name = call.getName();
        return name.equals("doubleValue") || name.equals("floatValue")
                || (name.equals("valueOf") && call.getTarget().getRawParameterTypes().getFirst().getName().equals("double"));
    }

    static final ArchRule CS06_NOW_ONLY_WITH_CLOCK = nowWithoutClock()
            .because("CS-06: \"agora\" só pelo Clock da aplicação (now(clock) ou clock.instant())");

    private static ClassesShouldConjunction nowWithoutClock() {
        ClassesShouldConjunction rule = noClasses().should().callMethod(System.class, "currentTimeMillis");
        for (Class<?> type : List.of(LocalDate.class, LocalDateTime.class, LocalTime.class, Instant.class,
                ZonedDateTime.class, OffsetDateTime.class, YearMonth.class)) {
            rule = rule.orShould().callMethod(type, "now").orShould().callMethod(type, "now", ZoneId.class);
        }
        return rule;
    }

    @Test
    void codigoDaApiSegueAsRegras() {
        CS03_LAYERS_DONT_GO_BACKWARDS.check(API);
        CS04_NO_ENTITY_IN_RESPONSE.check(API);
        CS05_NO_FLOATING_POINT_MONEY.check(API);
        CS06_NOW_ONLY_WITH_CLOCK.check(API);
    }

    @Test
    void camadaParaTrasEAcusada() {
        assertThatThrownBy(() -> CS03_LAYERS_DONT_GO_BACKWARDS.check(FIXTURES)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("CS-03").hasMessageContaining("archfixture.repository.BackwardsRepository");
    }

    @Test
    void entidadeNaRespostaEAcusada() {
        assertThatThrownBy(() -> CS04_NO_ENTITY_IN_RESPONSE.check(FIXTURES)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("CS-04").hasMessageContaining("archfixture.controller.EntityLeakingController");
    }

    @Test
    void pontoFlutuanteEAcusado() {
        assertThatThrownBy(() -> CS05_NO_FLOATING_POINT_MONEY.check(FIXTURES)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("CS-05").hasMessageContaining("archfixture.service.FloatAndClocklessService");
    }

    @Test
    void nowSemClockEAcusado() {
        assertThatThrownBy(() -> CS06_NOW_ONLY_WITH_CLOCK.check(FIXTURES)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("CS-06").hasMessageContaining("archfixture.service.FloatAndClocklessService");
    }
}
