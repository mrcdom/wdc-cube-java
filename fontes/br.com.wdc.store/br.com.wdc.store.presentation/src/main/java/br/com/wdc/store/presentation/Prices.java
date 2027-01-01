package br.com.wdc.store.presentation;

/** How a price reads wherever the presentation writes one itself (a confirmation, a file): US dollars. */
public final class Prices {

    private Prices() {
    }

    /**
     * {@code amount} as a price reads, in US dollars with two decimals and grouped thousands: {@code $1,234.50},
     * {@code -$5.00}. Beyond what cents in a {@code long} hold (a typed {@code 1e300}), the number as it is.
     */
    public static String usd(double amount) {
        if (!Double.isFinite(amount) || Math.abs(amount) >= 1e15) {
            return "$" + amount;
        }
        var cents = Math.round(amount * 100);
        var digits = Long.toString(Math.abs(cents) / 100);
        var whole = new StringBuilder();
        for (var i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) {
                whole.append(',');
            }
            whole.append(digits.charAt(i));
        }
        var rest = Math.abs(cents) % 100;
        return (cents < 0 ? "-$" : "$") + whole + "." + (rest < 10 ? "0" : "") + rest;
    }

}
