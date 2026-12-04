package com.example.shareboxapp.ui;

import org.junit.Test;

import java.util.Base64;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public final class GoogleIdTokenRequestTest {
    @Test public void nonceUses256BitsOfRandomness() {
        String nonce = GoogleIdTokenRequest.generateNonce();
        assertEquals(32, Base64.getUrlDecoder().decode(nonce).length);
        assertNotEquals(nonce, GoogleIdTokenRequest.generateNonce());
    }

    @Test public void nonceHashUsesLowercaseHexSha256() throws Exception {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                GoogleIdTokenRequest.sha256Hex("abc"));
    }
}
