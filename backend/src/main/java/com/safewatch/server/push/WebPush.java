package com.safewatch.server.push;

import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.List;

/**
 * 브라우저 웹 푸시 보내기. 아이폰(홈 화면에 추가한 웹앱, iOS 16.4+)·안드로이드·PC 브라우저.
 *
 *   전송   RFC 8030 — 브라우저가 알려준 푸시 서비스 주소로 POST
 *   암호화 RFC 8291 — 내용은 그 브라우저만 풀 수 있게 암호화(푸시 서비스도 못 봄)
 *   서명   RFC 8292 — VAPID. 우리 서버가 보낸 것임을 푸시 서비스에 증명
 *
 * 웹 푸시용 자바 라이브러리는 대표 것이 2021년 이후 관리되지 않아(오래된 BouncyCastle 을 끌고 옴),
 * JDK 내장 암호 기능 + 이미 쓰는 jjwt(ES256 서명)로 직접 구현했다. 맞는지는 RFC 8291 부록의
 * 공식 시험 벡터로 확인한다(WebPushTest).
 */
@Component
public class WebPush {

    /** 우리 서버가 요청을 보내도 되는 푸시 서비스. 사용자가 준 주소로 서버가 직접 요청하므로(SSRF) 아무 주소나 받지 않는다. */
    private static final List<String> PUSH_SERVICES = List.of(
            "fcm.googleapis.com",          // 크롬·엣지·안드로이드
            "push.services.mozilla.com",   // 파이어폭스
            "push.apple.com",              // 사파리·아이폰 웹앱 (web.push.apple.com)
            "notify.windows.com");         // 윈도우

    private static final Base64.Decoder B64D = Base64.getUrlDecoder();
    private static final Base64.Encoder B64E = Base64.getUrlEncoder().withoutPadding();
    private static final ECParameterSpec P256 = p256();

    private final String publicKey;          // 앱이 구독할 때 쓰는 공개 키 (base64url, 65바이트)
    private final ECPrivateKey privateKey;   // 없으면 웹 푸시 꺼짐
    private final String subject;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final SecureRandom random = new SecureRandom();

    public WebPush(@Value("${safewatch.push.vapid.public-key:}") String publicKey,
                   @Value("${safewatch.push.vapid.private-key:}") String privateKey,
                   @Value("${safewatch.push.vapid.subject:https://safewatch.co.kr}") String subject) {
        this.publicKey = publicKey;
        this.privateKey = privateKey.isBlank() ? null : privateKeyOf(B64D.decode(privateKey));
        this.subject = subject;
    }

    public boolean enabled() {
        return privateKey != null && !publicKey.isBlank();
    }

    public String publicKey() {
        return publicKey;
    }

