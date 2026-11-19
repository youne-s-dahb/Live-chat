
package client.controller;

import client.network.ChatClient;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.shape.Circle;
import javafx.geometry.Insets;
import java.io.IOException;

public class ChatController {

    @FXML
    private VBox contactsContainer;

    @FXML
    private Label usernameLabel;

    @FXML
    private ImageView userAvatar;

    @FXML
    private TextField messageField;

    @FXML
    private VBox messageContainer;

    @FXML
    private ScrollPane messageScroll;

    private ChatClient chatClient;

    // Informations utilisateur + connexion au serveur
    public void setUserInfo(String username, Image avatar,String avatarFileName) {

        usernameLabel.setText(username);

        if (avatar != null) {
            userAvatar.setImage(avatar);
        }

        chatClient = new ChatClient();

        try {
            chatClient.connect("localhost", 5000, username,avatarFileName);

            System.out.println("Connecte au serveur !");

            startMessageListener();

        } catch (IOException e) {

            System.out.println("Erreur de connexion : " + e.getMessage());

            displayMessage("Impossible de se connecter au serveur.", false);
        }
    }

    // Ecouter les messages recus
    private void startMessageListener() {

        Thread listenerThread = new Thread(() -> {

            try {

                String message;

                while ((message = chatClient.receiveMessage()) != null) {

                    String receivedMessage = message;

                    Platform.runLater(() -> {

                        // Identifier le type de message
                        if (receivedMessage.startsWith("USERS|")) {

                            String users = receivedMessage.substring(6);

                            updateContacts(users);

                        } else if (receivedMessage.startsWith("MESSAGE|")) {

                            String[] parts = receivedMessage.split("\\|", 3);

                            if (parts.length == 3) {

                                String sender = parts[1];
                                String content = parts[2];

                                boolean isMine = sender.equals(usernameLabel.getText());

                                displayMessage(sender + " : " + content, isMine);
                            }
                        }
                    });
                }

            } catch (IOException e) {

                Platform.runLater(() ->
                        displayMessage("Connexion au serveur interrompue.", false)
                );
            }

        });

        listenerThread.setDaemon(true);
        listenerThread.start();
    }

    // Actualiser la liste des utilisateurs connectes

    private void updateContacts(String users) {

        contactsContainer.getChildren().clear();

        if (users.isBlank()) {
            return;
        }

        String[] userList = users.split(";");

        for (String userData : userList) {

            String[] parts = userData.split("\\|", 2);

            if (parts.length != 2) {
                continue;
            }

            String username = parts[0];
            String avatarFileName = parts[1];

            // Ne pas afficher son propre compte
            if (username.equals(usernameLabel.getText())) {
                continue;
            }

            // Charger l'avatar depuis resources
            Image avatar = null;

            var avatarUrl = getClass().getResource(
                    "/images/avatars/" + avatarFileName
            );

            if (avatarUrl != null) {
                avatar = new Image(avatarUrl.toExternalForm());
            }

            // ImageView
            ImageView avatarView = new ImageView(avatar);

            avatarView.setFitWidth(45);
            avatarView.setFitHeight(45);
            avatarView.setPreserveRatio(false);

            // Arrondir l'avatar
            Circle clip = new Circle(22.5, 22.5, 22.5);
            avatarView.setClip(clip);

            // Nom utilisateur
            Label nameLabel = new Label(username);

            nameLabel.setStyle(
                    "-fx-text-fill: white;" +
                            "-fx-font-size: 14px;" +
                            "-fx-font-weight: bold;"
            );

            // Point vert Online
            Circle onlinePoint = new Circle(5);

            onlinePoint.setFill(
                    javafx.scene.paint.Color.LIMEGREEN
            );

            Label statusLabel = new Label("En ligne");

            statusLabel.setStyle(
                    "-fx-text-fill: #9299ad;" +
                            "-fx-font-size: 11px;"
            );

            VBox userInfo = new VBox(4, nameLabel, statusLabel);

            VBox.setMargin(userInfo, new Insets(0, 0, 0, 8));

            HBox contact = new HBox(10);

            contact.setAlignment(Pos.CENTER_LEFT);
            contact.setPadding(new Insets(10));

            contact.getChildren().addAll(
                    avatarView,
                    userInfo,
                    onlinePoint
            );

            contact.setStyle(
                    "-fx-background-color: #303744;" +
                            "-fx-background-radius: 10;"
            );

            contactsContainer.getChildren().add(contact);
        }
    }


    // Envoyer un message
    @FXML
    private void handleSend() {

        String message = messageField.getText().trim();

        if (message.isEmpty()) {
            return;
        }

        if (chatClient == null) {
            displayMessage("Vous n'etes pas connecte au serveur.", false);
            return;
        }

        chatClient.sendMessage(message);

        messageField.clear();
    }

    // Afficher un message dans l'interface
    private void displayMessage(String message, boolean isMine) {

        Label messageLabel = new Label(message);

        messageLabel.setWrapText(true);
        messageLabel.setMaxWidth(400);

        if (isMine) {

            messageLabel.setStyle(
                    "-fx-background-color: #5265ff;" +
                            "-fx-text-fill: white;" +
                            "-fx-padding: 12 16;" +
                            "-fx-background-radius: 15 15 3 15;" +
                            "-fx-font-size: 14px;"
            );

        } else {

            messageLabel.setStyle(
                    "-fx-background-color: #303744;" +
                            "-fx-text-fill: white;" +
                            "-fx-padding: 12 16;" +
                            "-fx-background-radius: 15 15 15 3;" +
                            "-fx-font-size: 14px;"
            );
        }

        HBox messageBox = new HBox();

        messageBox.setAlignment(
                isMine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT
        );

        messageBox.getChildren().add(messageLabel);

        messageContainer.getChildren().add(messageBox);

        messageScroll.setVvalue(1.0);
    }
}
