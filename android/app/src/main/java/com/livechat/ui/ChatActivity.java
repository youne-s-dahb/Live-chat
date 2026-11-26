package com.livechat.ui;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.livechat.R;
import com.livechat.model.ChatMessage;
import com.livechat.model.Member;
import com.livechat.network.ChatConnectionManager;
import com.livechat.network.MediaTransferManager;
import com.livechat.network.TcpChatClient;
import com.livechat.protocol.PacketType;
import com.livechat.protocol.ProtocolPacket;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public class ChatActivity extends AppCompatActivity {
    private static final int REQUEST_FILE = 1001;
    private static final int REQUEST_MICROPHONE = 1002;
    private static final int SAMPLE_RATE = 44100;
    private static final long MAX_VOICE_PCM_SIZE = 100L * 1024 * 1024 - 44;
    private final List<ChatMessage> messages = new ArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean recording = new AtomicBoolean(false);
    private MessageAdapter messageAdapter;
    private String username = "Utilisateur";
    private int avatarResId = R.drawable.avatar1;
    private RecyclerView membersList;
    private RecyclerView messagesList;
    private TcpChatClient networkClient;
    private MediaTransferManager mediaTransferManager;
    private String pendingMediaKind;
    private AudioRecord activeRecorder;
    private volatile boolean cancelRecording;
    private long recordingStartTime;
    private final Runnable recordingClock = new Runnable() {
        @Override
        public void run() {
            if (!recording.get()) return;
            long seconds = (SystemClock.elapsedRealtime() - recordingStartTime) / 1000;
            TextView duration = findViewById(R.id.recordingDuration);
            duration.setText(formatDuration(seconds * 1000));
            mainHandler.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        username = getIntent().getStringExtra(WelcomeActivity.EXTRA_USERNAME);
        if (savedInstanceState != null) username = savedInstanceState.getString("username", username);
        if (username == null || username.isEmpty()) username = "Utilisateur";
        avatarResId = getIntent().getIntExtra(WelcomeActivity.EXTRA_AVATAR, R.drawable.avatar1);
        if (savedInstanceState != null) {
            avatarResId = savedInstanceState.getInt("avatar", avatarResId);
        }

        TextView usernameLabel = findViewById(R.id.usernameLabel);
        usernameLabel.setText(username);

        ImageView groupAvatar = findViewById(R.id.groupAvatar);
        groupAvatar.setImageResource(avatarResId);
        groupAvatar.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View view, android.graphics.Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        groupAvatar.setClipToOutline(true);

        membersList = findViewById(R.id.membersList);
        membersList.setLayoutManager(new LinearLayoutManager(
                this, LinearLayoutManager.HORIZONTAL, false));
        membersList.setAdapter(new MemberAdapter(new ArrayList<>()));

        restoreMessages(savedInstanceState);

        messagesList = findViewById(R.id.messagesList);
        messagesList.setLayoutManager(new LinearLayoutManager(this));
        messageAdapter = new MessageAdapter(messages, new MessageAdapter.Listener() {
            @Override
            public void onOpenImage(File image) {
                Intent intent = new Intent(ChatActivity.this, MediaViewerActivity.class);
                intent.putExtra(MediaViewerActivity.EXTRA_IMAGE_PATH, image.getAbsolutePath());
                startActivity(intent);
            }

            @Override
            public void onOpenFile(File file, String mimeType) {
                openFile(file, mimeType);
            }

            @Override
            public void onPlaybackError(String message) {
                Toast.makeText(ChatActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
        messagesList.setAdapter(messageAdapter);
        if (!messages.isEmpty()) messagesList.scrollToPosition(messages.size() - 1);

        EditText messageField = findViewById(R.id.messageField);
        Button sendButton = findViewById(R.id.sendButton);
        sendButton.setOnClickListener(v -> sendMessage(messageField));
        messageField.setOnEditorActionListener((textView, actionId, event) ->
                (actionId == EditorInfo.IME_ACTION_SEND
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER))
                        && sendMessage(messageField));
        if (savedInstanceState != null) {
            messageField.setText(savedInstanceState.getString("draft", ""));
        }

        findViewById(R.id.emojiButton).setOnClickListener(v ->
                messageField.setText(messageField.getText().append("\uD83D\uDE0A")));
        findViewById(R.id.imageButton).setOnClickListener(v -> chooseAttachment("image/*", "IMAGE"));
        findViewById(R.id.fileButton).setOnClickListener(v -> chooseAttachment("*/*", "FILE"));
        findViewById(R.id.audioButton).setOnClickListener(v -> chooseAttachment("audio/*", "AUDIO"));
        findViewById(R.id.voiceButton).setOnClickListener(v -> requestRecordingPermission());
        findViewById(R.id.stopRecordingButton).setOnClickListener(v -> stopRecording(false));
        findViewById(R.id.cancelRecordingButton).setOnClickListener(v -> stopRecording(true));

        networkClient = ChatConnectionManager.getInstance().getClient();
        mediaTransferManager = ChatConnectionManager.getInstance()
                .getMediaTransferManager(getApplicationContext());
        mediaTransferManager.setCurrentUsername(username);
        mediaTransferManager.setListener(new MediaTransferManager.Listener() {
            @Override
            public void onMessage(ChatMessage message, boolean insert) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    upsertMediaMessage(message, insert);
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(ChatActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
        for (ChatMessage mediaMessage : mediaTransferManager.getMessages()) {
            upsertMediaMessage(mediaMessage, true);
        }

        networkClient.setListener(new TcpChatClient.Listener() {
            @Override
            public void onPacket(ProtocolPacket packet) {
                if (packet.getType() == PacketType.USER_LIST) {
                    updateMembers(packet.getText());
                } else if (packet.getType() == PacketType.TEXT) {
                    receiveText(packet);
                } else if (packet.getType() == PacketType.MEDIA_CHUNK) {
                    mediaTransferManager.handleIncoming(packet);
                } else if (packet.getType() == PacketType.ERROR) {
                    Toast.makeText(ChatActivity.this, packet.getText(), Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onConnectionChanged(boolean connected) {
                TextView status = findViewById(R.id.connectionStatus);
                status.setText(connected ? "Connecté" : "Déconnecté");
                status.setTextColor(getColor(connected ? R.color.green : R.color.error));
                if (!connected) mediaTransferManager.handleDisconnect();
            }

            @Override
            public void onError(String message) {
                Toast.makeText(ChatActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });

        String latestUserList = networkClient.getLastUserList();
        if (latestUserList != null) updateMembers(latestUserList);
    }

    private void restoreMessages(Bundle state) {
        if (state != null && state.containsKey("message_text")) {
            ArrayList<String> texts = state.getStringArrayList("message_text");
            ArrayList<String> senders = state.getStringArrayList("message_sender");
            ArrayList<String> kinds = state.getStringArrayList("message_kind");
            ArrayList<String> transferIds = state.getStringArrayList("message_transfer_id");
            ArrayList<String> names = state.getStringArrayList("message_name");
            ArrayList<String> mimes = state.getStringArrayList("message_mime");
            ArrayList<String> paths = state.getStringArrayList("message_path");
            ArrayList<String> statuses = state.getStringArrayList("message_status");
            long[] sizes = state.getLongArray("message_size");
            long[] durations = state.getLongArray("message_duration");
            int[] progress = state.getIntArray("message_progress");
            boolean[] mine = state.getBooleanArray("message_mine");
            if (texts != null && senders != null && kinds != null && mine != null) {
                for (int i = 0; i < texts.size() && i < senders.size()
                        && i < kinds.size() && i < mine.length; i++) {
                    if (ChatMessage.TEXT.equals(kinds.get(i))) {
                        messages.add(new ChatMessage(senders.get(i), texts.get(i), mine[i]));
                    } else {
                        messages.add(new ChatMessage(senders.get(i), mine[i],
                                valueAt(transferIds, i), kinds.get(i), valueAt(names, i),
                                valueAt(mimes, i), nullableAt(paths, i),
                                valueAt(durations, i), valueAt(sizes, i),
                                valueAt(statuses, i), valueAt(progress, i)));
                    }
                }
            }
        }
        if (messages.isEmpty()) {
            messages.add(new ChatMessage("", getString(R.string.welcome_message), false));
        }
    }

    private String valueAt(ArrayList<String> values, int index) {
        return values != null && index < values.size() ? values.get(index) : "";
    }

    private String nullableAt(ArrayList<String> values, int index) {
        String value = valueAt(values, index);
        return value.isEmpty() ? null : value;
    }

    private long valueAt(long[] values, int index) {
        return values != null && index < values.length ? values[index] : 0;
    }

    private int valueAt(int[] values, int index) {
        return values != null && index < values.length ? values[index] : 0;
    }

    private boolean sendMessage(EditText field) {
        String text = field.getText().toString().trim();
        if (text.isEmpty()) return true;
        if (networkClient == null || !networkClient.isConnected()) {
            Toast.makeText(this, "Vous n'etes pas connecte au serveur.", Toast.LENGTH_LONG).show();
            return true;
        }
        networkClient.sendText(text);
        field.setText("");
        return true;
    }

    private void receiveText(ProtocolPacket packet) {
        String sender = packet.getSender() == null ? "" : packet.getSender();
        messages.add(new ChatMessage(sender, packet.getText(), sender.equals(username)));
        messageAdapter.notifyItemInserted(messages.size() - 1);
        messagesList.scrollToPosition(messages.size() - 1);
    }

    private void upsertMediaMessage(ChatMessage message, boolean insert) {
        int existing = findTransferMessage(message.getSender(), message.getTransferId());
        if (existing < 0) {
            messages.add(message);
            messageAdapter.notifyItemInserted(messages.size() - 1);
            messagesList.scrollToPosition(messages.size() - 1);
        } else {
            messages.set(existing, message);
            messageAdapter.notifyItemChanged(existing);
        }
    }

    private int findTransferMessage(String sender, String transferId) {
        if (transferId == null || transferId.isEmpty()) return -1;
        for (int i = 0; i < messages.size(); i++) {
            ChatMessage message = messages.get(i);
            if (transferId.equals(message.getTransferId())
                    && sender.equals(message.getSender())) return i;
        }
        return -1;
    }

    private void updateMembers(String userList) {
        List<Member> members = new ArrayList<>();
        if (userList != null) {
            for (String entry : userList.split(";")) {
                String[] parts = entry.split("\\|", 2);
                if (parts.length != 2) continue;
                String memberName = parts[0].trim();
                String avatarFilename = parts[1].trim();
                if (!memberName.isEmpty() && !avatarFilename.isEmpty()) {
                    members.add(new Member(memberName, avatarResource(avatarFilename)));
                }
            }
        }
        membersList.setAdapter(new MemberAdapter(members));
    }

    private int avatarResource(String avatarFilename) {
        switch (avatarFilename) {
            case "avatar2.png": return R.drawable.avatar2;
            case "avatar3.png": return R.drawable.avatar3;
            case "avatar4.png": return R.drawable.avatar4;
            case "avatar5.png": return R.drawable.avatar5;
            case "avatar6.png": return R.drawable.avatar6;
            case "avatar7.png": return R.drawable.avatar7;
            case "avatar8.png": return R.drawable.avatar8;
            case "avatar9.png": return R.drawable.avatar9;
            case "avatar10.png": return R.drawable.avatar10;
            case "avatar11.png": return R.drawable.avatar11;
            default: return R.drawable.avatar1;
        }
    }

    private void chooseAttachment(String mimeType, String mediaKind) {
        pendingMediaKind = mediaKind;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mimeType);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQUEST_FILE);
    }

    private void openFile(File file, String mimeType) {
        try {
            Uri uri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, validMime(mimeType));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        } catch (ActivityNotFoundException exception) {
            Toast.makeText(this, "Aucune application ne peut ouvrir ce fichier.",
                    Toast.LENGTH_LONG).show();
        } catch (IllegalArgumentException | SecurityException exception) {
            Toast.makeText(this, "Impossible d'ouvrir ce fichier.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private String validMime(String mimeType) {
        if (mimeType != null && mimeType.matches("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+")) {
            return mimeType;
        }
        return "*/*";
    }

    private void requestRecordingPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            startRecording();
        } else {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    REQUEST_MICROPHONE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_MICROPHONE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startRecording();
            } else {
                Toast.makeText(this, "L'autorisation du microphone est nécessaire.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void startRecording() {
        if (recording.get()) return;
        int minimumBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minimumBuffer <= 0) {
            Toast.makeText(this, "Enregistrement audio indisponible sur cet appareil.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        recording.set(true);
        cancelRecording = false;
        recordingStartTime = SystemClock.elapsedRealtime();
        LinearLayout recordingPanel = findViewById(R.id.recordingPanel);
        recordingPanel.setVisibility(android.view.View.VISIBLE);
        findViewById(R.id.voiceButton).setEnabled(false);
        mainHandler.post(recordingClock);
        Thread recorderThread = new Thread(() -> recordVoice(minimumBuffer),
                "live-chat-voice-recorder");
        recorderThread.setDaemon(true);
        recorderThread.start();
    }

    private void recordVoice(int minimumBuffer) {
        File pcmFile = new File(getCacheDir(), UUID.randomUUID() + ".pcm");
        File wavFile = null;
        long pcmBytes = 0;
        AudioRecord recorder = null;
        try {
            int bufferSize = Math.max(minimumBuffer, 8192);
            recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize);
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IOException("Unable to initialize audio recorder");
            }
            activeRecorder = recorder;
            recorder.startRecording();
            byte[] buffer = new byte[4096];
            try (FileOutputStream output = new FileOutputStream(pcmFile)) {
                while (recording.get()) {
                    int count = recorder.read(buffer, 0, buffer.length);
                    if (count > 0) {
                        if (pcmBytes + count > MAX_VOICE_PCM_SIZE) {
                            throw new IOException("Voice recording exceeds 100 MB");
                        }
                        output.write(buffer, 0, count);
                        pcmBytes += count;
                    } else if (count < 0) {
                        if (recording.get()) throw new IOException("Audio recording failed");
                        break;
                    }
                }
                output.flush();
            }
            try {
                recorder.stop();
            } catch (IllegalStateException ignored) {
            }
            if (!cancelRecording && pcmBytes > 0) {
                File mediaDirectory = new File(getFilesDir(), "media");
                if (!mediaDirectory.exists() && !mediaDirectory.mkdirs()) {
                    throw new IOException("Unable to create media storage");
                }
                wavFile = new File(mediaDirectory, UUID.randomUUID() + ".wav");
                wrapPcmAsWav(pcmFile, wavFile, pcmBytes);
            }
        } catch (SecurityException | IOException | IllegalStateException exception) {
            mainHandler.post(() -> {
                if (!isDestroyed()) {
                    Toast.makeText(this, "Impossible d'enregistrer le message vocal.",
                            Toast.LENGTH_LONG).show();
                }
            });
        } finally {
            recording.set(false);
            activeRecorder = null;
            if (recorder != null) recorder.release();
            pcmFile.delete();
            File finalWavFile = wavFile;
            long durationMillis = pcmBytes * 1000 / (SAMPLE_RATE * 2L);
            mainHandler.post(() -> {
                if (isDestroyed()) return;
                mainHandler.removeCallbacks(recordingClock);
                findViewById(R.id.recordingPanel).setVisibility(android.view.View.GONE);
                findViewById(R.id.voiceButton).setEnabled(true);
                if (!cancelRecording && finalWavFile != null && finalWavFile.isFile()) {
                    mediaTransferManager.sendVoiceFile(finalWavFile, durationMillis);
                }
            });
        }
    }

    private void stopRecording(boolean cancel) {
        if (!recording.get()) return;
        cancelRecording = cancel;
        recording.set(false);
        AudioRecord recorder = activeRecorder;
        if (recorder != null) {
            try {
                recorder.stop();
            } catch (IllegalStateException ignored) {
            }
        }
    }

    private void wrapPcmAsWav(File pcmFile, File wavFile, long pcmBytes) throws IOException {
        long byteRate = SAMPLE_RATE * 2L;
        try (FileOutputStream output = new FileOutputStream(wavFile);
             FileInputStream input = new FileInputStream(pcmFile)) {
            output.write(new byte[]{'R', 'I', 'F', 'F'});
            writeLittleEndianInt(output, (int) (36 + pcmBytes));
            output.write(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
            writeLittleEndianInt(output, 16);
            writeLittleEndianShort(output, 1);
            writeLittleEndianShort(output, 1);
            writeLittleEndianInt(output, SAMPLE_RATE);
            writeLittleEndianInt(output, (int) byteRate);
            writeLittleEndianShort(output, 2);
            writeLittleEndianShort(output, 16);
            output.write(new byte[]{'d', 'a', 't', 'a'});
            writeLittleEndianInt(output, (int) pcmBytes);
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
    }

    private void writeLittleEndianInt(FileOutputStream output, int value) throws IOException {
        output.write(value & 0xFF);
        output.write((value >>> 8) & 0xFF);
        output.write((value >>> 16) & 0xFF);
        output.write((value >>> 24) & 0xFF);
    }

    private void writeLittleEndianShort(FileOutputStream output, int value) throws IOException {
        output.write(value & 0xFF);
        output.write((value >>> 8) & 0xFF);
    }

    private String formatDuration(long millis) {
        long seconds = millis / 1000;
        return (seconds / 60) + ":" + String.format(Locale.getDefault(), "%02d", seconds % 60);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("username", username);
        outState.putInt("avatar", avatarResId);
        ArrayList<String> texts = new ArrayList<>();
        ArrayList<String> senders = new ArrayList<>();
        ArrayList<String> kinds = new ArrayList<>();
        ArrayList<String> transferIds = new ArrayList<>();
        ArrayList<String> names = new ArrayList<>();
        ArrayList<String> mimes = new ArrayList<>();
        ArrayList<String> paths = new ArrayList<>();
        ArrayList<String> statuses = new ArrayList<>();
        long[] sizes = new long[messages.size()];
        long[] durations = new long[messages.size()];
        int[] progress = new int[messages.size()];
        boolean[] mine = new boolean[messages.size()];
        for (int i = 0; i < messages.size(); i++) {
            ChatMessage message = messages.get(i);
            texts.add(message.getText());
            senders.add(message.getSender());
            kinds.add(message.getMediaKind());
            transferIds.add(message.getTransferId());
            names.add(message.getFileName());
            mimes.add(message.getMimeType());
            paths.add(message.getLocalPath() == null ? "" : message.getLocalPath());
            statuses.add(message.getStatus());
            sizes[i] = message.getSize();
            durations[i] = message.getDurationMillis();
            progress[i] = message.getProgress();
            mine[i] = message.isSentByMe();
        }
        outState.putStringArrayList("message_text", texts);
        outState.putStringArrayList("message_sender", senders);
        outState.putStringArrayList("message_kind", kinds);
        outState.putStringArrayList("message_transfer_id", transferIds);
        outState.putStringArrayList("message_name", names);
        outState.putStringArrayList("message_mime", mimes);
        outState.putStringArrayList("message_path", paths);
        outState.putStringArrayList("message_status", statuses);
        outState.putLongArray("message_size", sizes);
        outState.putLongArray("message_duration", durations);
        outState.putIntArray("message_progress", progress);
        outState.putBooleanArray("message_mine", mine);
        EditText messageField = findViewById(R.id.messageField);
        if (messageField != null) outState.putString("draft", messageField.getText().toString());
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_FILE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException | IllegalArgumentException ignored) {
            }
            mediaTransferManager.sendUri(uri, pendingMediaKind == null ? "FILE" : pendingMediaKind);
        }
    }

    @Override
    protected void onDestroy() {
        if (mediaTransferManager != null) mediaTransferManager.setListener(null);
        if (networkClient != null) networkClient.setListener(null);
        if (recording.get()) stopRecording(true);
        if (messageAdapter != null) messageAdapter.release();
        if (!isChangingConfigurations() && networkClient != null) {
            if (mediaTransferManager != null) mediaTransferManager.handleDisconnect();
            networkClient.disconnect();
        }
        super.onDestroy();
    }
}
