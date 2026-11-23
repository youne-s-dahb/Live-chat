
package server;

import shared.util.TemporaryFileManager;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

public class ChatServer {

    private static final int PORT = 5000;

    public void start() {
        Runtime.getRuntime().addShutdownHook(new Thread(() ->
                TemporaryFileManager.getInstance().cleanup()));

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {

            System.out.println("Serveur demarre sur le port " + PORT);

            while (true) {

                Socket clientSocket = serverSocket.accept();

                System.out.println("Nouveau client connecte : " + clientSocket.getInetAddress());

                ClientHandler clientHandler = new ClientHandler(clientSocket);

                Thread thread = new Thread(clientHandler);

                thread.start();
            }

        } catch (IOException e) {
            System.out.println("Erreur serveur : " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        new ChatServer().start();
    }
}
