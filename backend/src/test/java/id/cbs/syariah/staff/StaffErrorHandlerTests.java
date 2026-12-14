package id.cbs.syariah.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

/** The race path: two requests pass the service's pre-check and the database rejects the second. */
class StaffErrorHandlerTests {

    final StaffErrorHandler handler = new StaffErrorHandler();
    final ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest("POST", "/api/users"));

    /** Shaped like the exception Boot's jOOQ translator produces from a Postgres unique violation. */
    static DuplicateKeyException violation(String constraint) {
        var driver = new SQLException(
                "ERROR: duplicate key value violates unique constraint \"" + constraint + "\"\n"
                        + "  Detail: Key (lower(email))=(uji01@contoh.test) already exists.", "23505");
        return new DuplicateKeyException("jOOQ; SQL [insert into staff_member ...]", driver);
    }

    @Test
    void usernameConstraintBecomes409OnUsername() {
        var problem = handler.duplicateKey(violation("staff_member_username_key"), request);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getProperties()).containsEntry("errors", Map.of("username", "already exists"));
    }

    @Test
    void emailConstraintBecomes409OnEmail() {
        var problem = handler.duplicateKey(violation("staff_member_email_key"), request);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getProperties()).containsEntry("errors", Map.of("email", "already exists"));
    }

    @Test
    void theDuplicateValueIsNotReturned() {
        var problem = handler.duplicateKey(violation("staff_member_email_key"), request);

        assertThat(problem.getDetail()).doesNotContain("uji01@contoh.test");
        assertThat(String.valueOf(problem.getProperties())).doesNotContain("uji01@contoh.test");
    }

    @Test
    void otherConstraintsAreRethrown() {
        var other = violation("some_other_key");

        assertThatThrownBy(() -> handler.duplicateKey(other, request)).isSameAs(other);
    }
}
