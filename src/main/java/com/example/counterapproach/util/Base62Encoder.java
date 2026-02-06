package com.example.counterapproach.util;

public final class Base62Encoder {

    private static final String ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final int BASE = ALPHABET.length();

    private Base62Encoder() {
    }

    public static String encode(long value, int minimumLength) {
        if (value < 0) {
            throw new IllegalArgumentException("Counter value cannot be negative");
        }

        StringBuilder builder = new StringBuilder();
        long current = value;

        do {
            builder.append(ALPHABET.charAt((int) (current % BASE)));
            current = current / BASE;
        } while (current > 0);

        while (builder.length() < minimumLength) {
            builder.append('0');
        }

        return builder.reverse().toString();
    }
}
