package id.cbs.syariah.deposit;

/** Account numbers: 11 digits in sequence, and a Luhn check digit, which reveals any one mistyped digit. */
final class AccountNumbers {

    static final String PATTERN = "[0-9]{12}";
    static final String MESSAGE = "must be 12 digits";

    private AccountNumbers() {}

    static String of(long sequence) {
        var digits = "%011d".formatted(sequence);
        return digits + checkDigit(digits);
    }

    private static int checkDigit(String digits) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(digits.length() - 1 - i) - '0';
            if (i % 2 == 0) {
                digit = digit * 2 > 9 ? digit * 2 - 9 : digit * 2;
            }
            sum += digit;
        }
        return (10 - sum % 10) % 10;
    }
}
