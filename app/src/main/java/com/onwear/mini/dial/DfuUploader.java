package com.onwear.mini.dial;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.onwear.mini.ble.WatchClient;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.security.GeneralSecurityException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * Uploads a dial BIN through the Realtek DFU bootloader of the DIZO Watch 2.
 *
 * <p>Flow:
 * <ol>
 *   <li>check the dial file and, while the watch still runs normally, its DFU variant; anything
 *       other than the one variant traced in the SDK is refused here;</li>
 *   <li>send HTSmart AB command 01/01 ("enter OTA") on the authenticated {@link WatchClient},
 *       wait for the ack, disconnect;</li>
 *   <li>reconnect with a raw GATT client to the bootloader (same MAC address);</li>
 *   <li>run the Realtek DFU state machine: device info, buffer check, target image info,
 *       start DFU, receive image, data transfer + buffer CRC, validate, active/reset.</li>
 * </ol>
 *
 * <p>Callbacks are delivered on the main thread. {@link #upload} returns immediately and
 * does the work on a background thread.
 */
public final class DfuUploader {

    public interface Progress {
        void onProgress(int percent);

        void onDone();

        void onError(String message);
    }

    /** Coarse state of the upload, useful for logging/UI. */
    public enum State {
        IDLE,
        CHECKING,
        ENTER_OTA,
        CONNECTING,
        READING_INFO,
        ENABLING_NOTIFICATION,
        ENABLING_BUFFER_CHECK,
        TARGET_INFO,
        START_DFU,
        RECEIVE_IMAGE,
        SENDING_IMAGE,
        VALIDATING,
        ACTIVE_IMAGE,
        DONE,
        ERROR
    }

    private static final String TAG = "DfuUploader";

    /**
     * Realtek's built-in AES-256 key (libRtkAesJni.so, .rodata 0x67e). HTsmart never calls
     * DfuConfig.setSecretKey (htsmart/dfu/f.java:179-196), so AesJni.aesInit(3, null) uses this.
     */
    static final byte[] DEFAULT_AES_KEY = {
            (byte) 0x4E, (byte) 0x46, (byte) 0xF8, (byte) 0xC5, (byte) 0x09, (byte) 0x2B, (byte) 0x29, (byte) 0xE2,
            (byte) 0x9A, (byte) 0x97, (byte) 0x1A, (byte) 0x0C, (byte) 0xD1, (byte) 0xF6, (byte) 0x10, (byte) 0xFB,
            (byte) 0x1F, (byte) 0x67, (byte) 0x63, (byte) 0xDF, (byte) 0x80, (byte) 0x7A, (byte) 0x7E, (byte) 0x70,
            (byte) 0x96, (byte) 0x0D, (byte) 0x4C, (byte) 0xD3, (byte) 0x11, (byte) 0x8E, (byte) 0x60, (byte) 0x1A
    };

    // ---------------------------------------------------------------------
    // GATT UUIDs
    // ---------------------------------------------------------------------

    /** OTA service exposed by the bootloader (com.realsil.sdk.dfu.k.o.c). */
    public static final UUID OTA_SERVICE_UUID = UUID.fromString("0000d0ff-3c17-d293-8e48-14fe2e4da212");
    /** Realtek DFU service (com.realsil.sdk.dfu.k.o.e). */
    public static final UUID DFU_SERVICE_UUID = UUID.fromString("00006287-3c17-d293-8e48-14fe2e4da212");
    /** Image data characteristic, write-no-response (DfuConfig default G). */
    public static final UUID DFU_DATA_UUID = UUID.fromString("00006387-3c17-d293-8e48-14fe2e4da212");
    /** Command/receipt characteristic, write-with-response + notify (DfuConfig default H). */
    public static final UUID DFU_CONTROL_POINT_UUID = UUID.fromString("00006487-3c17-d293-8e48-14fe2e4da212");
    /** "Enter OTA mode" characteristic in the OTA service (com.realsil.sdk.dfu.p.h.a). */
    public static final UUID OTA_ENTER_UUID = UUID.fromString("0000ffd1-0000-1000-8000-00805f9b34fb");
    /** Device info characteristic in the OTA service (com.realsil.sdk.dfu.p.h.g). */
    public static final UUID OTA_DEVICE_INFO_UUID = UUID.fromString("0000fff1-0000-1000-8000-00805f9b34fb");
    /** Protocol type characteristic in the OTA service (com.realsil.sdk.dfu.k.o.d). */
    public static final UUID OTA_PROTOCOL_TYPE_UUID = UUID.fromString("0000fff3-0000-1000-8000-00805f9b34fb");
    /** Client characteristic configuration descriptor. */
    public static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    // ---------------------------------------------------------------------
    // DFU opcodes
    // ---------------------------------------------------------------------

    static final int OP_START_DFU = 0x01;
    static final int OP_RECEIVE_IMAGE = 0x02;
    static final int OP_VALIDATE = 0x03;
    static final int OP_ACTIVE_IMAGE_RESET = 0x04;
    static final int OP_RESET_SYSTEM = 0x05;
    static final int OP_TARGET_IMAGE_INFO = 0x06;
    static final int OP_CONNECTION_PARAMETERS = 0x07;
    static final int OP_REPORT_OTA_FUNCTION_VERSION = 0x09;
    static final int OP_BUFFER_CRC = 0x0A;
    static final int OP_CHECK_CURRENT_BUFFER = 0x0B;
    static final int OP_ENSURE_CURRENT_BUFFER = 0x0C;
    static final int OP_HANDSHAKE = 0x0E;

    /** Realtek receipt framing: [0x10, request opcode, status, params...]. */
    static final int RECEIPT_TYPE = 0x10;
    /** Unsolicited remote-state receipt: [0x10, 0x08, busyMode]. */
    static final int OP_REMOTE_STATE_CHANGED = 0x08;
    static final int DFU_STATUS_SUCCESS = 0x01;

    /** Work mode used for dial uploads (DfuConstants.OTA_MODE_SILENT_FUNCTION). */
    private static final int WORK_MODE_DIAL = 16;

    private static final int CONNECT_ATTEMPTS = 4;
    private static final long CONNECT_TIMEOUT_MS = 12000L;
    private static final long DISCOVER_TIMEOUT_MS = 30000L;
    // Same limits as the Realtek SDK: erasing flash can take seconds.
    private static final long WRITE_TIMEOUT_MS = 30000L;
    private static final long DATA_WRITE_TIMEOUT_MS = 15000L;
    private static final long RECEIPT_TIMEOUT_MS = 10000L;
    /** OnWear waits this long between closing the AB link and reconnecting (dfu/DfuManager.java). */
    private static final long REBOOT_DELAY_MS = 3000L;
    private static final int MAX_BUFFER_CHECK_RETRIES = 3;

    // ---------------------------------------------------------------------
    // Public entry point
    // ---------------------------------------------------------------------

    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile State state = State.IDLE;

    /** True while any upload is in progress; nothing else may connect to the watch then. */
    public static boolean isRunning() {
        return RUNNING.get();
    }

    /** Returns the current state of the uploader. */
    public State getState() {
        return state;
    }

    /**
     * Enters OTA mode on an authenticated {@link WatchClient}, disconnects it, uploads
     * {@code dialBin} through the Realtek DFU bootloader and reboots the watch.
     * Returns immediately; progress is reported through {@code cb} on the main thread.
     */
    public void upload(Context ctx, WatchClient client, String watchAddress, File dialBin, Progress cb) {
        if (ctx == null || client == null || watchAddress == null || dialBin == null || cb == null) {
            throw new IllegalArgumentException("ctx, client, watchAddress, dialBin and cb are required");
        }
        if (!RUNNING.compareAndSet(false, true)) {
            cb.onError("an upload is already running");
            return;
        }
        Thread worker = new Thread(
                () -> runUpload(ctx.getApplicationContext(), client, watchAddress, dialBin, cb),
                "MiniOnWear-DFU");
        worker.start();
    }

    // ---------------------------------------------------------------------
    // Session state
    // ---------------------------------------------------------------------

    private Context context;
    private WatchClient watchClient;
    private Progress callback;
    private File binFile;
    private String deviceAddress;

    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic controlPoint;
    private BluetoothGattCharacteristic dataChar;
    private BluetoothGattCharacteristic deviceInfoChar;
    private BluetoothGattCharacteristic protocolTypeChar;

    private final DeviceInfo deviceInfo = new DeviceInfo();
    private int protocolType = -1;
    private int negotiatedMtu = 23;
    private DialImage image;
    /** Protocol 0, the older of the two supported variants (p/d.java); else protocol 16 (q/i.java). */
    private boolean classic;
    private int maxBufferCheckSize = 256;
    private int bufferCheckChunkSize;
    /** AES-256/ECB when the watch reports encrypted uploads (deviceInfo.aes), else null. */
    private Cipher aesCipher;

    // Connection state, guarded by stateLock.
    private final Object stateLock = new Object();
    private int connectionState = BluetoothProfile.STATE_DISCONNECTED;
    private boolean connectCallbackReceived;
    private boolean servicesDiscovered;

    // GATT operation queue, guarded by opLock.
    private final Object opLock = new Object();
    private final ArrayDeque<Op> opQueue = new ArrayDeque<>();
    private Op currentOp;

    // Receipts from the control point, guarded by notifyLock.
    private final Object notifyLock = new Object();
    private final ArrayDeque<byte[]> notifications = new ArrayDeque<>();
    private boolean remoteBusy;
    private volatile boolean linkLost;

    private void setState(State next) {
        state = next;
        Log.d(TAG, "state: " + next);
    }

    private void runUpload(Context context, WatchClient client, String address, File file, Progress cb) {
        this.context = context;
        this.watchClient = client;
        this.deviceAddress = address;
        this.binFile = file;
        this.callback = cb;
        Log.i(TAG, "DFU upload, work mode " + WORK_MODE_DIAL + " (dial); firmware uses 0");
        boolean otaEntered = false;
        try {
            setState(State.CHECKING);
            connectWithRetries(false);
            checkCompatible();
            closeGatt();

            setState(State.ENTER_OTA);
            enterOtaMode();
            otaEntered = true;

            setState(State.CONNECTING);
            connectWithRetries(true);

            setState(State.READING_INFO);
            checkCompatible(); // again: the bootloader may report something else

            setState(State.ENABLING_NOTIFICATION);
            enableNotifications();
            requestMtu(256);

            setState(State.ENABLING_BUFFER_CHECK);
            enableBufferCheck();

            setState(State.TARGET_INFO);
            targetImageInfo();

            setState(State.START_DFU);
            startDfu();

            setState(State.RECEIVE_IMAGE);
            receiveImage();

            setState(State.SENDING_IMAGE);
            sendImage();

            setState(State.VALIDATING);
            validateImage();

            setState(State.ACTIVE_IMAGE);
            activeImage();

            setState(State.DONE);
            postDone();
        } catch (Exception e) {
            Log.w(TAG, "DFU failed in state " + state, e);
            if (otaEntered) {
                resetWatch();
            }
            setState(State.ERROR);
            String message = e.getMessage() != null ? e.getMessage() : e.toString();
            postError(message);
        } finally {
            closeGatt();
            RUNNING.set(false);
        }
    }

    /**
     * Reads from the watch whether this file could be sent, without changing anything on it. Blocking.
     *
     * @throws IOException with the reason if not
     */
    public void check(Context context, String address, File file) throws IOException {
        if (!RUNNING.compareAndSet(false, true)) {
            throw new IOException("an upload is already running");
        }
        this.context = context.getApplicationContext();
        this.deviceAddress = address;
        this.binFile = file;
        try {
            connectWithRetries(false);
            checkCompatible();
        } finally {
            closeGatt();
            RUNNING.set(false);
        }
    }

    /** Throws unless the dial file is valid and the watch uses a DFU variant implemented here. */
    private void checkCompatible() throws IOException {
        resolveCharacteristics();
        readDeviceInfo();
        String found = " (protocol " + protocolType + ", chip " + deviceInfo.icType
                + ", spec " + deviceInfo.specVersion + ")";
        classic = protocolType == 0;
        boolean known = classic ? deviceInfo.icType > 3 && deviceInfo.specVersion <= 2
                : protocolType == 16 && deviceInfo.specVersion >= 2 && deviceInfo.specVersion <= 5;
        if (!known) {
            throw new IOException("this watch uses an upload variant the app does not support" + found);
        }
        if (!deviceInfo.bufferCheck) {
            throw new IOException("this watch does not verify uploads block by block" + found);
        }
        try {
            aesCipher = deviceInfo.aes
                    ? Cipher.getInstance("AES/ECB/NoPadding") : null;
            if (aesCipher != null) {
                aesCipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(DEFAULT_AES_KEY, "AES"));
            }
        } catch (GeneralSecurityException e) {
            throw new IOException("AES is unavailable: " + e.getMessage());
        }
        if (aesCipher != null) {
            Log.i(TAG, "upload is AES-256 encrypted, mode " + deviceInfo.aesMode);
        }
        image = DialImage.read(binFile, deviceInfo.icType);
        Log.i(TAG, String.format(Locale.US, "image: header=%s imageId=0x%04X size=%d",
                hex(image.header), image.imageId, image.size));
    }

    /** Best effort RESET_SYSTEM, so a failed upload does not leave the watch waiting (q/g.java:222-231). */
    private void resetWatch() {
        if (gatt == null || controlPoint == null || linkLost) {
            return;
        }
        try {
            boolean ok = runOp(new Op(Op.WRITE, controlPoint, null, new byte[]{(byte) OP_RESET_SYSTEM},
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT, 0), 3000L);
            Log.i(TAG, "reset after failure " + (ok ? "sent" : "not sent"));
        } catch (Exception e) {
            Log.w(TAG, "reset after failure not sent: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------------
    // 1. AB "enter OTA" + disconnect
    // ---------------------------------------------------------------------

    private void enterOtaMode() throws IOException {
        // PacketData(1, 1) -> response PacketData(1, 2) {0} or {x, reason}; like OnWear, stop
        // unless the watch agrees (a/e/a.java:1137-1146, dfu/d.java).
        byte[] reply = watchClient.request(1, 1, null, 1, 2, 10000L);
        if (reply.length < 2) {
            throw new IOException("unexpected reply to the update request: " + hex(reply));
        }
        if (reply[0] != 0) {
            throw new IOException(reply[1] == 1 ? "watch battery is too low"
                    : "watch refused the update, reason " + (reply[1] & 0xFF));
        }
        sleep(1000L); // HTSmart delays 1 s before closing the link (dfu/d.java:142).
        try {
            watchClient.disconnect();
        } catch (Exception e) {
            Log.w(TAG, "disconnect failed: " + e);
        }
        long deadline = System.currentTimeMillis() + 3000L;
        while (watchClient.isReady() && System.currentTimeMillis() < deadline) {
            sleep(100L);
        }
        sleep(REBOOT_DELAY_MS);
    }

    // ---------------------------------------------------------------------
    // 2. Raw GATT connection
    // ---------------------------------------------------------------------

    /** @param refresh drop Android's service cache, because the bootloader may expose other services */
    private void connectWithRetries(boolean refresh) throws IOException {
        IOException lastError = null;
        for (int attempt = 1; attempt <= CONNECT_ATTEMPTS; attempt++) {
            if (attempt > 1) {
                Log.i(TAG, "reconnect attempt " + attempt + "/" + CONNECT_ATTEMPTS);
                sleep(2000L);
            }
            try {
                if (connectOnce(refresh) && discoverServices()) {
                    return;
                }
            } catch (IOException e) {
                lastError = e;
                Log.w(TAG, "connect attempt failed: " + e.getMessage());
            }
            closeGatt();
        }
        throw new IOException("cannot connect to the watch at " + deviceAddress
                + (lastError != null ? ": " + lastError.getMessage() : ""));
    }

    private boolean connectOnce(boolean refresh) throws IOException {
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        if (manager == null) {
            throw new IOException("BluetoothManager unavailable");
        }
        BluetoothAdapter adapter = manager.getAdapter();
        if (adapter == null) {
            throw new IOException("BluetoothAdapter unavailable");
        }
        if (!adapter.isEnabled()) {
            throw new IOException("Bluetooth is disabled");
        }
        BluetoothDevice device = adapter.getRemoteDevice(deviceAddress);

        synchronized (stateLock) {
            connectionState = BluetoothProfile.STATE_CONNECTING;
            connectCallbackReceived = false;
            servicesDiscovered = false;
            negotiatedMtu = 23;
            linkLost = false;
            gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        }
        if (gatt == null) {
            return false;
        }
        synchronized (stateLock) {
            long deadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MS;
            while (connectionState != BluetoothProfile.STATE_CONNECTED && !connectCallbackReceived) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0L) {
                    break;
                }
                try {
                    stateLock.wait(remain);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (connectionState != BluetoothProfile.STATE_CONNECTED) {
                return false;
            }
        }
        // Best effort, like com.realsil.sdk.core.bluetooth.impl.BluetoothGattImpl.refresh():
        // the bootloader exposes different services than the watch, so drop a stale cache.
        if (refresh) {
            refreshGattCache(gatt);
        }
        sleep(refresh ? 1600L : 300L); // k/d.java:p() waits as long after connecting
        return true;
    }

    private static void refreshGattCache(BluetoothGatt gatt) {
        try {
            gatt.getClass().getMethod("refresh").invoke(gatt);
        } catch (Throwable t) {
            Log.d(TAG, "gatt cache refresh not available: " + t);
        }
    }

    private boolean discoverServices() {
        synchronized (stateLock) {
            servicesDiscovered = false;
            if (gatt == null || !gatt.discoverServices()) {
                Log.w(TAG, "discoverServices() rejected");
                return false;
            }
            long deadline = System.currentTimeMillis() + DISCOVER_TIMEOUT_MS;
            while (!servicesDiscovered) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0L) {
                    break;
                }
                try {
                    stateLock.wait(remain);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return servicesDiscovered;
        }
    }

    private void resolveCharacteristics() throws IOException {
        controlPoint = dataChar = deviceInfoChar = protocolTypeChar = null;
        BluetoothGattService dfuService = gatt.getService(DFU_SERVICE_UUID);
        BluetoothGattService otaService = gatt.getService(OTA_SERVICE_UUID);
        if (dfuService != null) {
            controlPoint = dfuService.getCharacteristic(DFU_CONTROL_POINT_UUID);
            dataChar = dfuService.getCharacteristic(DFU_DATA_UUID);
        }
        if (otaService != null) {
            deviceInfoChar = otaService.getCharacteristic(OTA_DEVICE_INFO_UUID);
            protocolTypeChar = otaService.getCharacteristic(OTA_PROTOCOL_TYPE_UUID);
        }
        // fff3 is missing on protocol 0 watches (GattDfuAdapter.java:325-333).
        if (controlPoint == null || dataChar == null || deviceInfoChar == null) {
            Log.w(TAG, "upload characteristics missing, found: " + dumpServices());
            throw new IOException("the watch doesn't offer its upload service");
        }
    }

    private String dumpServices() {
        if (gatt == null) {
            return "gatt=null";
        }
        StringBuilder sb = new StringBuilder();
        List<BluetoothGattService> services = gatt.getServices();
        if (services != null) {
            for (BluetoothGattService service : services) {
                sb.append("\n  ").append(service.getUuid());
                for (BluetoothGattCharacteristic c : service.getCharacteristics()) {
                    sb.append("\n    ").append(c.getUuid()).append(" props=0x").append(Integer.toHexString(c.getProperties()));
                }
            }
        }
        return sb.toString();
    }

    private void closeGatt() {
        BluetoothGatt g = gatt;
        gatt = null;
        if (g != null) {
            try {
                g.disconnect();
            } catch (Exception ignored) {
            }
            try {
                g.close();
            } catch (Exception ignored) {
            }
        }
        synchronized (opLock) {
            opQueue.clear();
            currentOp = null;
            opLock.notifyAll();
        }
        synchronized (stateLock) {
            connectionState = BluetoothProfile.STATE_DISCONNECTED;
            stateLock.notifyAll();
        }
    }

    // ---------------------------------------------------------------------
    // 3. Device info
    // ---------------------------------------------------------------------

    private void readDeviceInfo() throws IOException {
        if (protocolTypeChar == null) {
            protocolType = 0;
        } else {
            byte[] value = readCharacteristic(protocolTypeChar);
            protocolType = value.length >= 2 ? le16(value, 0) : -1;
        }
        byte[] info = readCharacteristic(deviceInfoChar);
        Log.i(TAG, "device info " + hex(info));
        if (info.length < 4) {
            throw new IOException("unexpected device info " + hex(info));
        }
        if (protocolType == 0) {
            deviceInfo.parseX0000(info);
        } else {
            deviceInfo.parseX0010(info);
        }
        Log.i(TAG, String.format(Locale.US,
                "remote: protocolType=%d icType=%d specVersion=%d bufferCheck=%b aes=%b mtu=%d",
                protocolType, deviceInfo.icType, deviceInfo.specVersion, deviceInfo.bufferCheck,
                deviceInfo.aes, deviceInfo.mtu));
    }

    // ---------------------------------------------------------------------
    // 4. Notifications + MTU
    // ---------------------------------------------------------------------

    private void enableNotifications() throws IOException {
        if (!gatt.setCharacteristicNotification(controlPoint, true)) {
            throw new IOException("setCharacteristicNotification failed");
        }
        Op op = new Op(Op.DESCRIPTOR_WRITE, controlPoint, CCCD_UUID,
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE, 0, 0);
        if (!runOp(op, 15000L)) {
            throw new IOException("CCCD write failed");
        }
    }

    private void requestMtu(int mtu) throws IOException {
        Op op = new Op(Op.MTU, null, null, null, 0, mtu);
        int result = runOpRaw(op, 5000L);
        if (result == 1) {
            Log.i(TAG, "negotiated MTU " + negotiatedMtu);
        } else {
            Log.w(TAG, "MTU request did not complete (result=" + result + "), keeping " + negotiatedMtu);
            if (result == -1) {
                throw new IOException("MTU request timed out");
            }
        }
    }

    private int packetSize() {
        int payload = negotiatedMtu - 3;
        if (payload < 16) {
            return 16;
        }
        return (payload / 16) * 16; // k/d.java:149-152, capped at mtu-3 instead of mtu
    }

    // ---------------------------------------------------------------------
    // 5. Buffer check (0x09), image info (0x06), start (0x01), receive (0x02)
    // ---------------------------------------------------------------------

    private void enableBufferCheck() throws IOException {
        // k/h.java:22-58. Without block checks the SDK falls back to a blind transfer; we stop instead.
        byte[] receipt = commandOk(OP_REPORT_OTA_FUNCTION_VERSION,
                new byte[]{(byte) OP_REPORT_OTA_FUNCTION_VERSION}, 3000L);
        maxBufferCheckSize = Math.max(16, le16(receipt, 3));
        if (deviceInfo.specVersion < 4 && receipt.length >= 7) {
            int mtu = le16(receipt, 5);
            if (mtu > 0) {
                bufferCheckChunkSize = Math.max(16, ((mtu - 3) / 16) * 16); // k/d.java:291-298
            }
        }
        Log.i(TAG, "buffer check: maxBufferCheckSize=" + maxBufferCheckSize
                + " chunk=" + (bufferCheckChunkSize > 0 ? bufferCheckChunkSize : packetSize()));
    }

    private void targetImageInfo() throws IOException {
        byte[] receipt = commandOk(OP_TARGET_IMAGE_INFO,
                new byte[]{(byte) OP_TARGET_IMAGE_INFO, (byte) image.imageId, (byte) (image.imageId >> 8)},
                RECEIPT_TIMEOUT_MS);
        int originalFwVersion = receipt.length >= 5 ? le16(receipt, 3) : 0;
        int remoteOffset = 0;
        if (receipt.length >= 11) {
            remoteOffset = le32(receipt, 7);
        } else if (receipt.length >= 9) {
            remoteOffset = le32(receipt, 5);
        }
        // Breakpoint resume is disabled (HTSmart dfu/f.java:191), so the offset is only logged.
        Log.i(TAG, "target image: originalFwVersion=" + originalFwVersion + " remoteOffset=" + remoteOffset + " (ignored)");
    }

    private void startDfu() throws IOException {
        byte[] packet = new byte[17];
        packet[0] = (byte) OP_START_DFU;
        System.arraycopy(image.header, 0, packet, 1, 12);
        // packet[13] = 0 (q/g.java:479-503): header + 0 + 3 reserved zero bytes.
        encrypt(packet, 1, 16); // q/g.java:484-485 encrypts those 16 bytes when AES is on
        commandOk(OP_START_DFU, packet, RECEIPT_TIMEOUT_MS);
    }

    private void receiveImage() throws IOException {
        // k/n.java:53-57 / q/g.java:241-247, p/b.java:h(). No receipt is expected for this command.
        writeControl(new byte[]{(byte) OP_RECEIVE_IMAGE, (byte) image.imageId, (byte) (image.imageId >> 8),
                (byte) firstOffset(), 0, 0, 0});
    }

    /** Protocol 16 sends the 12-byte header again as data; protocol 0 starts right behind it. */
    private int firstOffset() {
        return classic ? DialImage.HEADER_SIZE : 0;
    }

    // ---------------------------------------------------------------------
    // 6. Image transfer
    // ---------------------------------------------------------------------

    /** Offsets, here and in the receipts, count from the 12-byte header (q/g.java:594-718, p/b.java:561-682). */
    private void sendImage() throws IOException {
        long total = image.size;
        int chunkSize = packetSize();
        if (bufferCheckChunkSize > 0) {
            chunkSize = Math.min(bufferCheckChunkSize, chunkSize);
        }
        byte[] buffer = new byte[maxBufferCheckSize];
        long sent = firstOffset();
        int retries = 0;
        int lastPercent = -1;
        try (RandomAccessFile raf = new RandomAccessFile(binFile, "r")) {
            while (sent < total) {
                int n = (int) Math.min(buffer.length, total - sent);
                raf.seek(DialImage.OFFSET + sent);
                raf.readFully(buffer, 0, n);
                for (int off = 0; off < n; off += chunkSize) {
                    int len = Math.min(n - off, chunkSize);
                    encrypt(buffer, off, len); // q/g.java:670-681, before the write and before the CRC
                    writeData(Arrays.copyOfRange(buffer, off, off + len));
                }

                int crc = crc16(buffer, n);
                byte[] receipt = command(OP_BUFFER_CRC, new byte[]{
                        (byte) OP_BUFFER_CRC,
                        (byte) n, (byte) (n >> 8),
                        (byte) crc, (byte) (crc >> 8)}, RECEIPT_TIMEOUT_MS);
                int status = receipt.length > 2 ? receipt[2] & 0xFF : 0xFF;
                long remoteOffset = receipt.length >= 7 ? le32(receipt, 3) : -1;
                if (status == DFU_STATUS_SUCCESS) {
                    long next = remoteOffset >= 0 ? remoteOffset : sent + n;
                    if (next <= sent || next > total) {
                        throw new IOException("watch reports offset " + next + " after " + (sent + n) + " bytes");
                    }
                    sent = next;
                    retries = 0;
                } else if (status >= 5 && status <= 7) {
                    retries++;
                    Log.w(TAG, "block rejected: " + dfuStatusName(status) + " remoteOffset=" + remoteOffset
                            + " retry=" + retries);
                    if (retries >= MAX_BUFFER_CHECK_RETRIES) {
                        throw new IOException("block rejected " + retries + " times: " + dfuStatusName(status));
                    }
                    if (remoteOffset >= firstOffset() && remoteOffset <= sent) {
                        sent = remoteOffset;
                    }
                } else {
                    throw new IOException("block failed: " + dfuStatusName(status));
                }

                int percent = (int) (sent * 100L / total);
                if (percent != lastPercent) {
                    lastPercent = percent;
                    postProgress(percent);
                }
            }
        }
    }

    /** Encrypts one chunk in place when the watch wants AES; no-op otherwise. */
    private void encrypt(byte[] data, int offset, int length) throws IOException {
        if (aesCipher == null) {
            return;
        }
        try {
            aesEncryptChunk(aesCipher, deviceInfo.aesMode, data, offset, length);
        } catch (GeneralSecurityException e) {
            throw new IOException("AES encrypt failed: " + e.getMessage());
        }
    }

    /**
     * Encrypts 16-byte blocks in place with AES-256 ECB, like AesJni.aesEncrypt. Mode 0
     * (AES_MODE_16_FIRST) encrypts only the first block of the chunk; mode 1 (AES_MODE_16_N)
     * every full block, leaving a tail shorter than 16 bytes plain (q/g.java:670-681).
     */
    static void aesEncryptChunk(Cipher cipher, int aesMode, byte[] data, int offset, int length)
            throws GeneralSecurityException {
        int blocks = length / 16;
        if (aesMode == 0) {
            blocks = Math.min(blocks, 1);
        }
        if (blocks > 0) {
            byte[] encrypted = cipher.doFinal(data, offset, blocks * 16);
            System.arraycopy(encrypted, 0, data, offset, encrypted.length);
        }
    }

    // ---------------------------------------------------------------------
    // 7. Validate + activate
    // ---------------------------------------------------------------------

    private void validateImage() throws IOException {
        byte[] packet = classic
                ? new byte[]{(byte) OP_VALIDATE, (byte) image.imageId, (byte) (image.imageId >> 8)}
                : new byte[]{(byte) OP_VALIDATE, (byte) image.imageId, (byte) (image.imageId >> 8), 1};
        long timeout = Math.max(10000L, (binFile.length() / (1024L * 1024L) + 1L) * 4000L);
        commandOk(OP_VALIDATE, packet, timeout);
        Log.i(TAG, "image validated");
    }

    private void activeImage() {
        try {
            Op op = new Op(Op.WRITE, controlPoint, null,
                    new byte[]{(byte) OP_ACTIVE_IMAGE_RESET},
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT, 0);
            boolean ok = runOp(op, 3000L);
            Log.i(TAG, "active-image reset " + (ok ? "acknowledged" : "not acknowledged (device probably rebooting)"));
        } catch (Exception e) {
            // q/g.java:275-301 treats a missing active-image ack as success by default.
            Log.w(TAG, "active-image reset failed, treating as success: " + e.getMessage());
        }
        sleep(500L);
    }

    // ---------------------------------------------------------------------
    // 8. Command / receipt helpers
    // ---------------------------------------------------------------------

    private byte[] command(int opcode, byte[] payload, long receiptTimeoutMs) throws IOException {
        writeControl(payload);
        byte[] receipt = awaitNotification(opcode, receiptTimeoutMs);
        if (receipt == null) {
            checkLink();
            throw new IOException(String.format(Locale.US, "timeout waiting for DFU receipt 0x%02X", opcode));
        }
        return receipt;
    }

    private void checkLink() throws IOException {
        if (linkLost) {
            throw new IOException("connection to the watch was lost");
        }
    }

    private byte[] commandOk(int opcode, byte[] payload, long receiptTimeoutMs) throws IOException {
        byte[] receipt = command(opcode, payload, receiptTimeoutMs);
        int status = receipt.length > 2 ? receipt[2] & 0xFF : 0xFF;
        if (status != DFU_STATUS_SUCCESS) {
            throw new IOException(String.format(Locale.US, "DFU command 0x%02X failed: status=0x%02X (%s)",
                    opcode, status, dfuStatusName(status)));
        }
        return receipt;
    }

    private static String dfuStatusName(int status) {
        switch (status) {
            case 0x01:
                return "SUCCESS";
            case 0x02:
                return "INVALID_PARAM";
            case 0x03:
                return "OPERATION_FAILED";
            case 0x04:
                return "DATA_SIZE_EXCEEDS_LIMIT";
            case 0x05:
                return "CRC_ERROR";
            case 0x06:
                return "BUFFER_CHECK_LENGTH_ERROR";
            case 0x07:
                return "FLASH_WRITE_ERROR";
            case 0x08:
                return "FLASH_ERASE_ERROR";
            default:
                return "UNKNOWN";
        }
    }

    private void waitWhileRemoteBusy() throws IOException {
        long deadline = System.currentTimeMillis() + 60000L;
        synchronized (notifyLock) {
            while (remoteBusy) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0L) {
                    throw new IOException("remote stayed busy for 60 s");
                }
                try {
                    notifyLock.wait(remain);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted while remote busy");
                }
            }
        }
    }

    private byte[] awaitNotification(int opcode, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (notifyLock) {
            while (true) {
                while (!notifications.isEmpty()) {
                    byte[] packet = notifications.poll();
                    if (packet.length >= 2 && (packet[0] & 0xFF) == RECEIPT_TYPE) {
                        int received = packet[1] & 0xFF;
                        if (opcode < 0 || received == opcode) {
                            return packet;
                        }
                        Log.w(TAG, String.format(Locale.US, "dropping stale receipt 0x%02X: %s", received, hex(packet)));
                    }
                }
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0L || linkLost) {
                    return null;
                }
                try {
                    notifyLock.wait(remain);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // 9. GATT operation queue (one outstanding operation, like BaseDfuTask)
    // ---------------------------------------------------------------------

    private static final class Op {
        static final int WRITE = 1;
        static final int READ = 2;
        static final int DESCRIPTOR_WRITE = 3;
        static final int MTU = 4;

        final int kind;
        final BluetoothGattCharacteristic characteristic;
        final UUID descriptorUuid;
        final byte[] value;
        final int writeType;
        final int mtu;

        boolean done;
        boolean success;
        byte[] readValue;

        Op(int kind, BluetoothGattCharacteristic characteristic, UUID descriptorUuid,
            byte[] value, int writeType, int mtu) {
            this.kind = kind;
            this.characteristic = characteristic;
            this.descriptorUuid = descriptorUuid;
            this.value = value;
            this.writeType = writeType;
            this.mtu = mtu;
        }
    }

    /** 1 = success, 0 = started but failed, -1 = timed out. */
    private int runOpRaw(Op op, long timeoutMs) {
        synchronized (opLock) {
            opQueue.add(op);
            if (currentOp == null) {
                startNextOpLocked();
            }
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (!op.done) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0L) {
                    break;
                }
                try {
                    opLock.wait(remain);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (op.done) {
                return op.success ? 1 : 0;
            }
            Log.w(TAG, "GATT operation timed out");
            if (currentOp == op) {
                currentOp = null;
            }
            return -1;
        }
    }

    private boolean runOp(Op op, long timeoutMs) throws IOException {
        int result = runOpRaw(op, timeoutMs);
        if (result == 1) {
            return true;
        }
        if (result == 0) {
            return false;
        }
        throw new IOException("GATT operation timed out");
    }

    private void startNextOpLocked() {
        Op op = opQueue.poll();
        currentOp = op;
        if (op == null) {
            return;
        }
        boolean started;
        try {
            switch (op.kind) {
                case Op.READ:
                    started = gatt != null && gatt.readCharacteristic(op.characteristic);
                    break;
                case Op.DESCRIPTOR_WRITE:
                    started = writeDescriptor(op.characteristic, op.descriptorUuid, op.value);
                    break;
                case Op.MTU:
                    started = gatt != null && gatt.requestMtu(op.mtu);
                    break;
                case Op.WRITE:
                default:
                    started = writeCharacteristic(op.characteristic, op.value, op.writeType);
                    break;
            }
        } catch (Exception e) {
            Log.w(TAG, "GATT operation failed to start: " + e);
            started = false;
        }
        if (!started) {
            op.done = true;
            op.success = false;
            currentOp = null;
            startNextOpLocked();
        }
    }

    private void completeOp(boolean success, byte[] value) {
        synchronized (opLock) {
            Op op = currentOp;
            if (op != null) {
                op.done = true;
                op.success = success;
                op.readValue = value;
                currentOp = null;
            }
            opLock.notifyAll();
            startNextOpLocked();
        }
    }

    private boolean writeCharacteristic(BluetoothGattCharacteristic characteristic, byte[] value, int writeType) {
        if (gatt == null || characteristic == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return gatt.writeCharacteristic(characteristic, value, writeType) == BluetoothGatt.GATT_SUCCESS;
        }
        characteristic.setWriteType(writeType);
        characteristic.setValue(value);
        return gatt.writeCharacteristic(characteristic);
    }

    private boolean writeDescriptor(BluetoothGattCharacteristic characteristic, UUID descriptorUuid, byte[] value) {
        if (gatt == null || characteristic == null || descriptorUuid == null) {
            return false;
        }
        BluetoothGattDescriptor descriptor = characteristic.getDescriptor(descriptorUuid);
        if (descriptor == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return gatt.writeDescriptor(descriptor, value) == BluetoothGatt.GATT_SUCCESS;
        }
        descriptor.setValue(value);
        return gatt.writeDescriptor(descriptor);
    }

    private void writeControl(byte[] payload) throws IOException {
        waitWhileRemoteBusy();
        Op op = new Op(Op.WRITE, controlPoint, null, payload,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT, 0);
        if (!runOp(op, WRITE_TIMEOUT_MS)) {
            checkLink();
            throw new IOException("control point write failed");
        }
    }

    private void writeData(byte[] payload) throws IOException {
        waitWhileRemoteBusy();
        Op op = new Op(Op.WRITE, dataChar, null, payload,
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE, 0);
        if (!runOp(op, DATA_WRITE_TIMEOUT_MS)) {
            checkLink();
            throw new IOException("data write failed");
        }
    }

    private byte[] readCharacteristic(BluetoothGattCharacteristic characteristic) throws IOException {
        Op op = new Op(Op.READ, characteristic, null, null, 0, 0);
        if (!runOp(op, 5000L)) {
            throw new IOException("read failed: " + characteristic.getUuid());
        }
        return op.readValue != null ? op.readValue : new byte[0];
    }

    // ---------------------------------------------------------------------
    // 10. BluetoothGattCallback
    // ---------------------------------------------------------------------

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            Log.i(TAG, "connection state=" + newState + " status=" + status);
            synchronized (stateLock) {
                connectionState = newState;
                connectCallbackReceived = true;
                stateLock.notifyAll();
            }
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                synchronized (notifyLock) {
                    linkLost = true;
                    remoteBusy = false;
                    notifyLock.notifyAll();
                }
                completeOp(false, null);
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            Log.i(TAG, "services discovered, status=" + status);
            synchronized (stateLock) {
                servicesDiscovered = status == BluetoothGatt.GATT_SUCCESS;
                stateLock.notifyAll();
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                negotiatedMtu = mtu;
            }
            completeOp(status == BluetoothGatt.GATT_SUCCESS, null);
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            completeOp(status == BluetoothGatt.GATT_SUCCESS, null);
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            completeOp(status == BluetoothGatt.GATT_SUCCESS, null);
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            completeOp(status == BluetoothGatt.GATT_SUCCESS, c.getValue());
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value, int status) {
            completeOp(status == BluetoothGatt.GATT_SUCCESS, value);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            handleNotification(c, c.getValue());
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            handleNotification(c, value);
        }
    };

    private void handleNotification(BluetoothGattCharacteristic characteristic, byte[] value) {
        if (value == null || controlPoint == null || !controlPoint.getUuid().equals(characteristic.getUuid())) {
            return;
        }
        synchronized (notifyLock) {
            if (value.length >= 3 && (value[0] & 0xFF) == RECEIPT_TYPE && (value[1] & 0xFF) == OP_REMOTE_STATE_CHANGED) {
                // k/e.java:379-394 + i/b.java:118-131: busyMode 1 means the remote is still
                // flashing the previous buffer; wait for 0 before the next command.
                remoteBusy = value[2] == 1;
                Log.i(TAG, "remote busy=" + remoteBusy);
            } else {
                notifications.add(value);
            }
            notifyLock.notifyAll();
        }
    }

    // ---------------------------------------------------------------------
    // 11. Helpers
    // ---------------------------------------------------------------------

    private void postProgress(int percent) {
        mainHandler.post(() -> {
            Progress cb = callback;
            if (cb != null) {
                cb.onProgress(percent);
            }
        });
    }

    private void postDone() {
        mainHandler.post(() -> {
            Progress cb = callback;
            if (cb != null) {
                cb.onDone();
            }
        });
    }

    private void postError(String message) {
        mainHandler.post(() -> {
            Progress cb = callback;
            if (cb != null) {
                cb.onError(message);
            }
        });
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static int le16(byte[] data, int offset) {
        if (data == null || offset + 1 >= data.length) {
            return 0;
        }
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private static int le32(byte[] data, int offset) {
        if (data == null || offset + 3 >= data.length) {
            return 0;
        }
        return (data[offset] & 0xFF)
                | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16)
                | ((data[offset + 3] & 0xFF) << 24);
    }

    private static String hex(byte[] data) {
        if (data == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format(Locale.US, "%02X", b));
        }
        return sb.toString();
    }

    /**
     * Buffer CRC used by OPCODE_DFU_REPORT_BUFFER_CRC: XOR of little-endian 16-bit words,
     * byte-swapped. Exact port of BaseDfuTask.a(byte[], int) (BaseDfuTask.java:531-537).
     */
    static int crc16(byte[] data, int length) {
        short s = 0;
        for (int i = 0; i + 1 < length; i += 2) {
            s = (short) (s ^ (short) (((data[i + 1] & 0xFF) << 8) | (data[i] & 0xFF)));
        }
        if ((length & 1) == 1) {
            // Odd tail: the SDK reads past the valid data into a zero-padded buffer.
            s = (short) (s ^ (short) ((data[length - 1] & 0xFF)));
        }
        return ((s & 0xFF) << 8) | ((s >> 8) & 0xFF);
    }

    // ---------------------------------------------------------------------
    // 12. Device info model (port of DeviceInfo.parseX0010)
    // ---------------------------------------------------------------------

    static final class DeviceInfo {
        int icType = 3;
        int specVersion;
        int mode;
        boolean bufferCheck;
        boolean aes;
        int aesMode;
        int mtu;

        /** Port of DeviceInfo.parseX0010 (DeviceInfo.java:1399-1487). */
        void parseX0010(byte[] b) {
            if (b == null || b.length < 2) {
                return;
            }
            icType = b[0] & 0xFF;
            specVersion = b[1] & 0x0F;
            if (specVersion < 4) {
                if (b.length >= 4) {
                    setMode(b[3] & 0xFF);
                }
            } else {
                if (b.length >= 3) {
                    setMode(b[2] & 0xFF);
                }
                if (b.length >= 7) {
                    mtu = le16(b, 6);
                }
            }
        }

        /** Port of DeviceInfo.parseX0000 (DeviceInfo.java:1282-1397); the mode byte is at 3 in every version. */
        void parseX0000(byte[] b) {
            icType = b[0] & 0xFF;
            specVersion = b[1] & 0x0F;
            setMode(b[3] & 0xFF);
        }

        /** Port of DeviceInfo.setMode (DeviceInfo.java:1050-1059). */
        private void setMode(int value) {
            mode = value;
            bufferCheck = (value & 1) != 0;
            aes = (value & 2) != 0;
            aesMode = (value & 4) >> 2;
        }
    }

    // ---------------------------------------------------------------------
    // 13. Self-check for the pure helpers (no Android objects involved)
    // ---------------------------------------------------------------------

    public static void main(String[] args) {
        selfCheck();
        System.out.println("DfuUploader self-check OK");
    }

    static void selfCheck() {
        check(crc16(new byte[]{0x01, 0x02}, 2) == 0x0102, "crc16 of one word");
        check(crc16(new byte[]{0x10, 0x20, 0x30, 0x40}, 4) == 0x2060, "crc16 of two words");
        check(crc16(new byte[]{0x01, 0x02, 0x03}, 3) == 0x0202, "crc16 odd tail");
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(DEFAULT_AES_KEY, "AES"));
            // Reference: openssl enc -aes-256-ecb -nopad -K <DEFAULT_AES_KEY hex>
            check(hex(cipher.doFinal(new byte[]{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15}))
                            .equals("3ACD425F4C991366127B9455B8425E1F"),
                    "AES-256 ECB with the default key");
            byte[] data = new byte[40];
            for (int i = 0; i < data.length; i++) {
                data[i] = (byte) i;
            }
            aesEncryptChunk(cipher, 0, data, 0, data.length);
            check(hex(data).equals("3ACD425F4C991366127B9455B8425E1F"
                            + "101112131415161718191A1B1C1D1E1F2021222324252627"),
                    "AES mode 0 encrypts only the first block of a chunk");
            data = new byte[40];
            for (int i = 0; i < data.length; i++) {
                data[i] = (byte) i;
            }
            aesEncryptChunk(cipher, 1, data, 0, data.length);
            check(hex(data).equals("3ACD425F4C991366127B9455B8425E1F"
                            + "581F4D3019BF2A0B77B3D4C3610A149D2021222324252627"),
                    "AES mode 1 encrypts all full blocks, tail stays plain");
        } catch (Exception e) {
            throw new AssertionError("AES self-check failed: " + e);
        }
    }

    private static void check(boolean condition, String what) {
        if (!condition) {
            throw new AssertionError(what);
        }
    }
}
