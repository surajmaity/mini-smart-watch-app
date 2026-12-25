package com.onwear.mini.ble;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;

import com.onwear.mini.data.Prefs;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Minimal HTSmart wristband2 GATT client for the DIZO Watch 2.
 *
 * Transport: AB frames (CRC-16/ARC), reliable writes with ACK + sequence, command TLVs.
 */
public final class WatchClient {

    private static final String TAG = "WatchClient";
    private static WatchClient instance;

    public enum State { DISCONNECTED, CONNECTING, CONNECTED, READY, ERROR }

    public interface Listener {
        void onState(State state, String detail);

        void onPacket(int cmd, int key, byte[] data);
    }

    public interface ScanListener {
        void onDevice(String name, String address, int rssi);
    }

    public static synchronized WatchClient get(Context context) {
        if (instance == null) {
            instance = new WatchClient(context.getApplicationContext());
        }
        return instance;
    }

    private final Context context;
    private final BluetoothAdapter adapter;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Handler eventHandler;
    private final ExecutorService dispatchExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService commandExecutor = Executors.newSingleThreadExecutor();

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile ScanListener scanListener;
    private volatile State state = State.DISCONNECTED;

    private BluetoothLeScanner scanner;
    private volatile String connectAddress;
    private volatile String connectName;
    private volatile WatchInfo info;
    private volatile int mtu = 23;
    private volatile BluetoothGatt gatt;
    private volatile BluetoothGattCharacteristic writeChar;
    private volatile BluetoothGattCharacteristic notifyChar;

    // ---- write serialization (all GATT writes happen on eventHandler) ----
    private static final class WriteOp {
        final byte[] frame;
        final CountDownLatch done;

        WriteOp(byte[] frame, CountDownLatch done) {
            this.frame = frame;
            this.done = done;
        }
    }

    private final Object writeLock = new Object();
    private final ArrayDeque<WriteOp> writeQueue = new ArrayDeque<>();
    private WriteOp currentWrite;

    // ---- ACK waiting ----
    private final Object ackLock = new Object();
    private boolean waitingAck;
    private int waitingSeq;
    private boolean ackArrived;
    private boolean ackError;

    private int seq = 1;
    /** Bumped whenever the connection is reset, so blocked commands from the old one give up. */
    private volatile int link;

    /** One command at a time: sequence number and ACK state are shared. */
    private final Object sendLock = new Object();

    // ---- receive assembly (eventHandler only) ----
    private static final long RX_TIMEOUT_MS = 10000;
    private final Protocol.Reassembler rx = new Protocol.Reassembler();
    private final Runnable rxTimeout = this::onRxTimeout;

    private final Map<Integer, Waiter> waiters = new HashMap<>();

    private static final class Waiter {
        final CountDownLatch latch = new CountDownLatch(1);
        volatile byte[] data;
        volatile boolean cancelled;

        void complete(byte[] value) {
            data = value;
            latch.countDown();
        }

        void cancel() {
            cancelled = true;
            latch.countDown();
        }
    }

    private WatchClient(Context context) {
        this.context = context;
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        this.adapter = manager == null ? null : manager.getAdapter();
        HandlerThread thread = new HandlerThread("watch-events");
        thread.start();
        this.eventHandler = new Handler(thread.getLooper());
    }

    /** onState arrives on the main thread, onPacket on a background thread. */
    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** Capabilities and settings, or null while not connected or if the watch did not send them. */
    public WatchInfo getInfo() {
        return info;
    }

    public State getState() {
        return state;
    }

    public boolean isReady() {
        return state == State.READY;
    }

    public String getAddress() {
        return Prefs.mac(context);
    }

    // ------------------------------------------------------------------ scan

