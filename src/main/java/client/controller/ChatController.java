package client.controller;

import client.network.ChatClient;
import javafx.application.Platform;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.scene.input.MouseEvent;
import javafx.scene.shape.Rectangle;
import shared.protocol.PacketType;
import shared.protocol.ProtocolPacket;
import shared.util.TemporaryFileManager;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import javafx.util.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class ChatController {
    private static final int CHUNK_SIZE = 64 * 1024;
    private static final long MAX_MEDIA_SIZE = 100L * 1024 * 1024;

    @FXML private VBox contactsContainer;
    @FXML private Label usernameLabel;
    @FXML private Label conversationLabel;
    @FXML private ImageView userAvatar;
    @FXML private TextField messageField;
    @FXML private VBox messageContainer;
    @FXML private ScrollPane messageScroll;
    @FXML private Button voiceButton;
    @FXML private HBox mediaActions;
    @FXML private HBox normalInputRow;
    @FXML private HBox recordingOverlay;
    @FXML private HBox recordingWaveform;
    @FXML private Circle recordingIndicator;
    @FXML private Label recordingTimeLabel;
    @FXML private Label cancelHintLabel;

    private ChatClient chatClient;
    private String currentUsername;
    private final Map<String, Image> userAvatars = new HashMap<>();
    private final Map<String, IncomingTransfer> incomingTransfers = new HashMap<>();
    private final Map<String, MediaPlayer> activeAudioPlayers = new HashMap<>();
    private final Map<String, AudioPlayerUi> activeAudioUis = new HashMap<>();
    private final Set<String> renderedTransfers = new HashSet<>();
    private final Set<String> assemblingTransfers = new HashSet<>();
    private final ExecutorService transferExecutor =
            Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable, "nexora-transfer");
                thread.setDaemon(true);
                return thread;
            });

    private volatile TargetDataLine recordingLine;
    private volatile boolean recording;
    private volatile long recordingStart;
    private volatile ByteArrayOutputStream recordingBuffer;
    private volatile boolean voicePressed;
    private volatile boolean cancelVoiceRequested;
    private double voicePressSceneX;
    private Timeline recordingAnimation;

    public void setUserInfo(String username, Image avatar, String avatarFileName) {
        currentUsername = username;
        usernameLabel.setText(username);
        conversationLabel.setText("Groupe NEXORA");
        if (avatar != null) {
            userAvatar.setImage(avatar);
            userAvatars.put(username, avatar);
        }

        chatClient = new ChatClient();
        try {
            chatClient.connect("localhost", 5000, username, avatarFileName);
            startMessageListener();
        } catch (IOException e) {
            displaySystemMessage("Impossible de se connecter au serveur.");
        }
    }

    public boolean chatClientDisconnectable() {
        return chatClient != null;
    }

    public void disconnect() {
        recording = false;
        voicePressed = false;
        if (recordingAnimation != null) {
            recordingAnimation.stop();
        }
        TargetDataLine line = recordingLine;
        if (line != null) {
            line.stop();
            line.close();
        }
        Platform.runLater(() -> {
            for (MediaPlayer player : activeAudioPlayers.values()) {
                player.stop();
                player.dispose();
            }
            activeAudioPlayers.clear();
            activeAudioUis.clear();
        });
        try {
            chatClient.disconnect();
        } catch (IOException ignored) {
        } finally {
            transferExecutor.shutdownNow();
            TemporaryFileManager.getInstance().cleanup();
        }
    }

    private void startMessageListener() {
        Thread listener = new Thread(() -> {
            try {
                ProtocolPacket packet;
                while ((packet = chatClient.receivePacket()) != null) {
                    final ProtocolPacket received = packet;
                    Platform.runLater(() -> handlePacket(received));
                }
            } catch (IOException e) {
                Platform.runLater(() ->
                        displaySystemMessage("Connexion au serveur interrompue."));
            }
        }, "nexora-listener");
        listener.setDaemon(true);
        listener.start();
    }

    private void handlePacket(ProtocolPacket packet) {
        switch (packet.getType()) {
            case USER_LIST -> updateMembers(packet.getText());
            case TEXT -> showTextMessage(packet.getSender(), packet.getText());
            case MEDIA_CHUNK -> receiveMediaChunk(packet);
            case ERROR -> displaySystemMessage(packet.getText());
            default -> { }
        }
    }

    private void updateMembers(String users) {
        contactsContainer.getChildren().clear();
        if (users == null || users.isBlank()) {
            return;
        }

        for (String userData : users.split(";")) {
            final String[] parts = userData.split("\\|", 2);
            if (parts.length != 2) {
                continue;
            }
            final String username = parts[0];
            final String avatarFileName = parts[1];
            final Image avatar = loadAvatar(avatarFileName);
            if (avatar != null) {
                userAvatars.put(username, avatar);
            }

            ImageView avatarView = new ImageView(avatar);
            avatarView.setFitWidth(45);
            avatarView.setFitHeight(45);
            avatarView.setPreserveRatio(false);
            avatarView.setClip(new Circle(22.5, 22.5, 22.5));

            Label nameLabel = new Label(username);
            nameLabel.setStyle("-fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold;");
            Label statusLabel = new Label("En ligne");
            statusLabel.setStyle("-fx-text-fill: #9299ad; -fx-font-size: 11px;");
            VBox info = new VBox(4, nameLabel, statusLabel);
            VBox.setMargin(info, new Insets(0, 0, 0, 8));

            HBox member = new HBox(10);
            member.setAlignment(Pos.CENTER_LEFT);
            member.setPadding(new Insets(10));
            member.setStyle("-fx-background-color: #303744; -fx-background-radius: 10;");
            member.getChildren().addAll(avatarView, info, new Circle(5, Color.LIMEGREEN));
            contactsContainer.getChildren().add(member);
        }
    }

    private Image loadAvatar(String fileName) {
        var url = getClass().getResource("/images/avatars/" + fileName);
        return url == null ? null : new Image(url.toExternalForm());
    }

    @FXML
    private void handleSend() {
        final String text = messageField.getText().trim();
        if (text.isEmpty()) {
            return;
        }
        if (chatClient == null || !chatClient.isConnected()) {
            displaySystemMessage("Vous n'etes pas connecte au serveur.");
            return;
        }
        try {
            chatClient.sendText(text);
            messageField.clear();
        } catch (IOException e) {
            displaySystemMessage("Echec de l'envoi du message.");
        }
    }

    @FXML
    private void handleEmoji() {
        ContextMenu menu = new ContextMenu();
        for (String emoji : new String[]{"😀", "😂", "😍", "👍", "❤️", "😢", "🎉", "🔥"}) {
            final String currentEmoji = emoji;
            MenuItem item = new MenuItem(currentEmoji);
            item.setOnAction(event -> {
                messageField.appendText(currentEmoji);
                messageField.requestFocus();
            });
            menu.getItems().add(item);
        }
        menu.show(messageField, Side.BOTTOM, 0, 0);
    }

    @FXML
    private void handleImage() {
        chooseAndSendMedia("IMAGE", "Image",
                List.of("*.png", "*.jpg", "*.jpeg", "*.gif"));
    }

    @FXML
    private void handleFile() {
        chooseAndSendMedia("FILE", "Fichier", null);
    }

    @FXML
    private void handleAudioFile() {
        chooseAndSendMedia("AUDIO", "Fichier audio",
                List.of("*.mp3", "*.wav"));
    }

    private void chooseAndSendMedia(String kind, String title, List<String> extensions) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        if (extensions != null) {
            chooser.getExtensionFilters().add(
                    new FileChooser.ExtensionFilter(title, extensions));
        }
        File file = chooser.showOpenDialog(messageField.getScene().getWindow());
        if (file != null) {
            sendMediaFile(file.toPath(), kind);
        }
    }

    private void sendMediaFile(Path path, String kind) {
        final Path sourcePath = path;
        final String mediaKind = kind;
        transferExecutor.submit(() -> {
            try {
                long size = Files.size(sourcePath);
                if (size > MAX_MEDIA_SIZE) {
                    Platform.runLater(() ->
                            displaySystemMessage("Le fichier depasse la limite de 100 Mo."));
                    return;
                }
                final String detectedMime = Files.probeContentType(sourcePath);
                final String mime = detectedMime == null
                        ? "application/octet-stream"
                        : detectedMime;
                final String transferId = UUID.randomUUID().toString();
                final int chunks = (int) Math.max(1,
                        Math.ceil(size / (double) CHUNK_SIZE));
                try (BufferedInputStream input = new BufferedInputStream(
                        new FileInputStream(sourcePath.toFile()))) {
                    byte[] buffer = new byte[CHUNK_SIZE];
                    int chunkIndex = 0;
                    int read;
                    if (size == 0) {
                        chatClient.sendMediaChunk(transferId, "", mediaKind,
                                sourcePath.getFileName().toString(), mime, 0,
                                0, chunks, new byte[0]);
                    }
                    while ((read = input.read(buffer)) != -1) {
                        byte[] chunk = Arrays.copyOf(buffer, read);
                        chatClient.sendMediaChunk(transferId, "", mediaKind,
                                sourcePath.getFileName().toString(), mime, 0,
                                chunkIndex, chunks, chunk);
                        chunkIndex++;
                    }
                }
            } catch (IOException e) {
                Platform.runLater(() ->
                        displaySystemMessage("Echec du transfert du fichier."));
            }
        });
    }

    private void receiveMediaChunk(ProtocolPacket packet) {
        final String transferKey = packet.getTransferId();
        if (transferKey != null
                && (renderedTransfers.contains(transferKey)
                || assemblingTransfers.contains(transferKey))) {
            return;
        }
        final IncomingTransfer transfer = incomingTransfers.computeIfAbsent(
                packet.getTransferId(),
                id -> new IncomingTransfer(packet.getMediaKind(), packet.getFileName(),
                        packet.getMimeType(), packet.getDurationMillis(),
                        packet.getTotalChunks(), packet.getSender()));
        transfer.chunks.put(packet.getChunkIndex(), packet.getData());
        if (transfer.chunks.size() != transfer.totalChunks) {
            return;
        }

        incomingTransfers.remove(packet.getTransferId());
        assemblingTransfers.add(transferKey);
        transferExecutor.submit(() -> {
            try {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                for (int i = 0; i < transfer.totalChunks; i++) {
                    byte[] chunk = transfer.chunks.get(i);
                    if (chunk == null) {
                        throw new IOException("Chunk manquant");
                    }
                    output.write(chunk);
                }
                Path tempFile = TemporaryFileManager.getInstance()
                        .createTransferFile(packet.getTransferId(), transfer.fileName);
                Files.write(tempFile, output.toByteArray());
                Platform.runLater(() -> {
                    if (renderedTransfers.add(transferKey)) {
                        displayMedia(transfer.sender, transfer.kind,
                                transfer.fileName, transfer.mimeType,
                                transfer.durationMillis, tempFile);
                    }
                    assemblingTransfers.remove(transferKey);
                });
            } catch (IOException e) {
                assemblingTransfers.remove(transferKey);
                Platform.runLater(() ->
                        displaySystemMessage("Un fichier reçu est incomplet."));
            }
        });
    }

    private void showTextMessage(String sender, String content) {
        final boolean isMine = sender.equals(currentUsername);
        VBox bubble = new VBox(4);
        bubble.setPadding(new Insets(8, 12, 8, 12));
        bubble.setMaxWidth(450);
        bubble.setStyle(isMine
                ? "-fx-background-color: #5265ff; -fx-background-radius: 15 15 3 15;"
                : "-fx-background-color: #303744; -fx-background-radius: 15 15 15 3;");

        Label name = new Label(sender);
        name.setStyle("-fx-text-fill: " + (isMine ? "#ffffff" : "#aab7ff")
                + "; -fx-font-weight: bold;");
        Label message = new Label(content);
        message.setWrapText(true);
        message.setTextFill(Color.WHITE);
        bubble.getChildren().addAll(name, message);
        addMessage(sender, bubble, isMine);
    }

    private void displayMedia(String sender, String kind, String fileName,
                              String mimeType, long durationMillis, Path file) {
        final boolean isMine = sender.equals(currentUsername);
        final boolean isAudio = "VOICE".equals(kind) || "AUDIO".equals(kind);
        VBox card = new VBox(6);
        card.setPadding(new Insets(8));
        card.setMaxWidth(420);
        card.setStyle(isAudio
                ? "-fx-background-color: transparent;"
                : "-fx-background-radius: 12; -fx-background-color: "
                        + (isMine ? "#5265ff" : "#303744") + ";");

        Label name = new Label(sender);
        name.setStyle("-fx-text-fill: #aab7ff; -fx-font-weight: bold;");
        if (isAudio) {
            name.setVisible(false);
            name.setManaged(false);
        }
        card.getChildren().add(name);

        if ("IMAGE".equals(kind)) {
            try {
                Image image = new Image(file.toUri().toString(), 280, 220, true, true);
                ImageView preview = new ImageView(image);
                preview.setFitWidth(280);
                preview.setFitHeight(220);
                preview.setPreserveRatio(true);
                preview.setOnMouseClicked(event -> openImageWindow(image));
                card.getChildren().add(preview);
            } catch (RuntimeException e) {
                card.getChildren().add(new Label("Image non lisible"));
            }
        } else if ("VOICE".equals(kind) || "AUDIO".equals(kind)) {
            card.getChildren().add(createAudioBubble(
                    file, kind, fileName, durationMillis, isMine));
        } else {
            Label title = new Label(fileName);
            title.setTextFill(Color.WHITE);
            Label details = new Label(formatSize(file.toFile().length()));
            details.setTextFill(Color.LIGHTGRAY);
            Button open = new Button("Ouvrir");
            final Path filePath = file;
            open.setOnAction(event -> openFile(filePath));
            card.getChildren().addAll(title, details, open);
        }

        addMessage(sender, card, isMine);
    }

    private void addMessage(String sender, javafx.scene.Node node, boolean isMine) {
        HBox row = new HBox(8);
        row.setAlignment(isMine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);

        if (!isMine) {
            Image avatar = userAvatars.get(sender);
            if (avatar != null) {
                ImageView avatarView = new ImageView(avatar);
                avatarView.setFitWidth(36);
                avatarView.setFitHeight(36);
                avatarView.setPreserveRatio(false);
                avatarView.setClip(new Circle(18, 18, 18));
                row.getChildren().add(avatarView);
            }
            row.getChildren().add(node);
        } else {
            row.getChildren().add(node);
            Image avatar = userAvatars.get(sender);
            if (avatar != null) {
                ImageView avatarView = new ImageView(avatar);
                avatarView.setFitWidth(36);
                avatarView.setFitHeight(36);
                avatarView.setPreserveRatio(false);
                avatarView.setClip(new Circle(18, 18, 18));
                row.getChildren().add(avatarView);
            }
        }

        messageContainer.getChildren().add(row);
        messageScroll.setVvalue(1.0);
    }

    private void displaySystemMessage(String message) {
        Label label = new Label(message);
        label.setStyle("-fx-text-fill: #9299ad; -fx-font-size: 13px;");
        HBox row = new HBox(label);
        row.setAlignment(Pos.CENTER);
        messageContainer.getChildren().add(row);
        messageScroll.setVvalue(1.0);
    }

    private void openImageWindow(Image image) {
        ImageView view = new ImageView(image);
        view.setPreserveRatio(true);
        view.setFitWidth(800);
        view.setFitHeight(600);
        Stage stage = new Stage();
        stage.setTitle("Image");
        stage.setScene(new Scene(new VBox(view)));
        stage.show();
    }

    private void openFile(Path file) {
        transferExecutor.submit(() -> {
            try {
                java.awt.Desktop.getDesktop().open(file.toFile());
            } catch (Exception e) {
                Platform.runLater(() ->
                        displaySystemMessage("Impossible d'ouvrir le fichier."));
            }
        });
    }

    private VBox createAudioBubble(Path file, String kind, String fileName,
                                   long voiceDurationMillis, boolean isMine) {
        VBox bubble = new VBox(8);
        bubble.setMinWidth(300);
        bubble.setMaxWidth(360);
        bubble.setPadding(new Insets(10, 12, 10, 12));
        bubble.getStyleClass().addAll("audio-bubble",
                isMine ? "audio-bubble-mine" : "audio-bubble-theirs");

        Label fileLabel = new Label(fileName);
        fileLabel.setMaxWidth(330);
        fileLabel.getStyleClass().add("audio-file-name");
        bubble.getChildren().add(fileLabel);

        HBox controls = new HBox(10);
        controls.setAlignment(Pos.CENTER_LEFT);

        Button playPause = new Button("▶");
        playPause.setMinSize(46, 46);
        playPause.setPrefSize(46, 46);
        playPause.setMaxSize(46, 46);
        playPause.getStyleClass().addAll("audio-play-button",
                isMine ? "audio-play-mine" : "audio-play-theirs");

        Button stop = new Button("■");
        stop.setMinSize(36, 36);
        stop.setPrefSize(36, 36);
        stop.setMaxSize(36, 36);
        stop.getStyleClass().addAll("audio-stop-button",
                isMine ? "audio-stop-mine" : "audio-stop-theirs");

        HBox waveform = new HBox(3);
        waveform.setAlignment(Pos.BOTTOM_LEFT);
        waveform.setPrefHeight(28);
        waveform.setMinHeight(28);
        waveform.setMaxHeight(28);
        waveform.getStyleClass().add("audio-waveform");
        for (int i = 0; i < 22; i++) {
            int height = 6 + ((i * 7 + fileName.length() * 3) % 19);
            javafx.scene.shape.Rectangle bar =
                    new javafx.scene.shape.Rectangle(3, height);
            bar.setArcWidth(4);
            bar.setArcHeight(4);
            bar.setFill(isMine ? Color.web("#25a85a") : Color.web("#25d366"));
            waveform.getChildren().add(bar);
        }

        VBox middle = new VBox(2);
        middle.setPrefWidth(205);
        Slider progress = new Slider(0, 1, 0);
        progress.setPrefWidth(205);
        progress.getStyleClass().add("audio-progress");

        Label timeLabel = new Label(voiceDefaultTime(voiceDurationMillis));
        timeLabel.getStyleClass().add("audio-time");

        middle.getChildren().addAll(waveform, progress, timeLabel);
        controls.getChildren().addAll(playPause, stop, middle);
        bubble.getChildren().add(controls);

        try {
            Media media = new Media(file.toUri().toString());
            MediaPlayer player = new MediaPlayer(media);
            final String key = file.toString();
            activeAudioPlayers.put(key, player);
            activeAudioUis.put(key, new AudioPlayerUi(player, playPause, progress));

            player.setOnError(() -> {
                Platform.runLater(() ->
                        displaySystemMessage("Fichier audio non pris en charge."));
            });
            player.setOnReady(() -> {
                Duration duration = player.getMedia().getDuration();
                final long millis = duration != Duration.UNKNOWN
                        && duration.greaterThan(Duration.ZERO)
                        ? (long) duration.toMillis()
                        : voiceDurationMillis;
                if (duration != Duration.UNKNOWN
                        && duration.greaterThan(Duration.ZERO)) {
                    progress.setMax(Math.max(0.001, duration.toMillis()));
                }
                Platform.runLater(() ->
                        timeLabel.setText("0:00 / " + formatDuration(millis)));
            });
            player.currentTimeProperty().addListener((observable, oldValue, newValue) ->
                    Platform.runLater(() -> {
                        final double millis = newValue.toMillis();
                        progress.setValue(millis);
                        final double totalMillis = player.getTotalDuration() != Duration.UNKNOWN
                                && player.getTotalDuration().greaterThan(Duration.ZERO)
                                ? player.getTotalDuration().toMillis()
                                : voiceDurationMillis;
                        timeLabel.setText(formatDuration((long) millis)
                                + " / " + formatDuration((long) totalMillis));
                    }));

            progress.valueProperty().addListener((observable, oldValue, newValue) -> {
                if (progress.isPressed()) {
                    player.seek(Duration.millis(newValue.doubleValue()));
                }
            });

            player.setOnEndOfMedia(() -> Platform.runLater(() -> {
                player.stop();
                player.seek(Duration.ZERO);
                playPause.setText("▶");
                progress.setValue(0);
                activeAudioPlayers.remove(key);
                activeAudioUis.remove(key);
            }));

            playPause.setOnAction(event -> {
                MediaPlayer.Status status = player.getStatus();
                if (status == MediaPlayer.Status.PLAYING) {
                    player.pause();
                    playPause.setText("▶");
                } else {
                    stopOtherAudio(player);
                    Duration current = player.getCurrentTime();
                    Duration total = player.getTotalDuration();
                    boolean reachedEnd = total != null
                            && total != Duration.UNKNOWN
                            && total.greaterThan(Duration.ZERO)
                            && current.toMillis() >= total.toMillis() - 50;
                    if (status == MediaPlayer.Status.STOPPED && reachedEnd) {
                        player.seek(Duration.ZERO);
                    }
                    player.play();
                    playPause.setText("⏸");
                }
            });

            stop.setOnAction(event -> stopAudioUi(key));
        } catch (RuntimeException | LinkageError e) {
            playPause.setDisable(true);
            timeLabel.setText("Format audio non pris en charge");
            playPause.setText("!");
        }

        return bubble;
    }

    private String voiceDefaultTime(long durationMillis) {
        return "0:00 / " + formatDuration(durationMillis);
    }

    private void stopOtherAudio(MediaPlayer keepPlayer) {
        for (String otherKey : new HashSet<>(activeAudioUis.keySet())) {
            AudioPlayerUi ui = activeAudioUis.get(otherKey);
            if (ui == null || ui.player == keepPlayer) {
                continue;
            }
            ui.player.stop();
            ui.player.seek(Duration.ZERO);
            ui.playPause.setText("▶");
            ui.progress.setValue(0);
            activeAudioUis.remove(otherKey);
            activeAudioPlayers.remove(otherKey);
        }
    }

    private void stopAudioUi(String key) {
        AudioPlayerUi ui = activeAudioUis.get(key);
        if (ui != null) {
            ui.player.stop();
            ui.player.seek(Duration.ZERO);
            ui.playPause.setText("▶");
            ui.progress.setValue(0);
        }
        MediaPlayer player = activeAudioPlayers.remove(key);
        if (player != null && ui == null) {
            player.stop();
            player.seek(Duration.ZERO);
        }
        activeAudioUis.remove(key);
    }

    @FXML
    private void handleVoicePressed(MouseEvent event) {
        if (recording) {
            return;
        }
        voicePressed = true;
        cancelVoiceRequested = false;
        voicePressSceneX = event.getSceneX();

        mediaActions.setVisible(false);
        mediaActions.setManaged(false);
        normalInputRow.setVisible(false);
        normalInputRow.setManaged(false);
        recordingOverlay.setVisible(true);
        recordingOverlay.setManaged(true);
        cancelHintLabel.setText("← Glisser pour annuler");

        startRecordingAnimation();

        transferExecutor.submit(() -> startVoiceRecorder());
    }

    @FXML
    private void handleVoiceDragged(MouseEvent event) {
        if (!voicePressed) {
            return;
        }
        double distance = event.getSceneX() - voicePressSceneX;
        cancelVoiceRequested = distance < -110;
        Platform.runLater(() -> {
            if (cancelVoiceRequested) {
                cancelHintLabel.setText("Relacher pour annuler");
                recordingOverlay.setStyle(
                        "-fx-background-color: #ffeaea; -fx-background-radius: 18;"
                                + "-fx-padding: 10 14;");
            } else {
                cancelHintLabel.setText("← Glisser pour annuler");
                recordingOverlay.setStyle(
                        "-fx-background-color: #fff5f5; -fx-background-radius: 18;"
                                + "-fx-padding: 10 14;");
            }
        });
    }

    @FXML
    private void handleVoiceReleased(MouseEvent event) {
        if (!voicePressed) {
            return;
        }
        double distance = event.getSceneX() - voicePressSceneX;
        if (distance < -110) {
            cancelVoiceRequested = true;
        }
        voicePressed = false;

        TargetDataLine line = recordingLine;
        if (line != null && line.isOpen()) {
            line.stop();
        }
    }

    private void startVoiceRecorder() {
        try {
            AudioFormat format = new AudioFormat(44100, 16, 1, true, false);
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
            if (!AudioSystem.isLineSupported(info)) {
                Platform.runLater(() -> {
                    resetVoiceControls();
                    displaySystemMessage("Microphone non pris en charge.");
                });
                return;
            }

            TargetDataLine line = (TargetDataLine) AudioSystem.getLine(info);
            line.open(format);
            line.start();
            recordingLine = line;
            recordingBuffer = new ByteArrayOutputStream();
            recording = true;
            recordingStart = System.currentTimeMillis();
            byte[] buffer = new byte[4096];

            while (voicePressed && recording) {
                int count = line.read(buffer, 0, buffer.length);
                if (count > 0) {
                    recordingBuffer.write(buffer, 0, count);
                }
            }

            line.stop();
            line.close();
            recordingLine = null;
            finalizeVoiceRecording(cancelVoiceRequested);
        } catch (LineUnavailableException e) {
            Platform.runLater(() -> {
                resetVoiceControls();
                displaySystemMessage("Impossible d'acceder au microphone.");
            });
        }
    }

    private void finalizeVoiceRecording(boolean cancel) {
        recording = false;
        voicePressed = false;
        long duration = recordingStart == 0
                ? 0
                : System.currentTimeMillis() - recordingStart;

        Platform.runLater(this::resetVoiceControls);
        if (cancel) {
            recordingBuffer = null;
            return;
        }
        ByteArrayOutputStream buffer = recordingBuffer;
        if (buffer == null || buffer.size() < 100) {
            Platform.runLater(() ->
                    displaySystemMessage("Enregistrement trop court."));
            return;
        }
        final long voiceDuration = duration;
        final ByteArrayOutputStream finalBuffer = buffer;
        transferExecutor.submit(() -> sendRecordedVoice(finalBuffer, voiceDuration));
    }

    private void sendRecordedVoice(ByteArrayOutputStream pcmBuffer, long duration) {
        try {
            AudioFormat format = new AudioFormat(44100, 16, 1, true, false);
            byte[] pcm = pcmBuffer.toByteArray();
            final Path temp = TemporaryFileManager.getInstance()
                    .createTransferFile(UUID.randomUUID().toString(), "message-vocal.wav");
            AudioInputStream audio = new AudioInputStream(
                    new java.io.ByteArrayInputStream(pcm),
                    format, pcm.length / format.getFrameSize());
            AudioSystem.write(audio, AudioFileFormat.Type.WAVE, temp.toFile());
            byte[] wav = Files.readAllBytes(temp);
            final String transferId = UUID.randomUUID().toString();
            final int chunks = (int) Math.max(1,
                    Math.ceil(wav.length / (double) CHUNK_SIZE));
            for (int i = 0; i < chunks; i++) {
                int start = i * CHUNK_SIZE;
                int end = Math.min(start + CHUNK_SIZE, wav.length);
                byte[] chunk = Arrays.copyOfRange(wav, start, end);
                chatClient.sendMediaChunk(transferId, "", "VOICE",
                        "message-vocal.wav", "audio/wav", duration,
                        i, chunks, chunk);
            }
        } catch (IOException | IllegalArgumentException e) {
            Platform.runLater(() ->
                    displaySystemMessage("Echec de l'envoi du message vocal."));
        }
    }

    private void resetVoiceControls() {
        if (recordingAnimation != null) {
            recordingAnimation.stop();
        }
        voicePressed = false;
        recordingIndicator.setOpacity(1);
        recordingTimeLabel.setText("0:00");
        recordingOverlay.setVisible(false);
        recordingOverlay.setManaged(false);
        mediaActions.setVisible(true);
        mediaActions.setManaged(true);
        normalInputRow.setVisible(true);
        normalInputRow.setManaged(true);
        voiceButton.setDisable(false);
    }

    private void startRecordingAnimation() {
        recordingWaveform.getChildren().clear();
        for (int i = 0; i < 18; i++) {
            Rectangle bar = new Rectangle(3, 8);
            bar.setArcWidth(3);
            bar.setArcHeight(3);
            bar.setFill(Color.web("#ef4444"));
            recordingWaveform.getChildren().add(bar);
        }

        final long[] elapsedTenths = {0};
        if (recordingAnimation != null) {
            recordingAnimation.stop();
        }
        recordingAnimation = new Timeline(
                new KeyFrame(Duration.millis(100), event -> {
                    elapsedTenths[0]++;
                    long seconds = elapsedTenths[0] / 10;
                    recordingTimeLabel.setText((seconds / 60) + ":"
                            + String.format("%02d", seconds % 60));
                    for (int i = 0; i < recordingWaveform.getChildren().size(); i++) {
                        Rectangle bar =
                                (Rectangle) recordingWaveform.getChildren().get(i);
                        int height = (int) (7 + ((elapsedTenths[0] * 3 + i * 5) % 19));
                        bar.setHeight(height);
                    }
                    double opacity = (elapsedTenths[0] % 10 < 5) ? 1.0 : 0.25;
                    recordingIndicator.setOpacity(opacity);
                }));
        recordingAnimation.setCycleCount(Timeline.INDEFINITE);
        recordingAnimation.play();
    }

    private String formatSize(long size) {
        if (size < 1024) {
            return size + " octets";
        }
        if (size < 1024 * 1024) {
            return (size / 1024) + " Ko";
        }
        return String.format("%.1f Mo", size / (1024.0 * 1024.0));
    }

    private String formatDuration(long millis) {
        long seconds = TimeUnit.MILLISECONDS.toSeconds(millis);
        return (seconds / 60) + ":" + String.format("%02d", seconds % 60);
    }

    private static class AudioPlayerUi {
        final MediaPlayer player;
        final Button playPause;
        final Slider progress;

        AudioPlayerUi(MediaPlayer player, Button playPause, Slider progress) {
            this.player = player;
            this.playPause = playPause;
            this.progress = progress;
        }
    }

    private static class IncomingTransfer {
        final String kind;
        final String fileName;
        final String mimeType;
        final long durationMillis;
        final int totalChunks;
        final String sender;
        final Map<Integer, byte[]> chunks = new HashMap<>();

        IncomingTransfer(String kind, String fileName, String mimeType,
                         long durationMillis, int totalChunks, String sender) {
            this.kind = kind;
            this.fileName = fileName;
            this.mimeType = mimeType;
            this.durationMillis = durationMillis;
            this.totalChunks = totalChunks;
            this.sender = sender;
        }
    }
}
