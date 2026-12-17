package com.balni.r08ring.core;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

/**
 * 로컬 ADB 루프백(127.0.0.1:5555)에 말을 거는 최소 프로토콜 조각 — 순수 Java.
 *
 * <p>1.9 자동 유지(Self-arm)는 안경 안의 adbd 에게 셸 명령을 보내 셸 워치독을 설치한다.
 * 참고한 {@code Anezium/Rokid-Nexus}의 {@code AdbLoopbackClient}·kadb 의
 * {@code AndroidPubkey} 와 같은 패킷 구조를 쓰되, 안드로이드에 기대지 않는 계산 부분만
 * 여기 두어 단위 테스트로 확인한다(소켓은 {@code service/AdbLoopbackClient}).</p>
 *
 * <p>패킷 형식(리틀 엔디언 24바이트 머리 + 데이터): command, arg0, arg1, length, checksum, magic(=~command).
 * 명령은 {@code "CNXN"} 처럼 4글자를 리틀 엔디언 int 로 읽는다.</p>
 */
public final class AdbProtocol {

    public static final int HEADER_SIZE = 24;
    /** 기본 버전(체크섬 사용). */
    public static final int VERSION = 0x01000000;
    public static final int MAX_DATA = 4096;

    public static final int AUTH_TOKEN = 1;
    public static final int AUTH_SIGNATURE = 2;
    public static final int AUTH_RSA_PUBLIC_KEY = 3;

    public static final int CMD_SYNC = 0x434e5953;
    public static final int CMD_CNXN = command("CNXN");
    public static final int CMD_AUTH = command("AUTH");
    public static final int CMD_OPEN = command("OPEN");
    public static final int CMD_OKAY = command("OKAY");
    public static final int CMD_CLSE = command("CLSE");
    public static final int CMD_WRTE = command("WRTE");
    /** adbd 가 TLS 업그레이드를 요구할 때. */
    public static final int CMD_STLS = command("STLS");

    /** adb 공개키 구조 크기: 3*4 + 2*256 = 524바이트. */
    public static final int PUBKEY_ENCODED_SIZE = 3 * 4 + 2 * 256;
    private static final int MODULUS_BITS = 2048;
    private static final int MODULUS_BYTES = MODULUS_BITS / 8;
    private static final int MODULUS_WORDS = MODULUS_BYTES / 4;

    private AdbProtocol() {
    }

    /** 4글자 명령을 리틀 엔디언 int 로. */
    public static int command(String fourcc) {
        return (fourcc.charAt(0) & 0xff)
                | ((fourcc.charAt(1) & 0xff) << 8)
                | ((fourcc.charAt(2) & 0xff) << 16)
                | ((fourcc.charAt(3) & 0xff) << 24);
    }

    /** 사람이 읽는 명령 이름 — 진단·테스트용. */
    public static String commandName(int command) {
        char[] c = {
                (char) (command & 0xff),
                (char) ((command >> 8) & 0xff),
                (char) ((command >> 16) & 0xff),
                (char) ((command >> 24) & 0xff)
        };
        return new String(c);
    }

    /** ADB 체크섬 — 데이터 바이트의 무부호 합. */
    public static int checksum(byte[] data) {
        if (data == null) {
            return 0;
        }
        int sum = 0;
        for (byte b : data) {
            sum += b & 0xff;
        }
        return sum;
    }

    /** 24바이트 ADB 머리. */
    public static byte[] header(int command, int arg0, int arg1, int dataLength, int checksum) {
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(command);
        buffer.putInt(arg0);
        buffer.putInt(arg1);
        buffer.putInt(dataLength);
        buffer.putInt(checksum);
        buffer.putInt(command ^ -1);
        return buffer.array();
    }

    /** 보낼 한 패킷(머리 + 데이터). */
    public static byte[] packet(int command, int arg0, int arg1, byte[] data) {
        byte[] payload = data == null ? new byte[0] : data;
        byte[] head = header(command, arg0, arg1, payload.length, checksum(payload));
        if (payload.length == 0) {
            return head;
        }
        byte[] out = new byte[head.length + payload.length];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(payload, 0, out, head.length, payload.length);
        return out;
    }

    /** 받은 한 패킷. */
    public static final class Message {
        public final int command;
        public final int arg0;
        public final int arg1;
        public final byte[] data;

