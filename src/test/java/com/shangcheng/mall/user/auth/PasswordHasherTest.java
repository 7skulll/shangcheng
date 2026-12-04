package com.shangcheng.mall.user.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher();

    @Test
    void hashesAndVerifiesWithUniqueSalts() {
        String h1 = hasher.hash("Secret123!");
        String h2 = hasher.hash("Secret123!");

        assertThat(h1).startsWith("pbkdf2$").isNotEqualTo(h2);
        assertThat(hasher.matches("Secret123!", h1)).isTrue();
        assertThat(hasher.matches("Secret123!", h2)).isTrue();
        assertThat(hasher.matches("WrongPass!", h1)).isFalse();
        assertThat(hasher.matches("Secret123!", "invalid")).isFalse();
    }
}
