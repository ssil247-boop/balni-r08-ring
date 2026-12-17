package com.balni.r08ring.service;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Rokid 글래스 1.28+ 의 어시스턴트 마스터 서비스를 직접 불러 사진·영상·녹음·AI 화면을 띄운다.
 *
 * <p>바인더 트랜잭션 코드와 JSON 명령 이름은 Anezium/R08-Access-Bridge(Apache-2.0)에서
 * 실제 기기로 검증된 값을 그대로 사용했다. 서비스가 없는(구 펌웨어) 경우에는 같은 일을
 * 브로드캐스트(scene) 명령으로 시도한다.</p>
 */
public final class NativeAssistant {

    private static final String TAG = "BalniNativeAssistant";

    private static final String PACKAGE = "com.rokid.os.sprite.assistserver";
    private static final String SERVICE = "com.rokid.os.sprite.assist.MasterAssistService";
    private static final String SERVER = "com.rokid.os.sprite.assist.server.IAssistServer";
    private static final String CLIENT = "com.rokid.os.sprite.assist.client.IAssistClient";

    private static final String SCENE_ACTION = "com.rokid.os.master.assist.server.cmd";
    private static final String EXTRA_CMD_TYPE = "cmd_type";
    private static final String EXTRA_SCENE = "scene";
    private static final String EXTRA_OPEN = "open";

    private static NativeAssistant instance;

    public static synchronized NativeAssistant get(Context context) {
        if (instance == null) {
            instance = new NativeAssistant(context.getApplicationContext());
        }
        return instance;
    }

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final State state = new State();

    private volatile IBinder server;
    private boolean bound;
    private int serverUid = -1;
    private long pendingUntil;

    private NativeAssistant(Context context) {
        this.context = context;
    }

    public void bind() {
        if (bound) {
            return;
        }
        try {
            serverUid = context.getPackageManager().getApplicationInfo(PACKAGE, 0).uid;
            bound = context.bindService(new Intent().setComponent(new ComponentName(PACKAGE, SERVICE)),
                    connection, Context.BIND_AUTO_CREATE);
        } catch (Exception exception) {
            Log.i(TAG, "네이티브 어시스턴트 없음(구 펌웨어): " + exception.getMessage());
            bound = false;
        }
    }

    public void unbind() {
        if (server != null) {
            try {
                transact(2, null);
            } catch (RemoteException | RuntimeException ignored) {
                // 이미 끊김
            }
        }
        server = null;
        if (bound) {
            try {
                context.unbindService(connection);
            } catch (IllegalArgumentException ignored) {
                // 이미 해제
            }
        }
        bound = false;
    }

    public boolean isReady() {
        return server != null;
    }

    public boolean takePhoto() {
        if (send("cmd_take_picture", "cameraOpenType", "picture_with_ui")) {
            return true;
        }
        return sendScene("take_picture");
    }

    public boolean openAi() {
        if (server != null) {
            try {
                JSONObject data = new JSONObject().put("sceneKey", "ai_assist").put("useTips", true);
                transact(3, new JSONObject().put("type", "cmd_open_scene_with_ignore_tips")
                        .put("data", data).toString());
                return true;
            } catch (RemoteException | JSONException | RuntimeException exception) {
                Log.w(TAG, "AI 화면 요청 실패", exception);
            }
        }
        return sendScene("ai_assist");
    }

    /**
     * 안경 기본 어시스턴트 '하이 로키드'(Hi Rokid)를 연다.
     *
     * <p>펌웨어 1.28 은 씬 브로드캐스트 수신자를 userdebug 빌드에서만 등록해서, 출시용 안경에서는
     * 브로드캐스트를 보내도 받는 곳이 없다. 그래서 먼저 <b>받는 곳이 있는지</b>를 확인하고,
     * 없으면 어시스턴트 서비스의 씬 열기 커맨드(transaction 3)로 같은 씬을 요청한다.
     * 둘 다 안 되면 false — 부르는 쪽이 앱 실행으로 넘어간다.</p>
     */
    public boolean openHiRokid() {
        if (hasSceneReceiver() && sendScene("hi_rokid")) {
            return true;
        }
        if (server != null) {
            try {
                JSONObject data = new JSONObject().put("sceneKey", "hi_rokid").put("useTips", true);
                transact(3, new JSONObject().put("type", "cmd_open_scene_with_ignore_tips")
                        .put("data", data).toString());
                return true;
            } catch (RemoteException | JSONException | RuntimeException exception) {
                Log.w(TAG, "하이 로키드 씬 요청 실패", exception);
            }
        }
        return false;
    }

