package com.balni.r08ring.service;

import com.balni.r08ring.core.AdbProtocol;
import com.balni.r08ring.core.SelfArmPlan;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;

/**
 * 안경 자신의 adbd(127.0.0.1:5555)에 붙어 셸 명령을 한 번 보내는 아주 작은 ADB 클라이언트.
 *
 * <p>1.9 자동 유지(Self-arm) 전용 — {@code Anezium/Rokid-Nexus} 의 {@code AdbLoopbackClient}
 * (Apache-2.0)와 {@code flyfishxu/Kadb} 가 쓰는 CNXN → AUTH(토큰 서명·공개키) → OPEN(shell:sh)
 * → WRTE/OKAY 순서를 그대로 따르되, 소켓·타임아웃 처리만 이 앱에 맞게 새로 썼다.</p>
 *
 * <p>실패는 예외 대신 {@link ShellResult#error} 코드로 돌려준다:
 * {@code refused}(연결 거부 — USB 디버깅 꺼짐), {@code unauthorized}(키 미허용),
 * {@code tls}(adbd 가 TLS 요구 — 무선 디버깅 페어링 필요), {@code timeout} 등.</p>
 */
public final class AdbLoopbackClient {

    private static final int CONNECT_TIMEOUT_MS = 4_000;
    private static final int IO_TIMEOUT_MS = 5_000;
    /** 공개키를 보낸 뒤 사용자가 안경 확인창을 누를 시간. */
    private static final int AUTH_WAIT_MS = 20_000;
    private static final int WRITE_CHUNK = 2048;
    private static final byte[] EMPTY = new byte[0];
    private static final String SHELL_OPEN = "shell:sh\0";

    private AdbLoopbackClient() {
    }

    /** 셸 명령 한 번의 결과. */
    public static final class ShellResult {
        public final boolean connected;
        public final boolean authenticated;
        public final String output;
        /** null 이면 성공. 아니면 실패 코드. */
        public final String error;

        ShellResult(boolean connected, boolean authenticated, String output, String error) {
            this.connected = connected;
            this.authenticated = authenticated;
            this.output = output == null ? "" : output;
            this.error = error;
        }

        public boolean ok() {
            return error == null;
        }
    }

