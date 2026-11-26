package com.livechat.network;

import android.os.Handler;
import android.os.Looper;

import com.livechat.protocol.PacketType;
import com.livechat.protocol.ProtocolPacket;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TcpChatClient {
    public interface Listener {
        void onPacket(ProtocolPacket packet);
        void onConnectionChanged(boolean connected);
        void onError(String message);
    }

    private final Object outputLock = new Object();
    private final ExecutorService writerExecutor =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "nexora-android-writer");
                thread.setDaemon(true);
                return thread;
            });
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile Socket socket;
    private volatile DataOutputStream output;
    private volatile DataInputStream input;
    private volatile Listener listener;
    private volatile String lastUserList;
    private volatile boolean intentionallyClosed;

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public String getLastUserList() {
        return lastUserList;
    }

    public void connect(String host, int port, String username, String avatarFileName) {
        intentionallyClosed = false;
        writerExecutor.execute(() -> {
            try {
                Socket newSocket = new Socket();
                newSocket.connect(new InetSocketAddress(host, port), 8000);
                DataOutputStream newOutput = new DataOutputStream(newSocket.getOutputStream());
                DataInputStream newInput = new DataInputStream(newSocket.getInputStream());
                socket = newSocket;
                output = newOutput;
                input = newInput;

                new ProtocolPacket(PacketType.HELLO, username, "", "",
                        "", avatarFileName, "", "", 0, 0, 1, new byte[0])
                        .writeTo(newOutput);
                postConnectionChanged(true);
                startReceiveLoop();
            } catch (IOException exception) {
                closeAfterFailure();
                postError("Impossible de se connecter au serveur.");
            }
        });
    }

    private void startReceiveLoop() {
        Thread receiveThread = new Thread(() -> {
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    DataInputStream currentInput = input;
                    if (currentInput == null) return;
                    ProtocolPacket packet = ProtocolPacket.readFrom(currentInput);
                    if (packet.getType() == PacketType.USER_LIST) {
                        lastUserList = packet.getText();
                    }
                    postPacket(packet);
                }
            } catch (IOException exception) {
                if (!intentionallyClosed) {
                    postConnectionChanged(false);
                    postError("Connexion au serveur interrompue.");
                }
            } finally {
                if (!intentionallyClosed) {
                    closeStreams();
                }
            }
        }, "nexora-android-receiver");
        receiveThread.setDaemon(true);
        receiveThread.start();
    }

    public void sendText(String text) {
        writerExecutor.execute(() -> {
            try {
                ensureConnected();
                synchronized (outputLock) {
                    ProtocolPacket.text("", "", text).writeTo(output);
                }
            } catch (IOException exception) {
                postError("Echec de l'envoi du message.");
            }
        });
    }

    public void sendMediaChunk(String transferId, String mediaKind, String fileName,
                               String mimeType, long durationMillis, int chunkIndex,
                               int totalChunks, byte[] data) throws IOException {
        ensureConnected();
        synchronized (outputLock) {
            ensureConnected();
            new ProtocolPacket(PacketType.MEDIA_CHUNK, "", "", transferId, mediaKind,
                    fileName, mimeType, "", durationMillis, chunkIndex, totalChunks,
                    data).writeTo(output);
        }
    }

    public void disconnect() {
        if (intentionallyClosed) return;
        intentionallyClosed = true;
        writerExecutor.execute(() -> {
            synchronized (outputLock) {
                Socket currentSocket = socket;
                if (currentSocket != null && !currentSocket.isClosed()) {
                    try {
                        new ProtocolPacket(PacketType.DISCONNECT, "", "", "", "",
                                "", "", "", 0, 0, 1, new byte[0]).writeTo(output);
                    } catch (IOException ignored) {
                    }
                }
            }
            closeStreams();
            postConnectionChanged(false);
        });
    }

    public boolean isConnected() {
        Socket currentSocket = socket;
        return currentSocket != null && !currentSocket.isClosed();
    }

    private void ensureConnected() throws IOException {
        Socket currentSocket = socket;
        if (currentSocket == null || currentSocket.isClosed() || output == null) {
            throw new IOException("Vous n'etes pas connecte au serveur.");
        }
    }

    private void closeAfterFailure() {
        intentionallyClosed = true;
        closeStreams();
        postConnectionChanged(false);
    }

    private void closeStreams() {
        Socket currentSocket = socket;
        socket = null;
        output = null;
        input = null;
        if (currentSocket != null) {
            try {
                currentSocket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void postPacket(ProtocolPacket packet) {
        mainHandler.post(() -> {
            Listener currentListener = listener;
            if (currentListener != null) currentListener.onPacket(packet);
        });
    }

    private void postConnectionChanged(boolean connected) {
        mainHandler.post(() -> {
            Listener currentListener = listener;
            if (currentListener != null) currentListener.onConnectionChanged(connected);
        });
    }

    private void postError(String message) {
        mainHandler.post(() -> {
            Listener currentListener = listener;
            if (currentListener != null) currentListener.onError(message);
        });
    }
}
