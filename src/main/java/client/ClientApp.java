package client;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class ClientApp extends Application {

    @Override
    public void start(Stage stage) throws Exception {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/views/Acceuil.fxml"));
        Scene scene = new Scene(loader.load(), 500, 650);
        scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());

        stage.setTitle("Live Chat");
        stage.setScene(scene);
        stage.setOnCloseRequest(event -> {
            shared.util.TemporaryFileManager.getInstance().cleanup();
        });
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}