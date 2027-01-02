package id.cbs.syariah.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.cbs.syariah.shared.Money;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What a posting call must carry before the ledger looks at it. */
class PostingTests {

    static final List<PostingAmount> AMOUNTS = List.of(
            new PostingAmount("CASH", "001", Money.of(100)), new PostingAmount("CUSTOMER_ACCOUNT", "001", Money.of(100)));

    static Posting posting(String key, String reference, List<PostingAmount> amounts) {
        return new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT, "TABUNGAN_WADIAH", key, reference, amounts);
    }

    @Test
    void aWellFormedPostingIsAccepted() {
        assertThatCode(() -> posting("k".repeat(100), "r".repeat(100), AMOUNTS)).doesNotThrowAnyException();
    }

    @Test
    void theAmountsAreCopied() {
        var amounts = new ArrayList<>(AMOUNTS);
        var posting = posting("key-1", "ref-1", amounts);
        amounts.clear();

        assertThat(posting.amounts()).hasSize(2);
        assertThatThrownBy(() -> posting.amounts().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void everyPartIsRequired() {
        assertThatThrownBy(() -> new Posting(null, "TABUNGAN_WADIAH", "k", "r", AMOUNTS)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT, null, "k", "r", AMOUNTS))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> posting(null, "r", AMOUNTS)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> posting("k", null, AMOUNTS)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> posting("k", "r", null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void thereMustBeAtLeastOneAmount() {
        assertThatThrownBy(() -> posting("k", "r", List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    void keysAndReferencesMustNotBeBlank(String blank) {
        assertThatThrownBy(() -> posting(blank, "r", AMOUNTS)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> posting("k", blank, AMOUNTS)).isInstanceOf(IllegalArgumentException.class);
    }

    /** The inquiry refuses them in a filter, so a journal stored with one could not be found by its reference. */
    @ParameterizedTest
    @ValueSource(strings = {"TAB\0", "TAB\n1", "TAB\t1"})
    void keysAndReferencesHaveNoControlCharacters(String text) {
        assertThatThrownBy(() -> posting(text, "r", AMOUNTS)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> posting("k", text, AMOUNTS)).isInstanceOf(IllegalArgumentException.class);
    }

    /** Issue #20, R13: the keys of reversals are the ledger's own. */
    @Test
    void noPostingTakesTheKeyOfAReversal() {
        assertThatThrownBy(() -> posting("REVERSAL:1", "r", AMOUNTS)).isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> posting("k", "REVERSAL:1", AMOUNTS)).doesNotThrowAnyException();
    }

    @Test
    void keysAndReferencesAreAtMostOneHundredCharacters() {
        assertThatThrownBy(() -> posting("k".repeat(101), "r", AMOUNTS)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> posting("k", "r".repeat(101), AMOUNTS)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "tabungan_wadiah", "1TABUNGAN", "TABUNGAN WADIAH", "TABUNGAN-WADIAH"})
    void productsAreUpperCaseCodes(String product) {
        assertThatThrownBy(() -> new Posting(TransactionType.TABUNGAN_CASH_DEPOSIT, product, "k", "r", AMOUNTS))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void codesAreAtMostFortyCharacters() {
        assertThatCode(() -> new TransactionType("A".repeat(40))).doesNotThrowAnyException();
        assertThatThrownBy(() -> new TransactionType("A".repeat(41))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TransactionType("cash_deposit")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TransactionType(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void anAmountNeedsARoleAndABranch() {
        assertThatThrownBy(() -> new PostingAmount(null, "001", Money.of(1))).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PostingAmount("CASH", null, Money.of(1))).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PostingAmount("CASH", "001", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PostingAmount("cash", "001", Money.of(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PostingAmount("CASH", " ", Money.of(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PostingAmount("CASH", "12345678901", Money.of(1))).isInstanceOf(IllegalArgumentException.class);
    }
}
