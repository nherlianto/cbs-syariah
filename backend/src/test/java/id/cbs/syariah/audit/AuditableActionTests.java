package id.cbs.syariah.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import id.cbs.syariah.security.SystemActor;
import id.cbs.syariah.shared.Money;
import org.junit.jupiter.api.Test;

/** The audit event (issue #6, AC2 and AC5). Test data is synthetic. */
class AuditableActionTests {

    static final LocalDate BUSINESS_DATE = LocalDate.of(2020, 1, 2);
    static final Instant NOW = Instant.parse("2020-01-03T03:00:00Z");

    static AuditableAction action(Map<String, Object> before, Map<String, Object> after, Long approvalRequestId) {
        return new AuditableAction("STAFF_MEMBER_UPDATED", "STAFF_MEMBER", "7", "ujia", "ujia.hq", "002",
                BUSINESS_DATE, NOW, before, after, approvalRequestId);
    }

    // AC2

    @Test
    void carriesBeforeAfterAndApprovalRequest() {
        var a = action(Map.of("fullName", "Lama"), Map.of("fullName", "Baru"), 42L);

        assertThat(a.tenantId()).isEqualTo("ujia");
        assertThat(a.before()).isEqualTo(Map.of("fullName", "Lama"));
        assertThat(a.after()).isEqualTo(Map.of("fullName", "Baru"));
        assertThat(a.approvalRequestId()).isEqualTo(42L);
    }

    @Test
    void beforeAfterAndApprovalRequestAreNullWhereTheyDoNotApply() {
        var a = action(null, null, null);

        assertThat(a.before()).isNull();
        assertThat(a.after()).isNull();
        assertThat(a.approvalRequestId()).isNull();
    }