    /** https 이고 알려진 푸시 서비스 주소인가. */
    public static boolean isPushServiceUrl(String endpoint) {
        try {
            URI u = URI.create(endpoint);
            String host = u.getHost();
            return "https".equals(u.getScheme()) && host != null
                    && PUSH_SERVICES.stream().anyMatch(s -> host.equals(s) || host.endsWith("." + s));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * 보낸다. 돌려주는 값은 푸시 서비스의 HTTP 상태 — 201 성공, 404/410 이면 구독이 끝난 것(지워야 함).
     */
    public int send(String endpoint, String p256dh, String auth, byte[] payload)
            throws GeneralSecurityException, IOException, InterruptedException {
        if (!isPushServiceUrl(endpoint)) {
            throw new IllegalArgumentException("푸시 서비스 주소가 아닙니다");
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(P256);
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        byte[] body = encrypt(payload, B64D.decode(p256dh), B64D.decode(auth), g.generateKeyPair(), salt);

        HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(10))
                .header("TTL", "86400")                 // 폰이 꺼져 있으면 하루까지 보관 후 전달
                .header("Urgency", "high")
                .header("Content-Encoding", "aes128gcm")
                .header("Content-Type", "application/octet-stream")
                .header("Authorization", "vapid t=" + vapidJwt(endpoint) + ", k=" + publicKey)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /** RFC 8292 — 푸시 서비스(aud)에게 "safewatch 서버가 보냄"을 서명으로 증명. 12시간 유효. */
    private String vapidJwt(String endpoint) {
        URI u = URI.create(endpoint);
        String aud = u.getScheme() + "://" + u.getHost() + (u.getPort() == -1 ? "" : ":" + u.getPort());
        return Jwts.builder()
                .header().type("JWT").and()
                .claim("aud", aud)
                .expiration(Date.from(Instant.now().plus(Duration.ofHours(12))))
                .subject(subject)
                .signWith(privateKey, Jwts.SIG.ES256)
                .compact();
    }

    /**
     * RFC 8291 aes128gcm 암호화. 결과 = 헤더(salt·레코드 크기·우리 임시 공개 키) + 암호문.
     * 시험 벡터로 확인하려고 임시 키와 salt 를 밖에서 받는다.
     */
    static byte[] encrypt(byte[] plaintext, byte[] uaPublic, byte[] authSecret, KeyPair as, byte[] salt)
            throws GeneralSecurityException {
        byte[] asPublic = uncompressed((ECPublicKey) as.getPublic());

        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(as.getPrivate());
        ka.doPhase(publicKeyOf(uaPublic), true);
        byte[] ecdhSecret = ka.generateSecret();

        // HKDF: Extract = HMAC(salt, ikm), Expand(32바이트 이하) = HMAC(prk, info || 0x01)
        byte[] prkKey = hmac(authSecret, ecdhSecret);
        byte[] ikm = hmac(prkKey, concat(ascii("WebPush: info\0"), uaPublic, asPublic, new byte[]{1}));
        byte[] prk = hmac(salt, ikm);
        byte[] cek = Arrays.copyOf(hmac(prk, concat(ascii("Content-Encoding: aes128gcm\0"), new byte[]{1})), 16);
        byte[] nonce = Arrays.copyOf(hmac(prk, concat(ascii("Content-Encoding: nonce\0"), new byte[]{1})), 12);

        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] ciphertext = c.doFinal(concat(plaintext, new byte[]{2}));   // 0x02 = 마지막 레코드 표시

        ByteBuffer header = ByteBuffer.allocate(16 + 4 + 1 + asPublic.length)
                .put(salt).putInt(4096).put((byte) asPublic.length).put(asPublic);
        return concat(header.array(), ciphertext);
    }

    // ---- P-256 키 변환 ----

    static ECPublicKey publicKeyOf(byte[] raw) throws GeneralSecurityException {
        if (raw.length != 65 || raw[0] != 4) {
            throw new InvalidKeyException("P-256 공개 키(65바이트, 0x04 로 시작)가 아닙니다");
        }
        ECPoint w = new ECPoint(new BigInteger(1, Arrays.copyOfRange(raw, 1, 33)),
                new BigInteger(1, Arrays.copyOfRange(raw, 33, 65)));
        return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(w, P256));
    }

    static ECPrivateKey privateKeyOf(byte[] d) {
        try {
            return (ECPrivateKey) KeyFactory.getInstance("EC")
                    .generatePrivate(new ECPrivateKeySpec(new BigInteger(1, d), P256));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("VAPID 비밀 키가 올바르지 않습니다", e);
        }
    }

    static byte[] uncompressed(ECPublicKey key) {
        return concat(new byte[]{4}, fixed32(key.getW().getAffineX()), fixed32(key.getW().getAffineY()));
    }

    /** 새 VAPID 키 한 쌍 (base64url). 키를 처음 만들 때만 쓴다: 공개 키 65바이트, 비밀 키 32바이트. */
    static String[] newVapidKeys() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(P256);
        KeyPair kp = g.generateKeyPair();
        return new String[]{B64E.encodeToString(uncompressed((ECPublicKey) kp.getPublic())),
                B64E.encodeToString(fixed32(((ECPrivateKey) kp.getPrivate()).getS()))};
    }

    private static byte[] fixed32(BigInteger n) {
        byte[] b = n.toByteArray();   // 부호 바이트가 붙거나 앞의 0 이 빠질 수 있다 → 정확히 32바이트로
        byte[] out = new byte[32];
        int len = Math.min(b.length, 32);
        System.arraycopy(b, b.length - len, out, 32 - len, len);
        return out;
    }

    private static ECParameterSpec p256() {
        try {
            AlgorithmParameters p = AlgorithmParameters.getInstance("EC");
            p.init(new ECGenParameterSpec("secp256r1"));
            return p.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.writeBytes(p);
        }
        return out.toByteArray();
    }

    /**
     * VAPID 키 한 쌍 만들기 (서버마다 처음 한 번). 컴파일 후 (jjwt-api 가 클래스패스에 필요):
     *   java -cp "backend/build/classes/java/main:$(find ~/.gradle/caches -name 'jjwt-api-0.12.6.jar' | head -1)" \
     *        com.safewatch.server.push.WebPush
     * 비밀 키는 깃에 올리지 않는다 — 로컬은 backend/config/application.yml, 서버는 app.env.
     */
    public static void main(String[] args) throws GeneralSecurityException {
        String[] k = newVapidKeys();
        System.out.println("VAPID_PUBLIC_KEY=" + k[0]);
        System.out.println("VAPID_PRIVATE_KEY=" + k[1]);
    }
}
