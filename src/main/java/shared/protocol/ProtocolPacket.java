package shared.protocol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

public class ProtocolPacket {
    public static final int MAGIC = 0x4E45584F;

    private final PacketType type;
    private final String sender;
    private final String receiver;
    private final String transferId;
    private final String mediaKind;
    private final String fileName;
    private final String mimeType;
    private final String text;
    private final long durationMillis;
    private final int chunkIndex;
    private final int totalChunks;
    private final byte[] data;

    public ProtocolPacket(PacketType type, String sender, String receiver,
                          String transferId, String mediaKind, String fileName,
                          String mimeType, String text, long durationMillis,
                          int chunkIndex, int totalChunks, byte[] data) {
        this.type = type;
        this.sender = value(sender);
        this.receiver = value(receiver);
        this.transferId = value(transferId);
        this.mediaKind = value(mediaKind);
        this.fileName = value(fileName);
        this.mimeType = value(mimeType);
        this.text = value(text);
        this.durationMillis = durationMillis;
        this.chunkIndex = chunkIndex;
        this.totalChunks = totalChunks;
        this.data = data == null ? new byte[0] : data;
    }

    public static ProtocolPacket text(String sender, String receiver, String text) {
        return new ProtocolPacket(PacketType.TEXT, sender, receiver, "", "", "", "", text,
                0, 0, 1, new byte[0]);
    }

    public static ProtocolPacket error(String text) {
        return new ProtocolPacket(PacketType.ERROR, "", "", "", "", "", "", text,
                0, 0, 1, new byte[0]);
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    public PacketType getType() {
        return type;
    }

    public String getSender() {
        return sender;
    }

    public String getReceiver() {
        return receiver;
    }

    public String getTransferId() {
        return transferId;
    }

    public String getMediaKind() {
        return mediaKind;
    }

    public String getFileName() {
        return fileName;
    }

    public String getMimeType() {
        return mimeType;
    }

    public String getText() {
        return text;
    }

    public long getDurationMillis() {
        return durationMillis;
    }

    public int getChunkIndex() {
        return chunkIndex;
    }

    public int getTotalChunks() {
        return totalChunks;
    }

    public byte[] getData() {
        return data;
    }

    public void writeTo(DataOutputStream output) throws IOException {
        output.writeInt(MAGIC);
        output.writeInt(type.ordinal());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream payload = new DataOutputStream(bytes)) {
            writeString(payload, sender);
            writeString(payload, receiver);
            writeString(payload, transferId);
            writeString(payload, mediaKind);
            writeString(payload, fileName);
            writeString(payload, mimeType);
            writeString(payload, text);
            payload.writeLong(durationMillis);
            payload.writeInt(chunkIndex);
            payload.writeInt(totalChunks);
            payload.writeInt(data.length);
            payload.write(data);
        }
        byte[] payload = bytes.toByteArray();
        output.writeInt(payload.length);
        output.write(payload);
        output.flush();
    }

    private static void writeString(DataOutputStream output, String value) throws IOException {
        byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        output.writeInt(bytes.length);
        output.write(bytes);
    }

    private static String readString(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > 128 * 1024 * 1024) {
            throw new IOException("Invalid NEXORA string length");
        }
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    public static ProtocolPacket readFrom(DataInputStream input) throws IOException {
        int magic = input.readInt();
        if (magic != MAGIC) {
            throw new IOException("Invalid NEXORA protocol frame");
        }
        int packetTypeOrdinal = input.readInt();
        if (packetTypeOrdinal < 0 || packetTypeOrdinal >= PacketType.values().length) {
            throw new IOException("Unknown NEXORA packet type");
        }
        PacketType type = PacketType.values()[packetTypeOrdinal];
        int payloadLength = input.readInt();
        if (payloadLength < 0 || payloadLength > 128 * 1024 * 1024) {
            throw new IOException("Invalid NEXORA payload length");
        }
        byte[] payload = new byte[payloadLength];
        input.readFully(payload);
        try (DataInputStream packet = new DataInputStream(new ByteArrayInputStream(payload))) {
            String sender = readString(packet);
            String receiver = readString(packet);
            String transferId = readString(packet);
            String mediaKind = readString(packet);
            String fileName = readString(packet);
            String mimeType = readString(packet);
            String text = readString(packet);
            long durationMillis = packet.readLong();
            int chunkIndex = packet.readInt();
            int totalChunks = packet.readInt();
            int dataLength = packet.readInt();
            if (dataLength < 0 || dataLength > payloadLength) {
                throw new IOException("Invalid media payload length");
            }
            byte[] data = new byte[dataLength];
            packet.readFully(data);
            return new ProtocolPacket(type, sender, receiver, transferId, mediaKind,
                    fileName, mimeType, text, durationMillis, chunkIndex, totalChunks, data);
        }
    }
}