    @Test
    void whoWhereAndWhenAreRequired() {
        assertThatThrownBy(() -> new AuditableAction(null, "Y", null, "ujia", "u", "001", BUSINESS_DATE, NOW, null, null, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("action");
        assertThatThrownBy(() -> new AuditableAction("X", null, null, "ujia", "u", "001", BUSINESS_DATE, NOW, null, null, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("subjectType");
        assertThatThrownBy(() -> new AuditableAction("X", "Y", null, null, "u", "001", BUSINESS_DATE, NOW, null, null, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("tenantId");
        assertThatThrownBy(() -> new AuditableAction("X", "Y", null, "ujia", null, "001", BUSINESS_DATE, NOW, null, null, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("username");
        assertThatThrownBy(() -> new AuditableAction("X", "Y", null, "ujia", "u", "001", null, NOW, null, null, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("businessDate");
        assertThatThrownBy(() -> new AuditableAction("X", "Y", null, "ujia", "u", "001", BUSINESS_DATE, null, null, null, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("occurredAt");
    }

    @Test
    void aStaffMembersActionNeedsTheirBranch() {
        assertThatThrownBy(() -> new AuditableAction("X", "Y", null, "ujia", "u", null, BUSINESS_DATE, NOW, null, null, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("branchCode");
        assertThat(action(null, null, null).actorKind()).isEqualTo(AuditableAction.ActorKind.STAFF);
    }

    /** A Platform Operator onboarding a tenant belongs to no branch (issue #12). */
    @Test
    void aPlatformOperatorsActionHasNoBranch() {
        var a = AuditableAction.byPlatformOperator("X", "Y", "7", "ujia", "platform.op1", BUSINESS_DATE, NOW, null, Map.of("a", 1));

        assertThat(a.branchCode()).isNull();
        assertThat(a.actorKind()).isEqualTo(AuditableAction.ActorKind.PLATFORM_OPERATOR);
        assertThat(a.username()).isEqualTo("platform.op1");
        assertThatThrownBy(() -> new AuditableAction("X", "Y", null, "ujia", "platform.op1", "001", BUSINESS_DATE, NOW,
                null, null, null, AuditableAction.ActorKind.PLATFORM_OPERATOR))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("branch");
    }

    /** EOD acts with no staff member, so with no branch either (issue #21, R18). */
    @Test
    void aSystemActionHasNoBranch() {
        var a = AuditableAction.bySystem(SystemActor.EOD, "X", "Y", "7", "ujia", BUSINESS_DATE, NOW, Map.of("a", 1), 42L);

        assertThat(a.username()).isEqualTo("EOD");
        assertThat(a.branchCode()).isNull();
        assertThat(a.actorKind()).isEqualTo(AuditableAction.ActorKind.SYSTEM);
        assertThat(a.approvalRequestId()).isEqualTo(42L);
        assertThatThrownBy(() -> new AuditableAction("X", "Y", null, "ujia", "EOD", "001", BUSINESS_DATE, NOW,
                null, null, null, AuditableAction.ActorKind.SYSTEM))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("branch");
    }

    @Test
    void beforeAndAfterAreCopiedSoTheEventCannotChangeAfterPublishing() {
        var after = new HashMap<String, Object>();
        after.put("fullName", "Baru");
        var a = action(null, after, null);

        after.put("fullName", "Diubah");

        assertThat(a.after()).containsEntry("fullName", "Baru");
        assertThatThrownBy(() -> a.after().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
    }

    // AC5

    @Test
    void secretsInBeforeAndAfterAreRedactedAtAnyDepth() {
        var a = action(
                Map.of("password", "rahasia1", "fullName", "Staf Uji"),
                Map.of("credentials", Map.of("accessToken", "eyJ.abc", "clientSecret", "s3cr3t", "PIN_hint", "ok"),
                        "history", List.of(Map.of("apiKey", "k-123", "note", "biasa"))),
                null);

        assertThat(a.before()).containsEntry("password", "[REDACTED]").containsEntry("fullName", "Staf Uji");
        assertThat(a.after().get("credentials")).isEqualTo("[REDACTED]");
        assertThat(a.after().get("history")).isEqualTo(List.of(Map.of("apiKey", "[REDACTED]", "note", "biasa")));
        assertThat(a.toString()).doesNotContain("rahasia1", "eyJ.abc", "s3cr3t", "k-123");
    }

    /** A secret inside an object or array would slip past key-based redaction, so such values are refused. */
    @Test
    void valuesRedactionCannotLookInsideAreRefused() {
        record Login(String username, String password) {}

        assertThatThrownBy(() -> action(null, Map.of("login", new Login("u", "rahasia1")), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("login")
                .hasMessageNotContaining("rahasia1");
        assertThatThrownBy(() -> action(Map.of("names", List.of((Object) new Object[] {"x"})), null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void scalarValuesAreKeptAsTheyAre() {
        var a = action(null, Map.of("text", "x", "count", 2L, "amount", new java.math.BigDecimal("1.50"), "flag", true,
                "date", BUSINESS_DATE, "at", NOW, "unit", java.time.temporal.ChronoUnit.DAYS), null);

        assertThat(a.after()).containsEntry("count", 2L).containsEntry("amount", new java.math.BigDecimal("1.50"))
                .containsEntry("flag", true).containsEntry("date", BUSINESS_DATE).containsEntry("at", NOW)
                .containsEntry("unit", java.time.temporal.ChronoUnit.DAYS);
    }

    @Test
    void redactionMatchesKeysIgnoringCaseAndSeparators() {
        var a = action(null, Map.of("Pass_Word", "a", "refresh-token", "b", "SECRET", "c", "privateKey", "d",
                "branchCode", "001"), null);

        assertThat(a.after()).containsEntry("Pass_Word", "[REDACTED]")
                .containsEntry("refresh-token", "[REDACTED]")
                .containsEntry("SECRET", "[REDACTED]")
                .containsEntry("privateKey", "[REDACTED]")
                .containsEntry("branchCode", "001");
    }

    @Test
    void bankingAndSessionSecretsAreRedacted() {
        var keys = List.of("pin", "newPin", "atm_pin", "otp", "otpCode", "cvv", "cvc", "Authorization", "bearer",
                "cookie", "sessionId", "signingKey", "encryptionKey", "privkey");
        var values = new HashMap<String, Object>();
        keys.forEach(key -> values.put(key, "s3cr3t"));

        var a = action(null, values, null);

        keys.forEach(key -> assertThat(a.after()).as(key).containsEntry(key, "[REDACTED]"));
    }

    /** Short secret names match a whole word, so ordinary banking terms that contain them are kept. */
    @Test
    void wordsThatMerelyContainAShortSecretNameAreKept() {
        var a = action(null, Map.of("pinjaman", "x", "shipping", "y", "spinner", "z", "otpimal", "w",
                "usahaSampingan", "v", "PINJAMANCode", "u"), null);

        assertThat(a.after()).containsEntry("pinjaman", "x").containsEntry("shipping", "y")
                .containsEntry("spinner", "z").containsEntry("otpimal", "w")
                .containsEntry("usahaSampingan", "v").containsEntry("PINJAMANCode", "u");
    }

    /** Review of #17: acronyms followed by a word, and spellings run together, were stored in clear text. */
    @Test
    void secretNamesWrittenAsAcronymsOrRunTogetherAreRedacted() {
        var keys = List.of("PINCode", "PINBlock", "newPIN", "OTPCode", "CVVNumber", "CVCCode", "pincode", "pinblock",
                "otpcode", "atmpin", "ATMPIN", "mpin", "MPIN", "mPin", "cvvnumber");
        var values = new HashMap<String, Object>();
        keys.forEach(key -> values.put(key, "123456"));

        var a = action(null, values, null);

        keys.forEach(key -> assertThat(a.after()).as(key).containsEntry(key, "[REDACTED]"));
    }

    /** Review of #17: a Money amount, which ledger and product audits will carry, made the whole action fail. */
    @Test
    void moneyIsRecordedAsItsExactAmount() {
        var a = action(Map.of("amount", Money.of("1500000.50")),
                Map.of("amounts", List.of(Money.of("0.01"), Money.of(250))), null);

        assertThat(a.before()).containsEntry("amount", "1500000.50");
        assertThat(a.after()).containsEntry("amounts", List.of("0.01", "250.00"));
    }

    /** Review of #17: NaN and infinity are not valid JSON, so the insert failed with an unhelpful database error. */
    @Test
    void numbersThatAreNotFiniteAreRefusedNamingTheirKey() {
        for (Number bad : List.<Number>of(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Float.NaN)) {
            assertThatThrownBy(() -> action(null, Map.of("ratio", bad), null))
                    .as(String.valueOf(bad))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("ratio");
        }
        assertThat(action(null, Map.of("ratio", 0.25d), null).after()).containsEntry("ratio", 0.25d);
    }

    @Test
    void nestedKeysThatAreNotStringsAreMatchedByTheirText() {
        enum Field { PASSWORD, FULL_NAME }
        var a = action(null, Map.of("login", Map.of(Field.PASSWORD, "rahasia1", Field.FULL_NAME, "Staf Uji")), null);

        assertThat(a.after().get("login")).isEqualTo(Map.of("PASSWORD", "[REDACTED]", "FULL_NAME", "Staf Uji"));
    }

    @Test
    void nestingDeeperThanTheLimitIsRefused() {
        Map<String, Object> deep = Map.of("leaf", "x");
        for (int i = 0; i < 20; i++) {
            deep = Map.of("n", deep);
        }
        Map<String, Object> tooDeep = deep;
        assertThatThrownBy(() -> action(null, tooDeep, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nested");

        var cyclic = new HashMap<String, Object>();
        cyclic.put("self", cyclic);
        assertThatThrownBy(() -> action(null, cyclic, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nestingUpToTheLimitIsKept() {
        Map<String, Object> deep = Map.of("leaf", "x");
        for (int i = 0; i < 10; i++) {
            deep = Map.of("n", deep);
        }

        assertThat(action(null, deep, null).after()).isEqualTo(deep);
    }
}
