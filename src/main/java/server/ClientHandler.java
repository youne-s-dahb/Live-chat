
package server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ClientHandler implements Runnable {

    // Informations de chaque utilisateur connecté
    private static class ClientInfo {

        String username;
        String avatarFileName;
        PrintWriter output;

        ClientInfo(String username, String avatarFileName, PrintWriter output) {
            this.username = username;
            this.avatarFileName = avatarFileName;
            this.output = output;
        }
    }

    private static final Map<String, ClientInfo> clients =
            new ConcurrentHashMap<>();

    private final Socket socket;

    private String username;
    private ClientInfo currentClient;

    public ClientHandler(Socket socket) {
        this.socket = socket;
    }

    @Override
    public void run() {

        try (
                BufferedReader input = new BufferedReader(
                        new InputStreamReader(
                                socket.getInputStream(),
                                StandardCharsets.UTF_8
                        )
                );

                PrintWriter writer = new PrintWriter(
                        socket.getOutputStream(),
                        true,
                        StandardCharsets.UTF_8
                )
        ) {

            // Recevoir username et avatar
            String userInfo = input.readLine();

            if (userInfo == null) {
                return;
            }

            String[] userData = userInfo.split("\\|", 2);

            if (userData.length != 2 ||
                    userData[0].isBlank() ||
                    userData[1].isBlank()) {
                return;
            }

            username = userData[0];
            String avatarFileName = userData[1];

            // Créer les informations du client
            currentClient = new ClientInfo(
                    username,
                    avatarFileName,
                    writer
            );

            clients.put(username, currentClient);

            System.out.println(username + " est connecté.");

            // Actualiser les contacts chez tous les clients
            broadcastUsers();

            String message;

            // Recevoir les messages
            while ((message = input.readLine()) != null) {

                System.out.println(username + " : " + message);

                broadcast("MESSAGE|" + username + "|" + message);
            }

        } catch (IOException e) {

            System.out.println("Connexion interrompue avec " + username);

        } finally {

            if (username != null && currentClient != null) {

                clients.remove(username, currentClient);

                System.out.println(username + " est déconnecté.");

                broadcastUsers();
            }

            try {
                socket.close();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    // Envoyer un message à tous les utilisateurs
    private void broadcast(String message) {

        for (ClientInfo client : clients.values()) {
            client.output.println(message);
        }
    }

    // Envoyer la liste des utilisateurs avec leurs avatars
    private void broadcastUsers() {

        StringBuilder users = new StringBuilder("USERS|");

        for (ClientInfo client : clients.values()) {

            if (users.length() > 6) {
                users.append(";");
            }

            users.append(client.username)
                    .append("|")
                    .append(client.avatarFileName);
        }

        broadcast(users.toString());
    }
}