        Message(int command, int arg0, int arg1, byte[] data) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data == null ? new byte[0] : data;
        }

        public String dataText() {
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    /**
     * 머리 24바이트를 읽어 검증하고 메시지로 만든다. magic·length·checksum 이 맞지 않으면 null.
     * (프로토콜 0x01000001+ 에서는 체크섬이 0 일 수 있어 0 은 통과시킨다.)
     */
    public static Message parseHeader(byte[] head, byte[] data) {
        if (head == null || head.length < HEADER_SIZE) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(head, 0, HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        int command = buffer.getInt();
        int arg0 = buffer.getInt();
        int arg1 = buffer.getInt();
        int length = buffer.getInt();
        int checksum = buffer.getInt();
        int magic = buffer.getInt();
        if (magic != (command ^ -1)) {
            return null;
        }
        if (length < 0 || length > 1024 * 1024) {
            return null;
        }
        byte[] payload = data == null ? new byte[0] : data;
        if (payload.length != length) {
            return null;
        }
        if (checksum != 0 && checksum != checksum(payload)) {
            return null;
        }
        return new Message(command, arg0, arg1, payload);
    }

    /**
     * AUTH 토큰(20바이트 무작위 값)에 RSA 개인키로 서명한다.
     * adb 는 SHA-1 PKCS#1 v1.5 서명을 그대로 요구한다(256바이트).
     */
    public static byte[] signToken(byte[] token, PrivateKey key) {
        if (token == null || key == null) {
            return null;
        }
        try {
            Signature signature = Signature.getInstance("SHA1withRSA");
            signature.initSign(key);
            signature.update(token);
            return signature.sign();
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * 안드로이드 adb 전용 RSA 공개키 이진 형식(524바이트, 리틀 엔디언):
     * modulus_size_words(4), n0inv(4), modulus(256), rr(256), exponent(4).
     */
    public static byte[] adbPublicKeyBlob(RSAPublicKey key) {
        BigInteger modulus = key.getModulus();
        if (modulus.bitLength() > MODULUS_BITS) {
            throw new IllegalArgumentException("RSA 키는 2048비트 이하여야 한다");
        }
        ByteBuffer out = ByteBuffer.allocate(PUBKEY_ENCODED_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(MODULUS_WORDS);
        out.putInt(n0inv(modulus));
        out.put(littleEndian(modulus, MODULUS_BYTES));
        BigInteger rr = BigInteger.ONE.shiftLeft(MODULUS_BITS * 2).mod(modulus);
        out.put(littleEndian(rr, MODULUS_BYTES));
        out.putInt(key.getPublicExponent().intValue());
        return out.array();
    }

    /** {@code base64(blob) + " " + comment} — adb 공개키 파일(.pub)과 같은 한 줄. */
    public static String adbPublicKeyText(RSAPublicKey key, String comment) {
        String body = Base64.getEncoder().encodeToString(adbPublicKeyBlob(key));
        String name = comment == null ? "" : comment.trim();
        return name.isEmpty() ? body : body + " " + name;
    }

    /** AUTH(공개키) 패킷에 실을 데이터 — adb 는 끝에 NUL 을 붙여 보낸다. */
    public static byte[] adbPublicKeyPayload(String publicKeyText) {
        return (publicKeyText + "\0").getBytes(StandardCharsets.UTF_8);
    }

    private static int n0inv(BigInteger modulus) {
        BigInteger two32 = BigInteger.ONE.shiftLeft(32);
        BigInteger low = modulus.mod(two32);
        BigInteger inverse = low.modInverse(two32);
        return two32.subtract(inverse).and(two32.subtract(BigInteger.ONE)).intValue();
    }

    private static byte[] littleEndian(BigInteger value, int size) {
        byte[] raw = value.toByteArray();
        int start = raw.length > 0 && raw[0] == 0 ? 1 : 0;
        int length = raw.length - start;
        if (length > size) {
            // 앞쪽의 0 바이트는 무시한다.
            int extra = length - size;
            for (int i = 0; i < extra; i++) {
                if (raw[start + i] != 0) {
                    throw new IllegalArgumentException("값이 " + size + "바이트에 들어가지 않는다");
                }
            }
            start += extra;
            length = size;
        }
        byte[] out = new byte[size];
        for (int i = 0; i < length; i++) {
            out[i] = raw[start + length - 1 - i];
        }
        return out;
    }
}
