package com.safewatch.server.push;

import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/** 웹 푸시 암호화가 RFC 8291 부록 A 의 공식 시험 벡터와 한 바이트도 다르지 않은지. 다르면 브라우저가 못 푼다. */
class WebPushTest {

    private static byte[] b64(String s) {
        return Base64.getUrlDecoder().decode(s.replace(" ", ""));
    }

    @Test
    void RFC_8291_시험_벡터와_같다() throws Exception {
        byte[] plaintext = b64("V2hlbiBJIGdyb3cgdXAsIEkgd2FudCB0byBiZSBhIHdhdGVybWVsb24");
        KeyPair as = new KeyPair(
                WebPush.publicKeyOf(b64("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8")),
                WebPush.privateKeyOf(b64("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw")));
        byte[] uaPublic = b64("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4");
        byte[] salt = b64("DGv6ra1nlYgDCS1FRnbzlw");
        byte[] auth = b64("BTBZMqHH6r4Tts7J_aSIgg");

        byte[] header = b64("DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z 9KsN6nGRTbVYI_c7VJSPQTBtkgcy27ml mlMoZIIgDll6e3vCYLocInmYWAmS6Tlz AC8wEqKK6PBru3jl7A8");
        byte[] ciphertext = b64("8pfeW0KbunFT06SuDKoJH9Ql87S1QUrd irN6GcG7sFz1y1sqLgVi1VhjVkHsUoEs bI_0LpXMuGvnzQ");
        byte[] expected = new byte[header.length + ciphertext.length];
        System.arraycopy(header, 0, expected, 0, header.length);
        System.arraycopy(ciphertext, 0, expected, header.length, ciphertext.length);

        assertArrayEquals(expected, WebPush.encrypt(plaintext, uaPublic, auth, as, salt));
    }

    @Test
    void 알려진_푸시_서비스의_https_주소만_받는다() {
        assertTrue(WebPush.isPushServiceUrl("https://fcm.googleapis.com/fcm/send/abc"));
        assertTrue(WebPush.isPushServiceUrl("https://web.push.apple.com/QK2x"));
        assertTrue(WebPush.isPushServiceUrl("https://updates.push.services.mozilla.com/wpush/v2/x"));
        assertFalse(WebPush.isPushServiceUrl("http://fcm.googleapis.com/fcm/send/abc"));      // https 아님
        assertFalse(WebPush.isPushServiceUrl("https://169.254.169.254/latest/meta-data"));   // 서버 내부(SSRF)
        assertFalse(WebPush.isPushServiceUrl("https://localhost:8080/api/events"));
        assertFalse(WebPush.isPushServiceUrl("https://evilfcm.googleapis.com.attacker.io/x")); // 이름만 비슷
        assertFalse(WebPush.isPushServiceUrl("https://notfcm.googleapis.com.evil/x"));
        assertFalse(WebPush.isPushServiceUrl("not a url"));
    }
}
