package client.controller;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.TilePane;
import javafx.scene.shape.Circle;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import java.io.IOException;

import java.net.URL;

public class AvatarSelectController {

    @FXML private TextField usernameField;
    @FXML private ImageView previewAvatar;
    @FXML private TilePane avatarPane;
    @FXML private Label errorLabel;
    @FXML private Button continueBtn;

    private static final int AVATAR_COUNT = 11;
    private String selectedAvatar = "avatar1";

    @FXML
    public void initialize() {
        for (int i = 1; i <= AVATAR_COUNT; i++) {
            String name = "avatar" + i;
            String path = "/images/avatars/" + name + ".png";
            URL url = getClass().getResource(path);

            if (url == null) {
                continue;
            }

            Image image = new Image(url.toExternalForm(), 64, 64, true, true);
            ImageView iv = new ImageView(image);


            iv.setFitWidth(64);
            iv.setFitHeight(64);
            iv.setPreserveRatio(true);

            StackPane item = new StackPane(iv);
            item.setPrefSize(72, 72);
            item.setMinSize(72, 72);
            item.setMaxSize(72, 72);
            item.getStyleClass().add("avatar-item");
            item.setOnMouseClicked(e -> selectAvatar(item, name, image));

            avatarPane.getChildren().add(item);
            if ("avatar1".equals(name)) {
                item.getStyleClass().add("selected");
                previewAvatar.setImage(image);
            }
        }
        System.out.println("Avatars charges: " + avatarPane.getChildren().size());
    }

    private void selectAvatar(StackPane clicked, String name, Image image) {
        avatarPane.getChildren().forEach(n -> n.getStyleClass().remove("selected"));
        clicked.getStyleClass().add("selected");
        selectedAvatar = name;
        previewAvatar.setImage(image);
        errorLabel.setText("");
    }

    @FXML
    private void handleContinue() {

        String username = usernameField.getText().trim();

        if (username.isEmpty()) {
            errorLabel.setText("Veuillez saisir votre username !");
            return;
        }

        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/views/Chat.fxml")
            );

            Parent root = loader.load();

            // Envoyer username vers ChatController
            ChatController controller = loader.getController();

            controller.setUserInfo(
                    username,
                    previewAvatar.getImage(),
                    selectedAvatar + ".png"
            );

            // Changer l'interface dans la fenêtre actuelle
            Stage stage = (Stage) continueBtn.getScene().getWindow();

            Scene scene = new Scene(root);
            scene.getStylesheets().add(
                    getClass().getResource("/css/style.css").toExternalForm());

            stage.setScene(scene);
            stage.setTitle("Live Chat - " + username);

            // Ouvrir la fenêtre en mode maximisé
            stage.setMaximized(true);
            stage.setOnCloseRequest(event -> {
                if (controller.chatClientDisconnectable()) {
                    controller.disconnect();
                }
                shared.util.TemporaryFileManager.getInstance().cleanup();
            });
            stage.show();

        } catch (IOException e) {
            e.printStackTrace();
            errorLabel.setText("Erreur lors de l'ouverture du Chat !");
        }
    }
}