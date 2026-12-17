package com.balni.r08ring;

import com.balni.r08ring.core.AdbProtocol;

import org.junit.Test;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAKeyGenParameterSpec;
import java.util.Base64;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 1.9 — 로컬 ADB 루프백 클라이언트가 쓰는 패킷·서명·공개키 계산({@link AdbProtocol})을 검사한다.
 * 실제 adbd 와의 연결은 실기기에서만 확인할 수 있으므로, 여기서는 형식·검증 규칙을 고정한다.
 */
public class AdbProtocolTest {

    private static KeyPair keyPair;

    private static synchronized KeyPair rsa() throws Exception {
        if (keyPair == null) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4));
            keyPair = generator.generateKeyPair();
        }
        return keyPair;
    }

    @Test
    public void commandNamesAreLittleEndianFourCharCodes() {
        assertEquals("CNXN", AdbProtocol.commandName(AdbProtocol.CMD_CNXN));
        assertEquals("AUTH", AdbProtocol.commandName(AdbProtocol.CMD_AUTH));
        assertEquals("OPEN", AdbProtocol.commandName(AdbProtocol.CMD_OPEN));
        assertEquals("OKAY", AdbProtocol.commandName(AdbProtocol.CMD_OKAY));
        assertEquals("WRTE", AdbProtocol.commandName(AdbProtocol.CMD_WRTE));
        assertEquals("CLSE", AdbProtocol.commandName(AdbProtocol.CMD_CLSE));
        assertEquals("STLS", AdbProtocol.commandName(AdbProtocol.CMD_STLS));
        assertEquals("CNXN", AdbProtocol.commandName(AdbProtocol.command("CNXN")));
        // adb 문서의 CNXN 상수 값과 같다: 'C' | 'N'<<8 | 'X'<<16 | 'N'<<24.
        assertEquals(0x4e584e43, AdbProtocol.CMD_CNXN);
    }

    @Test
    public void checksumIsUnsignedByteSum() {
        assertEquals(6, AdbProtocol.checksum(new byte[]{1, 2, 3}));
        assertEquals(255, AdbProtocol.checksum(new byte[]{(byte) 0xff}));
        assertEquals(510, AdbProtocol.checksum(new byte[]{(byte) 0xff, (byte) 0xff}));
        assertEquals(0, AdbProtocol.checksum(new byte[0]));
        assertEquals(0, AdbProtocol.checksum(null));
    }

    @Test
    public void headerCarriesLengthChecksumAndInvertedMagic() {
        byte[] data = "hello".getBytes(StandardCharsets.UTF_8);
        byte[] packet = AdbProtocol.packet(AdbProtocol.CMD_WRTE, 1, 2, data);
        assertEquals(AdbProtocol.HEADER_SIZE + data.length, packet.length);

        ByteBuffer head = ByteBuffer.wrap(packet, 0, AdbProtocol.HEADER_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(AdbProtocol.CMD_WRTE, head.getInt());
        assertEquals(1, head.getInt());
        assertEquals(2, head.getInt());
        assertEquals(5, head.getInt());
        assertEquals(AdbProtocol.checksum(data), head.getInt());
        assertEquals(AdbProtocol.CMD_WRTE ^ -1, head.getInt());

        AdbProtocol.Message parsed = AdbProtocol.parseHeader(
                java.util.Arrays.copyOf(packet, AdbProtocol.HEADER_SIZE), data);
        assertNotNull(parsed);
        assertEquals(AdbProtocol.CMD_WRTE, parsed.command);
        assertEquals(1, parsed.arg0);
        assertEquals(2, parsed.arg1);
        assertEquals("hello", parsed.dataText());
    }

    @Test
    public void parseRejectsBrokenHeaders() {
        byte[] data = {1, 2, 3};
        byte[] good = AdbProtocol.packet(AdbProtocol.CMD_AUTH, 1, 0, data);
        byte[] head = java.util.Arrays.copyOf(good, AdbProtocol.HEADER_SIZE);

        byte[] badMagic = head.clone();
        badMagic[20] = (byte) (badMagic[20] ^ 0xff);
        assertNull("magic 이 반전값이 아니면 버린다", AdbProtocol.parseHeader(badMagic, data));

        byte[] badChecksum = good.clone();
        badChecksum[16] = (byte) (badChecksum[16] + 1);
        assertNull("체크섬이 다르면 버린다",
                AdbProtocol.parseHeader(java.util.Arrays.copyOf(badChecksum, 24), data));

        assertNull("데이터 길이가 다르면 버린다", AdbProtocol.parseHeader(head, new byte[2]));
        assertNull("짧은 머리", AdbProtocol.parseHeader(new byte[10], new byte[0]));
        assertNull(AdbProtocol.parseHeader(null, null));

        // 프로토콜 0x01000001+ 는 체크섬 0 을 허용한다.
        byte[] zeroChecksum = good.clone();
        zeroChecksum[16] = 0;
        zeroChecksum[17] = 0;
        zeroChecksum[18] = 0;
        zeroChecksum[19] = 0;
        assertNotNull(AdbProtocol.parseHeader(
                java.util.Arrays.copyOf(zeroChecksum, 24), data));
    }

    @Test
    public void authTokenSignatureVerifiesWithSha1Rsa() throws Exception {
        KeyPair pair = rsa();
        byte[] token = new byte[20];
        for (int i = 0; i < token.length; i++) {
            token[i] = (byte) (i * 7 + 3);
        }
        byte[] signature = AdbProtocol.signToken(token, pair.getPrivate());
        assertNotNull(signature);
        assertEquals("2048비트 RSA 서명은 256바이트", 256, signature.length);

        Signature verifier = Signature.getInstance("SHA1withRSA");
        verifier.initVerify(pair.getPublic());
        verifier.update(token);
        assertTrue("서명이 SHA1withRSA 로 검증돼야 adbd 가 받아 준다", verifier.verify(signature));

        token[0] ^= 1;
        verifier.initVerify(pair.getPublic());
        verifier.update(token);
        assertFalse("토큰이 바뀌면 서명이 맞지 않는다", verifier.verify(signature));

        assertNull(AdbProtocol.signToken(null, pair.getPrivate()));
        assertNull(AdbProtocol.signToken(token, null));
    }

    @Test
    public void adbPublicKeyBlobMatchesAndroidFormat() throws Exception {
        RSAPublicKey publicKey = (RSAPublicKey) rsa().getPublic();
        byte[] blob = AdbProtocol.adbPublicKeyBlob(publicKey);
        assertEquals("adb 공개키 구조는 524바이트", 524, blob.length);
        assertEquals(AdbProtocol.PUBKEY_ENCODED_SIZE, blob.length);

        ByteBuffer buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals("modulus_size_words = 64", 64, buffer.getInt());
        int n0inv = buffer.getInt();
        byte[] modulusBytes = new byte[256];
        buffer.get(modulusBytes);
        byte[] rrBytes = new byte[256];
        buffer.get(rrBytes);
        assertEquals("exponent = 65537", 65537, buffer.getInt());

        BigInteger modulus = publicKey.getModulus();
        // n0inv = -1 / N[0] mod 2^32  →  N[0] * n0inv ≡ -1 (mod 2^32)
        BigInteger low = modulus.mod(BigInteger.ONE.shiftLeft(32));
        long product = low.longValue() * (n0inv & 0xFFFFFFFFL);
        assertEquals(0xFFFFFFFFL, product & 0xFFFFFFFFL);

        assertArrayEquals("modulus 리틀 엔디언", littleEndian(modulus, 256), modulusBytes);
        BigInteger rr = BigInteger.ONE.shiftLeft(2048 * 2).mod(modulus);
        assertArrayEquals("rr = 2^4096 mod N 리틀 엔디언", littleEndian(rr, 256), rrBytes);
    }

    @Test
    public void adbPublicKeyTextIsBase64BlobPlusComment() throws Exception {
        RSAPublicKey publicKey = (RSAPublicKey) rsa().getPublic();
        String text = AdbProtocol.adbPublicKeyText(publicKey, "balni@glasses");
        assertTrue(text, text.endsWith(" balni@glasses"));
        String body = text.substring(0, text.indexOf(' '));
        assertArrayEquals(AdbProtocol.adbPublicKeyBlob(publicKey),
                Base64.getDecoder().decode(body));
        assertFalse("공개키 한 줄에는 NUL 이 없다", text.contains("\0"));

        byte[] payload = AdbProtocol.adbPublicKeyPayload(text);
        assertEquals(text.length() + 1, payload.length);
        assertEquals("AUTH 공개키 패킷은 NUL 로 끝난다", 0, payload[payload.length - 1]);

        String noComment = AdbProtocol.adbPublicKeyText(publicKey, "");
        assertFalse(noComment.contains(" "));
    }

    private static byte[] littleEndian(BigInteger value, int size) {
        byte[] raw = value.toByteArray();
        int start = raw.length > size ? raw.length - size : 0;
        byte[] out = new byte[size];
        int length = raw.length - start;
        for (int i = 0; i < length; i++) {
            out[i] = raw[start + length - 1 - i];
        }
        return out;
    }
}
