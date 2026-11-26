package com.foodstore;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.persistence.Entity;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.repository.Repository;
import org.springframework.web.bind.annotation.RestController;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

/** Enforces the modular-monolith rules from docs/01-architecture.md §3. */
class ArchitectureTest {

    /** Business modules. {@code common} is shared infrastructure and may be used by all. */
    private static final List<String> MODULES = List.of("auth", "customer", "catalog", "inventory", "cart",
            "checkout", "order", "payment", "shipping", "promotion", "notification", "reporting", "content",
            "review", "invoice");

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.foodstore");
    }

    @Test
    void controllersLiveInApiPackages() {
        classes().that().areAnnotatedWith(RestController.class)
                .should().resideInAPackage("..api..")
                .check(classes);
    }

    @Test
    void entitiesLiveInDomainPackages() {
        classes().that().areAnnotatedWith(Entity.class)
                .and().resideOutsideOfPackage("com.foodstore.common..")
                .should().resideInAPackage("..domain..")
                .check(classes);
    }

    @Test
    void repositoriesLiveInInfraPackages() {
        classes().that().areAssignableTo(Repository.class)
                .and().resideOutsideOfPackage("com.foodstore.common..")
                .should().resideInAPackage("..infra..")
                .check(classes);
    }

    @Test
    void controllersNeverReturnEntities() {
        noMethods().that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
                .should().haveRawReturnType(com.tngtech.archunit.base.DescribedPredicate.describe(
                        "an @Entity", (com.tngtech.archunit.core.domain.JavaClass c) -> c.isAnnotatedWith(Entity.class)))
                .check(classes);
    }

    @Test
    void controllersDoNotUseRepositoriesDirectly() {
        noClasses().that().resideInAPackage("..api..")
                .should().dependOnClassesThat().resideInAPackage("..infra..")
                .check(classes);
    }

    @Test
    void modulesOnlyTalkToEachOtherThroughApplicationServices() {
        for (String module : MODULES) {
            String own = "com.foodstore." + module + "..";
            noClasses().that().resideOutsideOfPackage(own)
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.foodstore." + module + ".domain..", "com.foodstore." + module + ".infra..")
                    .allowEmptyShould(true)
                    .check(classes);
        }
    }

    @Test
    void commonDoesNotDependOnBusinessModules() {
        noClasses().that().resideInAPackage("com.foodstore.common..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        MODULES.stream().map(m -> "com.foodstore." + m + "..").toArray(String[]::new))
                .check(classes);
    }
}