    /** 씬 브로드캐스트를 받아 주는 앱이 이 기기에 있는지. */
    private boolean hasSceneReceiver() {
        try {
            Intent intent = new Intent(SCENE_ACTION);
            intent.setPackage(PACKAGE);
            return !context.getPackageManager().queryBroadcastReceivers(intent, 0).isEmpty();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /** @param audio true 면 녹음, false 면 영상 */
    public boolean toggleRecording(boolean audio) {
        if (server == null) {
            return sendScene(audio ? "audio_record" : "video_record");
        }
        if (pendingUntil > android.os.SystemClock.uptimeMillis()) {
            return true;
        }
        boolean running = audio ? state.audio : state.video;
        return command(audio, !running);
    }

    /** 뒤로가기 전에 진행 중인 녹음을 멈춘다. */
    public boolean stopRecordingIfAny() {
        boolean sent = false;
        if (state.video) {
            sent |= command(false, false);
        }
        if (state.audio) {
            sent |= command(true, false);
        }
        return sent;
    }

    public boolean isRecording() {
        return state.video || state.audio;
    }

    private boolean command(boolean audio, boolean start) {
        String type = "cmd_" + (start ? "start_" : "stop_") + (audio ? "audio_record" : "video_record");
        String key = audio ? "audioOpenType" : "cameraOpenType";
        String value = audio ? "audio_with_ui" : "video_with_ui";
        if (send(type, key, value)) {
            pendingUntil = android.os.SystemClock.uptimeMillis() + 3000L;
            return true;
        }
        return sendScene(audio ? "audio_record" : "video_record");
    }

    private boolean send(String type, String key, String value) {
        if (server == null) {
            return false;
        }
        try {
            JSONObject data = new JSONObject().put(key, value);
            transact(3, new JSONObject().put("type", type).put("data", data).toString());
            return true;
        } catch (RemoteException | JSONException | RuntimeException exception) {
            Log.w(TAG, "네이티브 요청 실패 type=" + type, exception);
            return false;
        }
    }

    /** 구 펌웨어/브로드캐스트 경로. */
    private boolean sendScene(String scene) {
        Intent intent = new Intent(SCENE_ACTION);
        intent.setPackage(PACKAGE);
        intent.putExtra(EXTRA_CMD_TYPE, "control_scene");
        intent.putExtra(EXTRA_SCENE, scene);
        intent.putExtra(EXTRA_OPEN, "true");
        try {
            context.sendBroadcast(intent);
            return true;
        } catch (RuntimeException exception) {
            Log.w(TAG, "scene 브로드캐스트 실패 scene=" + scene, exception);
            return false;
        }
    }

    private void transact(int code, String json) throws RemoteException {
        IBinder binder = server;
        if (binder == null) {
            throw new RemoteException("no server");
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVER);
            data.writeString(context.getPackageName());
            if (code == 1) {
                data.writeStrongBinder(callback);
            } else if (code == 3) {
                data.writeString(json);
            }
            if (!binder.transact(code, data, reply, 0)) {
                throw new RemoteException("unsupported transaction " + code);
            }
            reply.readException();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private final IBinder callback = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(CLIENT);
                return true;
            }
            if (Binder.getCallingUid() != serverUid) {
                return false;
            }
            data.enforceInterface(CLIENT);
            if (code == 1) {
                data.readInt();
                reply.writeNoException();
                return true;
            }
            if (code == 2) {
                if (data.readInt() != 0) {
                    data.readLong();
                    data.readString();
                    data.readString();
                    data.readLong();
                    String message = data.readString();
                    if (message != null && message.length() <= 65536) {
                        handler.post(() -> receive(message));
                    }
                }
                reply.writeNoException();
                reply.writeInt(1);
                return true;
            }
            if (code == 3) {
                data.readString();
                data.readString();
                byte[] bytes = data.createByteArray();
                reply.writeNoException();
                reply.writeByteArray(bytes);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            server = binder;
            try {
                if (!SERVER.equals(binder.getInterfaceDescriptor())) {
                    server = null;
                    return;
                }
                transact(1, null);
            } catch (RemoteException | RuntimeException exception) {
                server = null;
                Log.w(TAG, "어시스턴트 등록 실패", exception);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            server = null;
            state.reset();
        }

        @Override
        public void onBindingDied(ComponentName name) {
            unbind();
            bind();
        }

        @Override
        public void onNullBinding(ComponentName name) {
            unbind();
        }
    };

    private void receive(String message) {
        try {
            state.update(new JSONObject(message));
        } catch (JSONException ignored) {
            // 녹음과 무관한 메시지
        }
    }

    /** 펌웨어가 알려 주는 녹음 상태(추측하지 않는다). */
    private static final class State {
        boolean video;
        boolean audio;
        boolean known;

        void update(JSONObject message) {
            String type = message.optString("type");
            JSONObject data = message.optJSONObject("data");
            if (data == null) {
                return;
            }
            if ("cmd_notify_scene_status".equals(type)) {
                if (!data.has("videoRecordRunning") || !data.has("audioRecordRunning")) {
                    return;
                }
                video = data.optBoolean("videoRecordRunning");
                audio = data.optBoolean("audioRecordRunning");
                known = true;
                return;
            }
            boolean isVideo = "result_video_record".equals(type);
            if (!isVideo && !"result_audio_record".equals(type)) {
                return;
            }
            String status = data.optString("status");
            boolean running;
            if ("start".equals(status)) {
                running = true;
            } else if ("success".equals(status) || "error".equals(status)) {
                running = false;
            } else {
                return;
            }
            if (isVideo) {
                video = running;
            } else {
                audio = running;
            }
        }

        void reset() {
            video = false;
            audio = false;
            known = false;
        }
    }
}
