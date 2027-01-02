package id.cbs.syariah;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import id.cbs.syariah.businessdate.ClosingDay;
import id.cbs.syariah.ledger.DayClosing;
import id.cbs.syariah.security.SystemActor;
import id.cbs.syariah.security.TenantScope;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Issue #21, R21: every class that may act for a tenant with no login, or close its day. A new use is a
 * decision for a review, made by adding the class here.
 */
class SystemAccessTests {

    static final JavaClasses CLASSES = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("id.cbs.syariah");

    /** The classes that use the type in any way, other than itself. */
    static Set<String> usersOf(Class<?> type) {
        return CLASSES.get(type).getDirectDependenciesToSelf().stream().map(Dependency::getOriginClass)
                .map(SystemAccessTests::outermost).filter(name -> !name.equals(type.getSimpleName())).collect(Collectors.toSet());
    }

    /** The classes that call, or refer to, one of the type's methods. */
    static Set<String> callersOf(Class<?> type, Predicate<String> method) {
        return CLASSES.get(type).getAccessesToSelf().stream().filter(access -> method.test(access.getName()))
                .map(JavaAccess::getOriginOwner).map(SystemAccessTests::outermost).collect(Collectors.toSet());
    }

    private static String outermost(JavaClass c) {
        return c.getEnclosingClass().map(SystemAccessTests::outermost).orElse(c.getSimpleName());
    }

    @Test
    void whoEntersATenantWithoutALogin() {
        assertThat(usersOf(TenantScope.class)).containsExactlyInAnyOrder("EodLauncher");
    }

    @Test
    void whoKnowsTheSystemActor() {
        assertThat(usersOf(SystemActor.class)).containsExactlyInAnyOrder(
                // acting as it
                "EodLauncher", "EodSteps", "TenantScope", "ThreadTenant",
                // recording it
                "AuditableAction", "AuditRecordWriter", "PostingService", "ApprovalSweep", "ApprovalExpiry", "ApprovalContext");
    }

    @Test
    void whoClosesADay() {
        assertThat(callersOf(ClosingDay.class, method -> !method.equals("current")))
                .containsExactlyInAnyOrder("EodRunHandler", "EodSteps");
        assertThat(callersOf(DayClosing.class, method -> true)).containsExactlyInAnyOrder("EodRunHandler", "EodSteps");
    }
}
