package id.cbs.syariah.branch;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@Testcontainers
class BranchesTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    Branches branches;

    @Test
    void theSeededHeadOfficeBranchExists() {
        assertThat(branches.exists("001")).isTrue();
    }

    @Test
    void unknownBranchCodesDoNotExist() {
        assertThat(branches.exists("999")).isFalse();
        assertThat(branches.exists("")).isFalse();
        assertThat(branches.exists(null)).isFalse();
    }
}
