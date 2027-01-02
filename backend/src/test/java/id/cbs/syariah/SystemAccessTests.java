package id.cbs.syariah;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.ledger.DayClosing;
import id.cbs.syariah.security.SystemActor;
import id.cbs.syariah.security.TenantScope;
import org.junit.jupiter.api.Test;

/**
 * Issue #21, R21: who may act for a tenant with no login, and who may close its day. A new use is a
 * decision for a review, made by changing this list.
 */
class SystemAccessTests {

    static final String ROOT = "id.cbs.syariah.";
    static final JavaClasses CLASSES = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("id.cbs.syariah");

    @Test
    void theApplicationsClassesAreRead() {
        assertThat(CLASSES.contain(TenantScope.class)).isTrue();
        assertThat(CLASSES.contain(SystemAccessTests.class)).isFalse();
    }

    @Test
    void onlyEodEntersATenantWithoutALogin() {
        noClasses().that().resideOutsideOfPackages(ROOT + "security..", ROOT + "eod..")
                .should().dependOnClassesThat().belongToAnyOf(TenantScope.class)
                .check(CLASSES);
    }

    @Test
    void onlyModulesThatRecordTheSystemKnowIt() {
        noClasses().that().resideOutsideOfPackages(ROOT + "security..", ROOT + "eod..", ROOT + "audit..", ROOT + "ledger..",
                        ROOT + "approval..")
                .should().dependOnClassesThat().belongToAnyOf(SystemActor.class)
                .check(CLASSES);
    }

    @Test
    void onlyEodClosesADay() {
        noClasses().that().resideOutsideOfPackages(ROOT + "eod..", ROOT + "businessdate..")
                .should().callMethodWhere(describe("it changes or locks the closing day", call ->
                        call.getTargetOwner().isAssignableTo(ClosingDay.class) && !call.getName().equals("current")))
                .check(CLASSES);
        noClasses().that().resideOutsideOfPackages(ROOT + "eod..", ROOT + "ledger..")
                .should().dependOnClassesThat().belongToAnyOf(DayClosing.class)
                .check(CLASSES);
    }
}
