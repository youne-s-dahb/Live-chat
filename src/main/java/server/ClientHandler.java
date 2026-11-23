package server;

import shared.protocol.PacketType;
import shared.protocol.ProtocolPacket;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ClientHandler implements Runnable {
    static final class ClientInfo {
        final String username;
        final String avatarFileName;
        final DataOutputStream output;

        ClientInfo(String username, String avatarFileName, DataOutputStream output) {
            this.username = username;
            this.avatarFileName = avatarFileName;
            this.output = output;
        }
    }

    private static final Map<String, ClientInfo> clients = new ConcurrentHashMap<>();

    private final Socket socket;
    private String username;
    private ClientInfo currentClient;

    public ClientHandler(Socket socket) {
        this.socket = socket;
    }

    @Override
    public void run() {
        try (
                DataInputStream input = new DataInputStream(socket.getInputStream());
                DataOutputStream output = new DataOutputStream(socket.getOutputStream())
        ) {
            ProtocolPacket hello = ProtocolPacket.readFrom(input);
            if (hello.getType() != PacketType.HELLO ||
                    hello.getSender().isBlank() ||
                    hello.getFileName().isBlank()) {
                ProtocolPacket.error("Informations utilisateur invalides.").writeTo(output);
                return;
            }

            username = hello.getSender();
            String avatarFileName = hello.getFileName();

            synchronized (clients) {
                if (clients.containsKey(username)) {
                    ProtocolPacket.error("Ce nom d'utilisateur est deja utilise.")
                            .writeTo(output);
                    return;
                }
                currentClient = new ClientInfo(username, avatarFileName, output);
                clients.put(username, currentClient);
            }

            broadcastUserList();

            while (true) {
                ProtocolPacket packet = ProtocolPacket.readFrom(input);
                if (packet.getType() == PacketType.DISCONNECT) {
                    break;
                }
                if (packet.getType() == PacketType.TEXT) {
                    routeText(packet);
                } else if (packet.getType() == PacketType.MEDIA_CHUNK) {
                    routeMedia(packet);
                }
            }
        } catch (IOException e) {
            System.out.println("Connexion interrompue avec " +
                    (username == null ? "utilisateur inconnu" : username));
        } finally {
            if (username != null && currentClient != null) {
                synchronized (clients) {
                    clients.remove(username, currentClient);
                }
                broadcastUserList();
            }
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void routeText(ProtocolPacket packet) throws IOException {
        ProtocolPacket message = ProtocolPacket.text(username, "", packet.getText());
        broadcast(message);
    }

    private void routeMedia(ProtocolPacket packet) throws IOException {
        ProtocolPacket media = new ProtocolPacket(PacketType.MEDIA_CHUNK, username,
                packet.getReceiver(), packet.getTransferId(), packet.getMediaKind(),
                packet.getFileName(), packet.getMimeType(), "", packet.getDurationMillis(),
                packet.getChunkIndex(), packet.getTotalChunks(), packet.getData());

        broadcast(media);
    }

    private void sendToOne(String username, ProtocolPacket packet) {
        ClientInfo client = clients.get(username);
        if (client == null) {
            return;
        }
        synchronized (client.output) {
            try {
                packet.writeTo(client.output);
            } catch (IOException e) {
                clients.remove(username, client);
            }
        }
    }

    private void broadcast(ProtocolPacket packet) {
        for (ClientInfo client : clients.values()) {
            synchronized (client.output) {
                try {
                    packet.writeTo(client.output);
                } catch (IOException e) {
                    clients.remove(client.username, client);
                }
            }
        }
    }

    private void broadcastUserList() {
        StringBuilder users = new StringBuilder();
        for (ClientInfo client : clients.values()) {
            if (!users.isEmpty()) {
                users.append(';');
            }
            users.append(client.username).append('|').append(client.avatarFileName);
        }

        ProtocolPacket packet = new ProtocolPacket(PacketType.USER_LIST, "", "",
                "", "", "", "", users.toString(), 0, 0, 1, new byte[0]);
        broadcast(packet);
    }
}
