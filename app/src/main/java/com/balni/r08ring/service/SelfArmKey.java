package com.balni.r08ring.service;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.balni.r08ring.core.AdbProtocol;
import com.balni.r08ring.core.SelfArmPlan;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAKeyGenParameterSpec;

/**
 * 자동 유지(Self-arm)가 로컬 adbd 에 자신을 증명할 때 쓰는 앱 전용 RSA ADB 키.
 *
 * <p>처음 실행할 때 2048비트 RSA 키를 만들어 앱 개인 저장소(SharedPreferences, MODE_PRIVATE)에
 * PKCS#8 로 보관한다. adb 공개키 표기({@code base64 blob comment})는
 * {@link com.balni.r08ring.core.AdbProtocol#adbPublicKeyText} 로 만든다.</p>
 *
 * <p>adb 가 이 키를 모르면 연결 때 안경에 "USB 디버깅 허용" 확인이 뜨거나 거부된다 — 그때의
 * 안내는 {@link SelfArmPlan#explainError(String)} 가 맡는다.</p>
 */
public final class SelfArmKey {

    private static final String PREFS = "balni_self_arm_key";
    private static final String KEY_PRIVATE = "private_pkcs8";
    private static final String KEY_PUBLIC_TEXT = "public_text";

    private static final Object LOCK = new Object();
    private static PrivateKey cachedPrivate;
    private static String cachedPublicText;

    private SelfArmKey() {
    }

    /** 저장된 키를 불러오고, 없으면 새로 만들어 저장한다. */
    public static Material getOrCreate(Context context) {
        synchronized (LOCK) {
            if (cachedPrivate != null && cachedPublicText != null) {
                return new Material(cachedPrivate, cachedPublicText);
            }
            SharedPreferences prefs = context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String stored = prefs.getString(KEY_PRIVATE, "");
            if (stored != null && !stored.isEmpty()) {
                try {
                    byte[] der = Base64.decode(stored, Base64.DEFAULT);
                    PrivateKey key = KeyFactory.getInstance("RSA")
                            .generatePrivate(new PKCS8EncodedKeySpec(der));
                    // 공개키 표기는 저장값 대신 개인키에서 다시 만든다(둘이 어긋날 일을 없앤다).
                    String publicText = AdbProtocol.adbPublicKeyText(
                            (RSAPublicKey) derivePublic(key), SelfArmPlan.ADB_KEY_COMMENT);
                    cachedPrivate = key;
                    cachedPublicText = publicText;
                    prefs.edit().putString(KEY_PUBLIC_TEXT, publicText).apply();
                    return new Material(key, publicText);
                } catch (Exception ignored) {
                    // 저장된 키가 깨졌으면 새로 만든다.
                }
            }
            return generate(context, prefs);
        }
    }

    private static Material generate(Context context, SharedPreferences prefs) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(new RSAKeyGenParameterSpec(2048,
                    RSAKeyGenParameterSpec.F4));
            KeyPair pair = generator.generateKeyPair();
            RSAPublicKey publicKey = (RSAPublicKey) pair.getPublic();
            String publicText = AdbProtocol.adbPublicKeyText(
                    publicKey, SelfArmPlan.ADB_KEY_COMMENT);
            prefs.edit()
                    .putString(KEY_PRIVATE, Base64.encodeToString(
                            pair.getPrivate().getEncoded(), Base64.NO_WRAP))
                    .putString(KEY_PUBLIC_TEXT, publicText)
                    .apply();
            cachedPrivate = pair.getPrivate();
            cachedPublicText = publicText;
            return new Material(cachedPrivate, cachedPublicText);
        } catch (Exception exception) {
            throw new IllegalStateException("ADB 키를 만들지 못했습니다: " + exception.getMessage(), exception);
        }
    }

    /** 개인키에서 RSA 공개키를 다시 꺼낸다(Android 에 PKCS#8 → 공개키 변환이 없어 모듈러스로 만든다). */
    private static java.security.PublicKey derivePublic(PrivateKey privateKey) throws Exception {
        java.security.interfaces.RSAPrivateCrtKey crt =
                (java.security.interfaces.RSAPrivateCrtKey) privateKey;
        return KeyFactory.getInstance("RSA").generatePublic(
                new java.security.spec.RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
    }

    /** 키 한 벌 — 개인키(서명용)와 공개키 한 줄. */
    public static final class Material {
        public final PrivateKey privateKey;
        public final String publicKeyText;

        Material(PrivateKey privateKey, String publicKeyText) {
            this.privateKey = privateKey;
            this.publicKeyText = publicKeyText;
        }
    }
}
