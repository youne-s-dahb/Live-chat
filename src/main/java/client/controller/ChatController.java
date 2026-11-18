
package client.controller;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
public class ChatController {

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

    // Afficher le username de l'utilisateur connecté
    public void setUserInfo(String username, Image avatar) {

        usernameLabel.setText(username);

        if (avatar != null) {
            userAvatar.setImage(avatar);
        }
    }

    // Envoyer un message dans l'interface
    @FXML
    private void handleSend() {

        String message = messageField.getText().trim();

        if (message.isEmpty()) {
            return;
        }

        Label messageLabel = new Label(message);
        messageLabel.setWrapText(true);
        messageLabel.setMaxWidth(400);

        messageLabel.setStyle(
                "-fx-background-color: #5265ff;" +
                        "-fx-text-fill: white;" +
                        "-fx-padding: 12 16;" +
                        "-fx-background-radius: 15 15 3 15;" +
                        "-fx-font-size: 14px;"
        );

        HBox messageBox = new HBox();
        messageBox.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        messageBox.getChildren().add(messageLabel);

        messageContainer.getChildren().add(messageBox);

        messageField.clear();

        messageScroll.setVvalue(1.0);
    }
}
