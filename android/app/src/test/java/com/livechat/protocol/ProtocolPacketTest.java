package com.livechat.protocol;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class ProtocolPacketTest {
    @Test
    public void helloPacketRoundTrip() throws Exception {
        ProtocolPacket packet = new ProtocolPacket(
                PacketType.HELLO, "André", "", "", "",
                "avatar4.png", "", "", 0, 0, 1, new byte[0]);

        byte[] encoded = encode(packet);
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(encoded));
        ProtocolPacket decoded = ProtocolPacket.readFrom(input);

        assertEquals(PacketType.HELLO, decoded.getType());
        assertEquals("André", decoded.getSender());
        assertEquals("avatar4.png", decoded.getFileName());
        assertArrayEquals(new byte[0], decoded.getData());
    }

    @Test
    public void textPacketRoundTrip() throws Exception {
        ProtocolPacket packet = ProtocolPacket.text("", "", "Bonjour NEXORA");

        ProtocolPacket decoded = ProtocolPacket.readFrom(
                new DataInputStream(new ByteArrayInputStream(encode(packet))));

        assertEquals(PacketType.TEXT, decoded.getType());
        assertEquals("", decoded.getReceiver());
        assertEquals("Bonjour NEXORA", decoded.getText());
    }

    @Test
    public void mediaFieldsAndBinaryDataRoundTrip() throws Exception {
        byte[] media = "NEXORA DATA".getBytes(StandardCharsets.UTF_8);
        ProtocolPacket packet = new ProtocolPacket(
                PacketType.MEDIA_CHUNK, "Emma", "", "transfer-1", "IMAGE",
                "photo.png", "image/png", "", 1250, 3, 8, media);

        ProtocolPacket decoded = ProtocolPacket.readFrom(
                new DataInputStream(new ByteArrayInputStream(encode(packet))));

        assertEquals(PacketType.MEDIA_CHUNK, decoded.getType());
        assertEquals("transfer-1", decoded.getTransferId());
        assertEquals("IMAGE", decoded.getMediaKind());
        assertEquals("photo.png", decoded.getFileName());
        assertEquals("image/png", decoded.getMimeType());
        assertEquals(1250, decoded.getDurationMillis());
        assertEquals(3, decoded.getChunkIndex());
        assertEquals(8, decoded.getTotalChunks());
        assertArrayEquals(media, decoded.getData());
    }

    @Test
    public void mediaPacketUsesDesktopWireFieldOrderAndTypes() throws Exception {
        byte[] media = new byte[]{0, 1, (byte) 0xFE};
        ProtocolPacket packet = new ProtocolPacket(
                PacketType.MEDIA_CHUNK, "É", "dest", "123e4567-e89b-12d3-a456-426614174000",
                "IMAGE", "été.png", "image/png", "", 123456789L, 2, 4, media);

        ByteArrayOutputStream expectedBytes = new ByteArrayOutputStream();
        DataOutputStream expected = new DataOutputStream(expectedBytes);
        expected.writeInt(ProtocolPacket.MAGIC);
        expected.writeInt(PacketType.MEDIA_CHUNK.ordinal());
        ByteArrayOutputStream payloadBytes = new ByteArrayOutputStream();
        DataOutputStream payload = new DataOutputStream(payloadBytes);
        writeString(payload, "É");
        writeString(payload, "dest");
        writeString(payload, "123e4567-e89b-12d3-a456-426614174000");
        writeString(payload, "IMAGE");
        writeString(payload, "été.png");
        writeString(payload, "image/png");
        writeString(payload, "");
        payload.writeLong(123456789L);
        payload.writeInt(2);
        payload.writeInt(4);
        payload.writeInt(media.length);
        payload.write(media);
        payload.flush();
        byte[] payloadBytesArray = payloadBytes.toByteArray();
        expected.writeInt(payloadBytesArray.length);
        expected.write(payloadBytesArray);
        expected.flush();

        assertArrayEquals(expectedBytes.toByteArray(), encode(packet));
        assertEquals(3, PacketType.MEDIA_CHUNK.ordinal());

        ProtocolPacket decoded = ProtocolPacket.readFrom(
                new DataInputStream(new ByteArrayInputStream(encode(packet))));
        assertEquals("été.png", decoded.getFileName());
        assertEquals("É", decoded.getSender());
    }

    @Test
    public void maximumProtocolChunkRoundTrips() throws Exception {
        byte[] media = new byte[64 * 1024];
        for (int i = 0; i < media.length; i++) media[i] = (byte) i;
        ProtocolPacket packet = new ProtocolPacket(
                PacketType.MEDIA_CHUNK, "sender", "", "transfer", "FILE",
                "large.bin", "application/octet-stream", "", 0, 0, 2, media);

        ProtocolPacket decoded = ProtocolPacket.readFrom(
                new DataInputStream(new ByteArrayInputStream(encode(packet))));

        assertEquals(0, decoded.getChunkIndex());
        assertEquals(2, decoded.getTotalChunks());
        assertArrayEquals(media, decoded.getData());
    }

    private static void writeString(DataOutputStream output, String value) throws Exception {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        output.writeInt(bytes.length);
        output.write(bytes);
    }

    private static byte[] encode(ProtocolPacket packet) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        packet.writeTo(new DataOutputStream(bytes));
        return bytes.toByteArray();
    }
}