    /** {@code command} 를 로컬 adbd 의 {@code sh} 로 보내고 출력을 모은다. */
    public static ShellResult shell(PrivateKey key, String publicKeyText, String command) {
        Socket socket = new Socket();
        boolean connected = false;
        boolean publicKeySent = false;
        try {
            socket.connect(new InetSocketAddress(SelfArmPlan.ADB_HOST, SelfArmPlan.ADB_PORT),
                    CONNECT_TIMEOUT_MS);
            connected = true;
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(IO_TIMEOUT_MS);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            send(out, AdbProtocol.CMD_CNXN, AdbProtocol.VERSION, AdbProtocol.MAX_DATA,
                    "host::\0".getBytes(StandardCharsets.UTF_8));

            int authStep = 0;
            boolean authed = false;
            for (int i = 0; i < 10 && !authed; i++) {
                AdbProtocol.Message message = readMessage(in);
                if (message == null) {
                    break;
                }
                if (message.command == AdbProtocol.CMD_CNXN) {
                    authed = true;
                } else if (message.command == AdbProtocol.CMD_AUTH) {
                    if (message.arg0 != AdbProtocol.AUTH_TOKEN) {
                        break;
                    }
                    if (authStep == 0) {
                        byte[] signature = AdbProtocol.signToken(message.data, key);
                        if (signature == null) {
                            break;
                        }
                        send(out, AdbProtocol.CMD_AUTH, AdbProtocol.AUTH_SIGNATURE, 0, signature);
                    } else if (authStep == 1) {
                        send(out, AdbProtocol.CMD_AUTH, AdbProtocol.AUTH_RSA_PUBLIC_KEY, 0,
                                AdbProtocol.adbPublicKeyPayload(publicKeyText));
                        publicKeySent = true;
                        // 이제 안경 화면에 "USB 디버깅 허용" 확인이 뜰 수 있다 — 넉넉히 기다린다.
                        socket.setSoTimeout(AUTH_WAIT_MS);
                    } else {
                        break;
                    }
                    authStep++;
                } else if (message.command == AdbProtocol.CMD_STLS) {
                    return new ShellResult(true, false, "", "tls");
                }
                // 그 밖의 메시지는 무시하고 다음을 기다린다.
            }
            if (!authed) {
                String code = publicKeySent ? "unauthorized" : "auth_failed";
                return new ShellResult(true, false, "", code);
            }
            socket.setSoTimeout(IO_TIMEOUT_MS);
            String output = runShell(in, out, command);
            return new ShellResult(true, true, output, null);
        } catch (ConnectException refused) {
            return new ShellResult(false, false, "", "refused");
        } catch (SocketTimeoutException timeout) {
            if (!connected) {
                return new ShellResult(false, false, "", "refused");
            }
            return new ShellResult(true, false, "", publicKeySent ? "unauthorized" : "timeout");
        } catch (IOException | RuntimeException failure) {
            return new ShellResult(connected, false, "",
                    failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage()));
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
                // 이미 닫혔다.
            }
        }
    }

    private static String runShell(InputStream in, OutputStream out, String command) throws IOException {
        final int localId = 1;
        send(out, AdbProtocol.CMD_OPEN, localId, 0, SHELL_OPEN.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream collected = new ByteArrayOutputStream();
        int remoteId = 0;
        for (int i = 0; i < 20 && remoteId == 0; i++) {
            AdbProtocol.Message message = readMessage(in);
            if (message == null) {
                return collected.toString("UTF-8");
            }
            if (message.command == AdbProtocol.CMD_OKAY) {
                remoteId = message.arg0;
            } else if (message.command == AdbProtocol.CMD_WRTE) {
                if (message.data.length > 0) {
                    collected.write(message.data, 0, message.data.length);
                }
                send(out, AdbProtocol.CMD_OKAY, localId, message.arg0, EMPTY);
            } else if (message.command == AdbProtocol.CMD_CLSE) {
                return collected.toString("UTF-8");
            }
        }
        if (remoteId == 0) {
            throw new IOException("shell 채널이 열리지 않음");
        }

        byte[] script = (command.trim() + "\nexit\n").getBytes(StandardCharsets.UTF_8);
        int offset = 0;
        while (offset < script.length) {
            int size = Math.min(WRITE_CHUNK, script.length - offset);
            byte[] chunk = new byte[size];
            System.arraycopy(script, offset, chunk, 0, size);
            send(out, AdbProtocol.CMD_WRTE, localId, remoteId, chunk);
            offset += size;
            if (!waitForWriteAck(in, out, localId, remoteId, collected)) {
                return collected.toString("UTF-8");
            }
        }

        while (true) {
            AdbProtocol.Message message;
            try {
                message = readMessage(in);
            } catch (SocketTimeoutException timeout) {
                // exit 뒤 adbd 가 채널을 닫기 전에 잠깐 조용할 수 있다 — 모은 출력이면 충분하다.
                break;
            }
            if (message == null) {
                break;
            }
            if (message.command == AdbProtocol.CMD_WRTE) {
                if (message.data.length > 0) {
                    collected.write(message.data, 0, message.data.length);
                }
                send(out, AdbProtocol.CMD_OKAY, localId, remoteId, EMPTY);
            } else if (message.command == AdbProtocol.CMD_CLSE) {
                try {
                    send(out, AdbProtocol.CMD_CLSE, localId, remoteId, EMPTY);
                } catch (IOException ignored) {
                    // 상대가 이미 닫았다.
                }
                break;
            }
        }
        return collected.toString("UTF-8");
    }

    private static boolean waitForWriteAck(InputStream in, OutputStream out, int localId,
                                           int remoteId, ByteArrayOutputStream collected)
            throws IOException {
        while (true) {
            AdbProtocol.Message message;
            try {
                message = readMessage(in);
            } catch (SocketTimeoutException timeout) {
                return false;
            }
            if (message == null) {
                return false;
            }
            if (message.command == AdbProtocol.CMD_OKAY) {
                return true;
            }
            if (message.command == AdbProtocol.CMD_WRTE) {
                if (message.data.length > 0) {
                    collected.write(message.data, 0, message.data.length);
                }
                send(out, AdbProtocol.CMD_OKAY, localId, remoteId, EMPTY);
            } else if (message.command == AdbProtocol.CMD_CLSE) {
                return false;
            }
        }
    }

    private static void send(OutputStream out, int command, int arg0, int arg1, byte[] data)
            throws IOException {
        out.write(AdbProtocol.header(command, arg0, arg1,
                data == null ? 0 : data.length, AdbProtocol.checksum(data)));
        if (data != null && data.length > 0) {
            out.write(data);
        }
        out.flush();
    }

    private static AdbProtocol.Message readMessage(InputStream in) throws IOException {
        byte[] head = readExactly(in, AdbProtocol.HEADER_SIZE);
        if (head == null) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        int command = buffer.getInt();
        buffer.getInt(); // arg0
        buffer.getInt(); // arg1
        int length = buffer.getInt();
        buffer.getInt(); // checksum
        int magic = buffer.getInt();
        if (magic != (command ^ -1) || length < 0 || length > 1024 * 1024) {
            return null;
        }
        byte[] data = new byte[0];
        if (length > 0) {
            data = readExactly(in, length);
            if (data == null) {
                return null;
            }
        }
        return AdbProtocol.parseHeader(head, data);
    }

    private static byte[] readExactly(InputStream in, int length) throws IOException {
        byte[] data = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = in.read(data, offset, length - offset);
            if (read < 0) {
                return null;
            }
            offset += read;
        }
        return data;
    }
}
