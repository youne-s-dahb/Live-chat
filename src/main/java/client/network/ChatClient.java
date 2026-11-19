
package client.network;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class ChatClient {

    private Socket socket;
    private PrintWriter output;
    private BufferedReader input;

    // Connexion avec username et avatar
    public void connect(String host, int port,
                        String username, String avatarFileName)
            throws IOException {

        socket = new Socket(host, port);

        output = new PrintWriter(
                socket.getOutputStream(),
                true,
                StandardCharsets.UTF_8
        );

        input = new BufferedReader(
                new InputStreamReader(
                        socket.getInputStream(),
                        StandardCharsets.UTF_8
                )
        );

        // Envoyer username et avatar au serveur
        output.println(username + "|" + avatarFileName);
    }

    // Envoyer un message
    public void sendMessage(String message) {

        if (output != null) {
            output.println(message);
        }
    }

    // Recevoir un message
    public String receiveMessage() throws IOException {

        if (input != null) {
            return input.readLine();
        }

        return null;
    }

    // Fermer la connexion
    public void disconnect() throws IOException {

        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
    }
}
