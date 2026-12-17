package com.balni.r08ring.phone;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.util.Log;

import com.balni.r08ring.spp.SppProto;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 안경이 붙는 블루투스 SPP 서버 (Balni 내비·부동산 급매와 같은 구조).
 *
 * <p>폰이 서버(insecure + secure RFCOMM 두 소켓), 안경이 클라이언트다. 줄바꿈으로 끝나는
 * JSON 한 줄을 받아 {@link Listener#onMessage(String, Sender)} 로 넘기고, 답장은 그 연결로만
 * 보낸다({@link Sender}).</p>
 */
public final class BridgeServer {

    public interface Listener {
        /** 안경이 붙거나 끊길 때. */
        void onClientsChanged(int count, String deviceName);

        /** 안경이 보낸 한 줄. 답장은 reply 로 그 연결에만 보낸다. */
        void onMessage(String line, Sender reply);
    }

    /** 한 연결로 한 줄 보내기. */
    public interface Sender {
        boolean send(String line);
    }

    private static final String TAG = "BalniBridgeServer";

    private final Context context;
    private final Listener listener;
    private final List<Session> sessions = Collections.synchronizedList(new ArrayList<>());
    private BluetoothServerSocket insecureServer;
    private BluetoothServerSocket secureServer;
    private volatile boolean running;

    public BridgeServer(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    /** 서버 소켓이 실제로 열려 있는지(블루투스가 꺼져 있으면 false). */
    public boolean isRunning() {
        return running && (insecureServer != null || secureServer != null);
    }

    public int clientCount() {
        return sessions.size();
    }

    public String clientName() {
        Session session;
        synchronized (sessions) {
            if (sessions.isEmpty()) {
                return "";
            }
            session = sessions.get(0);
        }
        return session.name;
    }

    @SuppressLint("MissingPermission")
    public void start() {
        if (running) {
            return;
        }
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) {
            Log.w(TAG, "블루투스를 쓸 수 없습니다");
            return;
        }
        running = true;
        try {
            insecureServer = adapter.listenUsingInsecureRfcommWithServiceRecord(
                    SppProto.SERVICE_NAME, SppProto.SERVICE_UUID);
            acceptLoop(insecureServer, "insecure");
        } catch (Exception exception) {
            Log.w(TAG, "insecure 서버 시작 실패: " + exception.getMessage());
        }
        try {
            secureServer = adapter.listenUsingRfcommWithServiceRecord(
                    SppProto.SERVICE_NAME_SECURE, SppProto.SERVICE_UUID);
            acceptLoop(secureServer, "secure");
        } catch (Exception exception) {
            Log.w(TAG, "secure 서버 시작 실패: " + exception.getMessage());
        }
        if (insecureServer == null && secureServer == null) {
            running = false;
            Log.w(TAG, "SPP 서버를 열지 못했습니다(블루투스 꺼짐/권한 없음)");
        } else {
            Log.i(TAG, "SPP 서버 대기 중 — " + SppProto.SERVICE_UUID);
        }
    }

    @SuppressLint("MissingPermission")
    private void acceptLoop(BluetoothServerSocket server, String label) {
        Thread thread = new Thread(() -> {
            while (running) {
                BluetoothSocket socket;
                try {
                    socket = server.accept();
                } catch (Exception exception) {
                    if (running) {
                        Log.w(TAG, label + " accept 오류: " + exception.getMessage());
                    }
                    return;
                }
                if (socket == null) {
                    continue;
                }
                Session session = new Session(socket, safeName(socket));
                sessions.add(session);
                Log.i(TAG, label + " 연결됨: " + session.name);
                notifyClients();
                readLoop(session);
            }
        }, "balni-bridge-accept-" + label);
        thread.setDaemon(true);
        thread.start();
    }

    private void readLoop(Session session) {
        Thread thread = new Thread(() -> {
            try {
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(session.socket.getInputStream(), "UTF-8"));
                String line;
                while (running && (line = reader.readLine()) != null) {
                    if (line.isEmpty() || line.length() > SppProto.MAX_LINE) {
                        continue;
                    }
                    listener.onMessage(line, session);
                }
            } catch (Exception exception) {
                if (running) {
                    Log.i(TAG, "연결 읽기 종료: " + exception.getMessage());
                }
            } finally {
                sessions.remove(session);
                session.close();
                Log.i(TAG, "안경 연결 종료 (남은 " + sessions.size() + "대)");
                notifyClients();
            }
        }, "balni-bridge-reader");
        thread.setDaemon(true);
        thread.start();
    }

    private void notifyClients() {
        listener.onClientsChanged(sessions.size(), clientName());
    }

    public void stop() {
        running = false;
        closeServer(insecureServer);
        closeServer(secureServer);
        insecureServer = null;
        secureServer = null;
        List<Session> snapshot;
        synchronized (sessions) {
            snapshot = new ArrayList<>(sessions);
            sessions.clear();
        }
        for (Session session : snapshot) {
            session.close();
        }
        notifyClients();
        Log.i(TAG, "SPP 서버 종료");
    }

    private static void closeServer(BluetoothServerSocket server) {
        if (server == null) {
            return;
        }
        try {
            server.close();
        } catch (Exception ignored) {
            // 이미 닫힘
        }
    }

    @SuppressLint("MissingPermission")
    private static String safeName(BluetoothSocket socket) {
        try {
            String name = socket.getRemoteDevice().getName();
            return name == null ? socket.getRemoteDevice().getAddress() : name;
        } catch (RuntimeException exception) {
            return "안경";
        }
    }

    private static final class Session implements Sender {
        final BluetoothSocket socket;
        final String name;
        private BufferedWriter writer;

        Session(BluetoothSocket socket, String name) {
            this.socket = socket;
            this.name = name;
            try {
                writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"));
            } catch (Exception exception) {
                writer = null;
            }
        }

        @Override
        public boolean send(String line) {
            if (writer == null) {
                return false;
            }
            try {
                synchronized (writer) {
                    writer.write(line);
                    writer.newLine();
                    writer.flush();
                }
                return true;
            } catch (Exception exception) {
                Log.w(TAG, "전송 실패: " + exception.getMessage());
                close();
                return false;
            }
        }

        void close() {
            try {
                socket.close();
            } catch (Exception ignored) {
                // 이미 닫힘
            }
        }
    }
}
