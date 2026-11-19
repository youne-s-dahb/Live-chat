
package server;

public class ServerManager {

    private ChatServer chatServer;
    private Thread serverThread;

    // Demarrer le serveur
    public void startServer() {

        if (serverThread != null && serverThread.isAlive()) {
            System.out.println("Le serveur est deja demarre.");
            return;
        }

        chatServer = new ChatServer();

        serverThread = new Thread(() -> chatServer.start());

        serverThread.start();
    }

    // Verifier si le serveur est actif
    public boolean isRunning() {
        return serverThread != null && serverThread.isAlive();
    }
}
