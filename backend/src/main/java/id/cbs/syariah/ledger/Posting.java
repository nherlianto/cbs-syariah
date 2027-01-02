package id.cbs.syariah.ledger;

import java.util.List;
import java.util.Objects;

/**
 * One call to {@link Ledger#post}: what happened, to which product, and the amounts by role.
 *
 * @param transactionType the kind of business event, which with the product selects the template
 * @param product the product code of the account involved, e.g. {@code TABUNGAN_WADIAH}
 * @param idempotencyKey chosen by the caller, unique per tenant; posting again with it returns the
 *     journal already posted (at most {@value #MAX_TEXT_LENGTH} characters, not starting with {@code REVERSAL:})
 * @param reference the caller's business record, shown with the journal (at most
 *     {@value #MAX_TEXT_LENGTH} characters)
 * @param amounts at least one amount by role, each with its branch, in the order the lines are wanted
 */
public record Posting(
        TransactionType transactionType, String product, String idempotencyKey, String reference,
        List<PostingAmount> amounts) {

    public static final int MAX_TEXT_LENGTH = 100;

    /** Starts the key of every reversal, which the ledger makes itself. */
    static final String REVERSAL_KEY_PREFIX = "REVERSAL:";

    public Posting {
        Objects.requireNonNull(transactionType, "transactionType");
        Codes.requireCode(product, "product");
        requireText(idempotencyKey, "idempotencyKey");
        if (idempotencyKey.startsWith(REVERSAL_KEY_PREFIX)) {
            throw new IllegalArgumentException("An idempotencyKey must not start with " + REVERSAL_KEY_PREFIX);
        }
        requireText(reference, "reference");
        amounts = List.copyOf(Objects.requireNonNull(amounts, "amounts"));
        if (amounts.isEmpty()) {
            throw new IllegalArgumentException("A posting needs at least one amount");
        }
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > MAX_TEXT_LENGTH || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(
                    name + " must be 1 to " + MAX_TEXT_LENGTH + " characters, not blank, without control characters");
        }
    }
}
