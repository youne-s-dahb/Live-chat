package client.network;

import shared.protocol.PacketType;
import shared.protocol.ProtocolPacket;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;

public class ChatClient {
    private Socket socket;
    private DataOutputStream output;
    private DataInputStream input;

    public synchronized void connect(String host, int port,
                                     String username, String avatarFileName)
            throws IOException {
        socket = new Socket(host, port);
        output = new DataOutputStream(socket.getOutputStream());
        input = new DataInputStream(socket.getInputStream());
        new ProtocolPacket(PacketType.HELLO, username, "", "",
                "", avatarFileName, "", "", 0, 0, 1, new byte[0])
                .writeTo(output);
    }

    public synchronized void sendText(String receiver, String text) throws IOException {
        ensureConnected();
        ProtocolPacket.text("", receiver, text).writeTo(output);
    }

    public synchronized void sendText(String text) throws IOException {
        sendText("", text);
    }

    public synchronized void sendMediaChunk(String transferId, String receiver,
                                            String mediaKind, String fileName,
                                            String mimeType, long durationMillis,
                                            int chunkIndex, int totalChunks,
                                            byte[] data) throws IOException {
        ensureConnected();
        new ProtocolPacket(PacketType.MEDIA_CHUNK, "", receiver, transferId,
                mediaKind, fileName, mimeType, "", durationMillis,
                chunkIndex, totalChunks, data).writeTo(output);
    }

    public ProtocolPacket receivePacket() throws IOException {
        if (input == null) {
            return null;
        }
        return ProtocolPacket.readFrom(input);
    }

    public synchronized void disconnect() throws IOException {
        if (socket == null) {
            return;
        }
        if (!socket.isClosed()) {
            try {
                new ProtocolPacket(PacketType.DISCONNECT, "", "", "", "",
                        "", "", "", 0, 0, 1, new byte[0]).writeTo(output);
            } catch (IOException ignored) {
            }
            socket.close();
        }
    }

    private void ensureConnected() throws IOException {
        if (socket == null || socket.isClosed() || output == null) {
            throw new IOException("Vous n'etes pas connecte au serveur.");
        }
    }

    public boolean isConnected() {
        return socket != null && !socket.isClosed();
    }
}