    public void startScan(ScanListener listener) {
        stopScan(); // a second start would fail
        this.scanListener = listener;
        if (adapter == null || !adapter.isEnabled()) {
            postState(State.ERROR, "Bluetooth is off");
            return;
        }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            postState(State.ERROR, "No BLE scanner");
            return;
        }
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        scanner.startScan(null, settings, scanCallback);
    }

    public void stopScan() {
        try {
            if (scanner != null) {
                scanner.stopScan(scanCallback);
            }
        } catch (Exception e) {
            Log.w(TAG, "stopScan", e);
        }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            String name = null;
            try {
                name = device.getName();
            } catch (SecurityException ignored) {
            }
            if (name == null && result.getScanRecord() != null) {
                name = result.getScanRecord().getDeviceName();
            }
            ScanListener l = scanListener;
            if (name != null && l != null) {
                l.onDevice(name, device.getAddress(), result.getRssi());
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            postState(State.ERROR, "Scan failed: " + errorCode);
        }
    };

    // -------------------------------------------------------------- connect

    /**
     * @param name shown to the user once the watch accepted us
     * @param wait true: keep waiting, with little power, until the watch comes into range
     */
    public void connect(String address, String name, boolean wait) {
        stopScan();
        if (adapter == null || !adapter.isEnabled()) {
            postState(State.ERROR, "Bluetooth is off");
            return;
        }
        closeLink();
        connectAddress = address;
        connectName = name;
        setState(State.CONNECTING, address);
        BluetoothDevice device = adapter.getRemoteDevice(address);
        gatt = device.connectGatt(context, wait, gattCallback, BluetoothDevice.TRANSPORT_LE);
        if (gatt == null) {
            setState(State.ERROR, "connectGatt failed");
        }
    }

    public void disconnect() {
        closeLink();
        setState(State.DISCONNECTED, "");
    }

    /** Drops the connection on a setup error, so the watch advertises again and can be rescanned. */
    private void fail(String detail) {
        closeLink();
        setState(State.ERROR, detail);
    }

    /** Closes GATT and clears everything that belongs to the old connection. */
    private synchronized void closeLink() {
        BluetoothGatt g = gatt;
        gatt = null;
        writeChar = null;
        notifyChar = null;
        info = null;
        mtu = 23;
        if (g != null) {
            try {
                g.disconnect();
                g.close();
            } catch (Exception e) {
                Log.w(TAG, "close", e);
            }
        }
        synchronized (ackLock) {
            link++;
            seq = 1;
            ackLock.notifyAll();
        }
        List<WriteOp> dropped;
        synchronized (writeLock) {
            dropped = new ArrayList<>(writeQueue);
            writeQueue.clear();
            if (currentWrite != null) {
                dropped.add(currentWrite);
                currentWrite = null;
            }
        }
        for (WriteOp op : dropped) {
            if (op.done != null) {
                op.done.countDown();
            }
        }
        synchronized (waiters) {
            for (Waiter waiter : waiters.values()) {
                waiter.cancel();
            }
            waiters.clear();
        }
        eventHandler.post(() -> {
            eventHandler.removeCallbacks(rxTimeout);
            rx.reset();
        });
    }

    /** True for late callbacks of a connection that was already replaced. */
    private boolean isStale(BluetoothGatt g) {
        BluetoothGatt current = gatt; // null until connectGatt() returns
        return current != null && current != g;
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (isStale(g)) {
                return;
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                setState(State.CONNECTED, "requesting MTU");
                g.requestMtu(Protocol.MTU_REQUEST);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                closeLink();
                setState(State.DISCONNECTED, status == 0 ? "" : "status " + status);
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int newMtu, int status) {
            Log.d(TAG, "MTU " + newMtu + " status " + status);
            if (isStale(g)) {
                return;
            }
            if (status == BluetoothGatt.GATT_SUCCESS) {
                mtu = newMtu;
            }
            if (writeChar != null) {
                return; // already set up
            }
            g.discoverServices();
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattService service = g.getService(Protocol.SERVICE_UUID);
            if (service == null) {
                fail("Watch service 1FF not found");
                return;
            }
            writeChar = service.getCharacteristic(Protocol.WRITE_UUID);
            notifyChar = service.getCharacteristic(Protocol.NOTIFY_UUID);
            if (writeChar == null || notifyChar == null) {
                fail("Watch characteristics FF02/FF03 not found");
                return;
            }
            if (!g.setCharacteristicNotification(notifyChar, true)) {
                fail("Cannot enable notifications");
                return;
            }
            BluetoothGattDescriptor cccd = notifyChar.getDescriptor(Protocol.CCCD_UUID);
            if (cccd == null) {
                fail("No CCCD");
                return;
            }
            boolean ok;
            if (Build.VERSION.SDK_INT >= 33) {
                ok = g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                        == BluetoothStatusCodes.SUCCESS;
            } else {
                cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                ok = g.writeDescriptor(cccd);
            }
            if (!ok) {
                fail("CCCD write failed");
            }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                int myLink = link;
                commandExecutor.execute(() -> authenticate(myLink));
            } else {
                fail("CCCD write status " + status);
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic ch, int status) {
            eventHandler.post(() -> {
                if (isStale(g)) {
                    return;
                }
                WriteOp op;
                synchronized (writeLock) {
                    op = currentWrite;
                    currentWrite = null;
                }
                if (op != null && op.done != null) {
                    op.done.countDown();
                }
                pumpWrites();
            });
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
            handleNotification(ch.getValue());
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch, byte[] value) {
            handleNotification(value);
        }
    };

    // ---------------------------------------------------------------- auth

    private void authenticate(int myLink) {
        byte[] identity = new byte[32];
        byte[] name = Prefs.identity(context).getBytes();
        int n = Math.min(name.length, 28);
        System.arraycopy(name, 0, identity, 0, n);
        String firstError = null;
        // Try login first (the watch may already be bound), then bind.
        int[][] attempts = {{WatchCommands.KEY_LOGIN, WatchCommands.KEY_LOGIN_RESP},
                {WatchCommands.KEY_BIND, WatchCommands.KEY_BIND_RESP}};
        for (int[] attempt : attempts) {
            try {
                byte[] resp = request(WatchCommands.CMD_AUTH, attempt[0], identity,
                        WatchCommands.CMD_AUTH, attempt[1], 10000);
                int status = resp != null && resp.length > 0 ? resp[0] & 0xFF : 0xFF;
                if (status == 0) {
                    BluetoothGatt g = gatt;
                    String shown = connectName == null && g != null ? g.getDevice().getName() : connectName;
                    Prefs.setWatch(context, connectAddress, shown); // only a watch that accepted us
                    setUp();
                    if (link == myLink) {
                        setState(State.READY, "");
                        commandExecutor.execute(this::syncTimeQuietly);
                    }
                    return;
                }
                firstError = "Auth status " + status;
            } catch (Exception e) {
                firstError = e.getMessage();
            }
            if (link != myLink) {
                return; // disconnected meanwhile; that state is already reported
            }
        }
        fail((firstError == null ? "Auth failed" : firstError)
                + ". If the watch is still bound to OnWear, unbind it there or reset the watch.");
    }

    /** What OnWear does between login and "connected" (a/e/c.java, classes i1 and g1). */
    private void setUp() {
        try {
            send(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_SDK_FUNCTION, new byte[]{0, 0, 0, 1});
            if (Prefs.hasProfile(context)) {
                send(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_USER, WatchCommands.userPayload(Prefs.male(context),
                        Prefs.age(context), Prefs.height(context), Prefs.weight(context)));
            }
            refreshInfo();
            Watch.keepRaiseToWakeOn(this);
        } catch (Exception e) {
            Log.w(TAG, "setup after login failed", e); // basic commands still work
        }
    }

    /** Reads capabilities and settings again. Blocking. */
    public void refreshInfo() throws IOException {
        byte[] b = request(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_CONFIG, null,
                WatchCommands.CMD_SYSTEM, WatchCommands.KEY_CONFIG_RESP, 10000);
        WatchInfo parsed = WatchInfo.parse(b);
        if (parsed == null) {
            throw new IOException("Unexpected configuration from the watch");
        }
        info = parsed;
        StringBuilder hex = new StringBuilder();
        for (byte x : b) {
            hex.append(String.format("%02x", x));
        }
        Log.i(TAG, "configuration " + hex);
    }

    private void syncTimeQuietly() {
        try {
            send(WatchCommands.CMD_SYSTEM, WatchCommands.KEY_TIME, WatchCommands.timePayload(System.currentTimeMillis()));
        } catch (Exception e) {
            Log.w(TAG, "time sync failed", e);
        }
    }

    // ------------------------------------------------------------- commands

    /** Sends a command and waits for the watch's transport ACK. Blocking. */
    public void send(int cmd, int key, byte[] data) throws IOException {
        byte[] packet = Protocol.commandPacket(cmd, key, data);
        synchronized (sendLock) {
            int myLink;
            int s;
            synchronized (ackLock) {
                myLink = link;
                s = seq;
            }
            if (writeChar == null) {
                throw new IOException("Not connected");
            }
            try {
                for (int attempt = 1; attempt <= 3; attempt++) {
                    prepareAckWait(s);
                    CountDownLatch written = new CountDownLatch(1);
                    enqueueWrite(Protocol.dataFrame(s, packet), written);
                    boolean writeOk = await(written, 3000);
                    boolean acked = writeOk && awaitAck(myLink, 5000);
                    if (link != myLink) {
                        throw new IOException("Disconnected");
                    }
                    if (acked) {
                        if (ackError) {
                            throw new IOException("Watch rejected command " + cmd + "/" + key);
                        }
                        return;
                    }
                    Log.w(TAG, "retry command " + cmd + "/" + key + " attempt " + attempt);
                }
                throw new IOException("No ACK from watch for " + cmd + "/" + key);
            } finally {
                advanceSeq(myLink);
            }
        }
    }

    /** Sends a command and waits for a response packet with the given cmd/key. Blocking. */
    public byte[] request(int cmd, int key, byte[] data, int respCmd, int respKey, long timeoutMs)
            throws IOException {
        Waiter waiter = new Waiter();
        int id = (respCmd << 8) | respKey;
        synchronized (waiters) {
            waiters.put(id, waiter);
        }
        try {
            send(cmd, key, data);
            if (!await(waiter.latch, timeoutMs)) {
                throw new IOException("Timeout waiting for " + respCmd + "/" + respKey);
            }
            if (waiter.cancelled) {
                throw new IOException("Disconnected");
            }
            return waiter.data;
        } finally {
            synchronized (waiters) {
                waiters.remove(id);
            }
        }
    }

    private static boolean await(CountDownLatch latch, long timeoutMs) {
        try {
            return latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void advanceSeq(int usedLink) {
        synchronized (ackLock) {
            if (link == usedLink) { // a new connection starts again at 1
                seq = (seq + 1) & 0xFFFF;
                if (seq == 0) {
                    seq = 1;
                }
            }
        }
    }

    /** Arms the ACK waiter before the frame is written, so a fast ACK cannot be missed. */
    private void prepareAckWait(int expected) {
        synchronized (ackLock) {
            waitingAck = true;
            waitingSeq = expected;
            ackArrived = false;
            ackError = false;
        }
    }

    private boolean awaitAck(int myLink, long timeoutMs) {
        synchronized (ackLock) {
            long deadline = System.currentTimeMillis() + timeoutMs;
            try {
                while (!ackArrived && link == myLink) {
                    long left = deadline - System.currentTimeMillis();
                    if (left <= 0) {
                        break;
                    }
                    ackLock.wait(left);
                }
                return ackArrived;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } finally {
                waitingAck = false;
            }
        }
    }

    // ---------------------------------------------------------------- writes

    /** Frames longer than one ATT write go out as several plain writes, like RxBle's long write. */
    private void enqueueWrite(byte[] frame, CountDownLatch done) {
        int max = mtu - 3;
        synchronized (writeLock) {
            for (int off = 0; off < frame.length; off += max) {
                boolean last = off + max >= frame.length;
                writeQueue.add(new WriteOp(Arrays.copyOfRange(frame, off, Math.min(frame.length, off + max)),
                        last ? done : null));
            }
        }
        eventHandler.post(this::pumpWrites);
    }

    private void pumpWrites() {
        WriteOp op;
        synchronized (writeLock) {
            if (currentWrite != null) {
                return;
            }
            op = writeQueue.poll();
            if (op == null) {
                return;
            }
            currentWrite = op;
        }
        boolean ok = writeFrame(op.frame);
        if (!ok) {
            Log.w(TAG, "writeCharacteristic failed");
            synchronized (writeLock) {
                if (currentWrite == op) {
                    currentWrite = null;
                }
            }
            if (op.done != null) {
                op.done.countDown();
            }
            eventHandler.post(this::pumpWrites);
        }
    }

    private boolean writeFrame(byte[] frame) {
        BluetoothGattCharacteristic ch = writeChar;
        BluetoothGatt g = gatt;
        if (ch == null || g == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return g.writeCharacteristic(ch, frame, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                    == BluetoothStatusCodes.SUCCESS;
        }
        ch.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        ch.setValue(frame);
        return g.writeCharacteristic(ch);
    }

    // --------------------------------------------------------------- receive

    private void handleNotification(byte[] chunk) {
        if (chunk == null) {
            return;
        }
        eventHandler.post(() -> handleChunk(chunk));
    }

    private void handleChunk(byte[] chunk) {
        if (Protocol.isAck(chunk)) {
            Protocol.Header header = Protocol.header(chunk);
            synchronized (ackLock) {
                if (waitingAck && header.seq == waitingSeq) {
                    ackArrived = true;
                    ackError = header.error;
                    ackLock.notifyAll();
                }
            }
            return;
        }
        eventHandler.removeCallbacks(rxTimeout);
        try {
            byte[] payload = rx.feed(chunk);
            if (payload != null) {
                enqueueWrite(Protocol.ackFrame(false, rx.seq()), null);
                dispatch(payload);
            } else if (rx.busy()) {
                eventHandler.postDelayed(rxTimeout, RX_TIMEOUT_MS);
            }
        } catch (IOException e) {
            Log.w(TAG, "Bad frame from watch: " + e.getMessage());
            enqueueWrite(Protocol.ackFrame(true, rx.seq()), null);
        }
    }

    private void onRxTimeout() {
        if (rx.busy()) {
            Log.w(TAG, "Incomplete frame from watch");
            rx.reset();
            enqueueWrite(Protocol.ackFrame(true, rx.seq()), null);
        }
    }

    private void dispatch(byte[] payload) {
        for (Protocol.Packet packet : Protocol.packets(payload)) {
            int id = (packet.cmd << 8) | packet.key;
            Waiter waiter;
            synchronized (waiters) {
                waiter = waiters.remove(id);
            }
            if (waiter != null) {
                waiter.complete(packet.data);
            }
            dispatchExecutor.execute(() -> {
                for (Listener l : listeners) {
                    try {
                        l.onPacket(packet.cmd, packet.key, packet.data);
                    } catch (RuntimeException e) {
                        Log.w(TAG, "listener failed", e);
                    }
                }
            });
        }
    }

    // ----------------------------------------------------------------- state

    private void setState(State newState, String detail) {
        state = newState;
        Log.i(TAG, "state " + newState + " " + detail);
        postState(newState, detail);
    }

    private void postState(State newState, String detail) {
        mainHandler.post(() -> {
            for (Listener l : listeners) {
                l.onState(newState, detail == null ? "" : detail);
            }
        });
    }
}
