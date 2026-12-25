package com.onwear.mini.ble;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * HTSmart wristband2 transport: AB frames with CRC-16/ARC and command TLVs.
 * Reconstructed from OnWear's com.htsmart.wristband2.a.d / a.e classes.
 */
public final class Protocol {

    public static final UUID SERVICE_UUID = UUID.fromString("000001ff-3c17-d293-8e48-14fe2e4da212");
    public static final UUID WRITE_UUID = UUID.fromString("0000ff02-0000-1000-8000-00805f9b34fb");
    public static final UUID NOTIFY_UUID = UUID.fromString("0000ff03-0000-1000-8000-00805f9b34fb");
    public static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    public static final int MAGIC = 0xAB;
    public static final int MTU_REQUEST = 191;

    private static final int[] CRC_TABLE = buildCrcTable();

    private Protocol() {
    }

    private static int[] buildCrcTable() {
        int[] table = new int[256];
        for (int i = 0; i < 256; i++) {
            int c = i;
            for (int j = 0; j < 8; j++) {
                c = (c & 1) != 0 ? (c >>> 1) ^ 0xA001 : c >>> 1;
            }
            table[i] = c;
        }
        return table;
    }

    /** CRC-16/ARC over the payload only, as in com.htsmart.wristband2.a.d.d. */
    public static int crc16(byte[] data) {
        int crc = 0;
        for (byte b : data) {
            crc = (crc >>> 8) ^ CRC_TABLE[(b ^ crc) & 0xFF];
        }
        return crc & 0xFFFF;
    }

    public static byte[] dataFrame(int seq, byte[] payload) {
        int crc = crc16(payload);
        byte[] frame = new byte[8 + payload.length];
        frame[0] = (byte) MAGIC;
        frame[1] = 0;
        frame[2] = (byte) (payload.length >> 8);
        frame[3] = (byte) payload.length;
        frame[4] = (byte) (crc >> 8);
        frame[5] = (byte) crc;
        frame[6] = (byte) (seq >> 8);
        frame[7] = (byte) seq;
        System.arraycopy(payload, 0, frame, 8, payload.length);
        return frame;
    }

    public static byte[] ackFrame(boolean error, int seq) {
        return new byte[]{(byte) MAGIC, (byte) (error ? 0x30 : 0x10), 0, 0, 0, 0, (byte) (seq >> 8), (byte) seq};
    }

    /** Command packet: cmdId | version<<4 | key | lenHi lenLo | data. */
    public static byte[] commandPacket(int cmd, int key, byte[] data) {
        int n = data == null ? 0 : data.length;
        byte[] packet = new byte[n + 5];
        packet[0] = (byte) cmd;
        packet[1] = 0;
        packet[2] = (byte) key;
        packet[3] = (byte) ((n >> 8) & 1);
        packet[4] = (byte) n;
        if (n > 0) {
            System.arraycopy(data, 0, packet, 5, n);
        }
        return packet;
    }

    public static final class Header {
        public final boolean ack;
        public final boolean error;
        public final int length;
        public final int crc;
        public final int seq;

        Header(boolean ack, boolean error, int length, int crc, int seq) {
            this.ack = ack;
            this.error = error;
            this.length = length;
            this.crc = crc;
            this.seq = seq;
        }
    }

    /** Parses the 8-byte header; returns null if this is not an AB frame. Payload may be partial. */
    public static Header header(byte[] raw) {
        if (raw == null || raw.length < 8 || (raw[0] & 0xFF) != MAGIC) {
            return null;
        }
        boolean ack = (raw[1] & 0x10) != 0;
        boolean error = (raw[1] & 0x20) != 0;
        int length = ((raw[2] & 0xFF) << 8) | (raw[3] & 0xFF);
        int crc = ((raw[4] & 0xFF) << 8) | (raw[5] & 0xFF);
        int seq = ((raw[6] & 0xFF) << 8) | (raw[7] & 0xFF);
        return new Header(ack, error, length, crc, seq);
    }

    /** True for a standalone 8-byte ACK/NACK frame, which may arrive in the middle of a data frame. */
    public static boolean isAck(byte[] raw) {
        Header h = header(raw);
        return h != null && h.ack && raw.length == 8 && h.length == 0 && h.crc == 0;
    }

    /** Big endian 32 bit value, as BytesUtil.bytes2Int(..., true). */
    public static int be32(byte[] b) {
        return ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
    }

    /**
     * Rebuilds data frames that span several notifications. Only the first chunk carries the
     * AB header; the rest are raw payload bytes (com.htsmart.wristband2.a.d.d). Not thread safe.
     */
    public static final class Reassembler {
        private static final int MAX_PAYLOAD = 504;

        private byte[] payload; // null while idle
        private int received;
        private int crc;
        private int seq;

        public boolean busy() {
            return payload != null;
        }

        /** Sequence number of the current or last frame, to be echoed in the ACK. */
        public int seq() {
            return seq;
        }

        public void reset() {
            payload = null;
        }

        /** Returns the payload once complete, null if there is nothing to deliver yet; throws if damaged. */
        public byte[] feed(byte[] chunk) throws IOException {
            int off = 0;
            if (payload == null) {
                Header h = header(chunk);
                if (h == null || h.ack) {
                    return null;
                }
                seq = h.seq;
                crc = h.crc;
                if (h.length > MAX_PAYLOAD) {
                    throw new IOException("Frame too long: " + h.length);
                }
                payload = new byte[h.length];
                received = 0;
                off = 8;
            }
            int n = chunk.length - off;
            if (received + n > payload.length) {
                payload = null;
                throw new IOException("Frame overflow");
            }
            System.arraycopy(chunk, off, payload, received, n);
            received += n;
            if (received < payload.length) {
                return null;
            }
            byte[] done = payload;
            payload = null;
            if (crc16(done) != crc) {
                throw new IOException("CRC mismatch");
            }
            return done;
        }
    }

    public static final class Packet {
        public final int cmd;
        public final int version;
        public final int key;
        public final byte[] data;

        Packet(int cmd, int version, int key, byte[] data) {
            this.cmd = cmd;
            this.version = version;
            this.key = key;
            this.data = data;
        }
    }

    /** Splits a command payload into its TLV packets. */
    public static List<Packet> packets(byte[] payload) {
        List<Packet> out = new ArrayList<>();
        if (payload == null || payload.length < 2) {
            return out;
        }
        int cmd = payload[0] & 0xFF;
        int version = (payload[1] >> 4) & 0xF;
        int off = 2;
        while (off + 3 <= payload.length) {
            int key = payload[off] & 0xFF;
            int len = (((payload[off + 1] & 1) << 8) | (payload[off + 2] & 0xFF));
            if (off + 3 + len > payload.length) {
                break;
            }
            byte[] data = Arrays.copyOfRange(payload, off + 3, off + 3 + len);
            out.add(new Packet(cmd, version, key, data));
            off += 3 + len;
        }
        return out;
    }
}
