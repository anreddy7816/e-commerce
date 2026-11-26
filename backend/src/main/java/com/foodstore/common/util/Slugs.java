package com.foodstore.common.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** URL slugs: lowercase ASCII letters/digits separated by single hyphens. */
public final class Slugs {

    public static final String PATTERN = "^[a-z0-9]+(-[a-z0-9]+)*$";
    private static final Pattern VALID = Pattern.compile(PATTERN);

    private Slugs() {
    }

    /** {@code "A2 Cow Ghee – 500ml!"} → {@code "a2-cow-ghee-500ml"}. */
    public static String from(String text) {
        String ascii = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "");
        String slug = ascii.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (slug.length() > 150) {
            slug = slug.substring(0, 150).replaceAll("-+$", "");
        }
        return slug.isEmpty() ? "item" : slug;
    }

    public static boolean isValid(String slug) {
        return slug != null && VALID.matcher(slug).matches();
    }

    /** Appends {@code -2}, {@code -3}… until {@code taken} says the slug is free. */
    public static String unique(String base, Predicate<String> taken) {
        String candidate = base;
        int n = 2;
        while (taken.test(candidate)) {
            candidate = base + "-" + n++;
        }
        return candidate;
    }
}
