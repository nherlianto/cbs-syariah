package id.cbs.syariah.staff;

import id.cbs.syariah.security.StaffRole;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Keycloak users held in memory, with the same tenant rule as the real adapter: a user of another
 * tenant counts as missing. For tests that are not about Keycloak; {@link KeycloakWriteThroughTests}
 * covers the real one. Import {@link Config} to replace the real adapter in a Spring test.
 */
public class InMemoryStaffAccounts implements StaffAccounts {

    record Account(String tenantId, StaffAccount account) {}

    final Map<String, Account> accounts = new LinkedHashMap<>();
    final List<String> sessionsEnded = new ArrayList<>();
    /** When set, the next call fails as if Keycloak were down. */
    boolean failNextCall;

    @TestConfiguration
    public static class Config {
        @Bean
        @Primary
        InMemoryStaffAccounts inMemoryStaffAccounts() {
            return new InMemoryStaffAccounts();
        }
    }

    public synchronized void clear() {
        accounts.clear();
        sessionsEnded.clear();
        failNextCall = false;
    }

    private void maybeFail() {
        if (failNextCall) {
            failNextCall = false;
            throw new StaffAccountsUnavailableException("Keycloak is down (test)", null);
        }
    }

    @Override
    public synchronized void create(String tenantId, List<StaffAccount> newAccounts) {
        maybeFail();
        for (var account : newAccounts) {
            var existing = accounts.get(account.username());
            if (existing != null && !existing.tenantId().equals(tenantId)) {
                throw new DuplicateStaffMemberException("username");
            }
        }
        for (var account : newAccounts) {
            accounts.put(account.username(), new Account(tenantId, account));
        }
    }

    @Override
    public synchronized void update(String tenantId, StaffAccount account, boolean endSessions) {
        maybeFail();
        var existing = accounts.get(account.username());
        if (existing == null || !existing.tenantId().equals(tenantId)) {
            throw new StaffAccountNotFoundException();
        }
        accounts.put(account.username(), new Account(tenantId,
                new StaffAccount(account.username(), account.fullName(), account.email(), account.branchCode(),
                        existing.account().roles())));
        if (endSessions) {
            sessionsEnded.add(account.username());
        }
    }

    @Override
    public synchronized boolean tenantHasHqStaff(String tenantId, Set<String> retrying) {
        maybeFail();
        return accounts.values().stream()
                .anyMatch(a -> a.tenantId().equals(tenantId) && a.account().roles().contains(StaffRole.HQ));
    }
}
