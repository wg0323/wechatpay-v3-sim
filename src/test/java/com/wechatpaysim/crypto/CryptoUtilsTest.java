package com.wechatpaysim.crypto;

import com.wechatpaysim.util.TimeUtils;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CryptoUtilsTest {

    @Test
    void should_sign_and_verify_when_using_rsa_key_pair() {
        KeyPair keyPair = RsaUtils.generateKeyPair();
        String privatePem = RsaUtils.toPrivatePem(keyPair.getPrivate());
        String publicPem = RsaUtils.toPublicPem(keyPair.getPublic());
        String content = "GET\n/v3/pay/transactions/out-trade-no/123?mchid=1900000001\n1700000000\nnonce\n\n";
        String signature = RsaUtils.sign(content, RsaUtils.parsePrivateKey(privatePem));
        assertTrue(RsaUtils.verify(content, signature, RsaUtils.parsePublicKey(publicPem)));
        assertFalse(RsaUtils.verify(content + "x", signature, RsaUtils.parsePublicKey(publicPem)));
    }

    @Test
    void should_encrypt_and_decrypt_when_using_aes_gcm() {
        String plaintext = "{\"out_trade_no\":\"ORDER_1\",\"amount\":{\"total\":100}}";
        String nonce = "abcdefghijkl";
        String encrypted = AesGcmUtils.encrypt("0123456789abcdef0123456789abcdef", "transaction", nonce, plaintext);
        String decrypted = AesGcmUtils.decrypt("0123456789abcdef0123456789abcdef", "transaction", nonce, encrypted);
        assertEquals(plaintext, decrypted);
    }

    @Test
    void should_reject_when_aad_or_ciphertext_tampered() {
        String plaintext = "{\"trade_state\":\"SUCCESS\"}";
        String nonce = "abcdefghijkl";
        String encrypted = AesGcmUtils.encrypt("0123456789abcdef0123456789abcdef", "transaction", nonce, plaintext);
        assertThrows(IllegalArgumentException.class, () -> AesGcmUtils.decrypt(
                "0123456789abcdef0123456789abcdef", "refund", nonce, encrypted));
        assertThrows(IllegalArgumentException.class, () -> AesGcmUtils.decrypt(
                "0123456789abcdef0123456789abcdee", "transaction", nonce, encrypted));
    }

    @Test
    void should_format_time_as_east_eight_iso_when_formatting() {
        String text = TimeUtils.format(0L);
        assertEquals("1970-01-01T08:00:00+08:00", text);
    }
}
