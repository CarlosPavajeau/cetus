package com.cantte.cetus.api.auth;

import com.cantte.cetus.domain.dian.Hashing;
import com.cantte.cetus.domain.model.Environment;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** API keys look like cetus_test_XXXX / cetus_live_XXXX. Only the SHA-256 hash is stored. */
public final class ApiKeys {

    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int SECRET_LENGTH = 40;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern FORMAT = Pattern.compile("cetus_("
            + Arrays.stream(Environment.values())
                    .map(environment -> environment.name().toLowerCase(Locale.ROOT))
                    .collect(Collectors.joining("|"))
            + ")_[A-Za-z0-9]{" + SECRET_LENGTH + "}");

    private ApiKeys() {}

    public static String generate(Environment environment) {
        StringBuilder key = new StringBuilder("cetus_")
                .append(environment.name().toLowerCase(Locale.ROOT))
                .append('_');
        for (int i = 0; i < SECRET_LENGTH; i++) {
            key.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return key.toString();
    }

    /** Whether {@code key} could be one {@link #generate} made; anything else is refused without a lookup. */
    public static boolean wellFormed(String key) {
        return FORMAT.matcher(key).matches();
    }

    public static String hash(String key) {
        return Hashing.sha256Hex(key.getBytes(StandardCharsets.UTF_8));
    }

    public static String prefix(String key) {
        return key.substring(0, Math.min(key.length(), 18));
    }
}
