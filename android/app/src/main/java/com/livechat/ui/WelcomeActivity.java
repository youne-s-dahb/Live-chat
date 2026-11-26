package com.livechat.ui;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.livechat.R;
import com.livechat.network.ChatConnectionManager;
import com.livechat.network.NetworkConfig;
import com.livechat.network.TcpChatClient;
import com.livechat.protocol.PacketType;
import com.livechat.protocol.ProtocolPacket;

import java.util.ArrayList;
import java.util.List;

public class WelcomeActivity extends AppCompatActivity {
    public static final String EXTRA_USERNAME = "extra_username";
    public static final String EXTRA_AVATAR = "extra_avatar";
    public static final String EXTRA_AVATAR_FILENAME = "extra_avatar_filename";
    private static final String PREFS_NAME = "live_chat_network";
    private static final String PREF_SERVER_HOST = "server_host";

    private int selectedAvatar = R.drawable.avatar1;
    private boolean navigating;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_welcome);

        ImageView preview = findViewById(R.id.previewAvatar);
        EditText username = findViewById(R.id.usernameField);
        EditText serverHost = findViewById(R.id.serverHostField);
        TextView error = findViewById(R.id.errorLabel);
        Button continueButton = findViewById(R.id.continueBtn);
        RecyclerView grid = findViewById(R.id.avatarGrid);

        if (savedInstanceState != null) {
            selectedAvatar = savedInstanceState.getInt("selected_avatar", R.drawable.avatar1);
            preview.setImageResource(selectedAvatar);
            username.setText(savedInstanceState.getString("username", ""));
        }

        SharedPreferences preferences =
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        serverHost.setText(preferences.getString(PREF_SERVER_HOST, NetworkConfig.DEFAULT_HOST));

        preview.setClipToOutline(true);
        preview.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View view, android.graphics.Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });

        List<Integer> avatars = new ArrayList<>();
        avatars.add(R.drawable.avatar1);
        avatars.add(R.drawable.avatar2);
        avatars.add(R.drawable.avatar3);
        avatars.add(R.drawable.avatar4);
        avatars.add(R.drawable.avatar5);
        avatars.add(R.drawable.avatar6);
        avatars.add(R.drawable.avatar7);
        avatars.add(R.drawable.avatar8);
        avatars.add(R.drawable.avatar9);
        avatars.add(R.drawable.avatar10);
        avatars.add(R.drawable.avatar11);

        grid.setLayoutManager(new GridLayoutManager(this, 3));
        grid.setAdapter(new AvatarAdapter(avatars, resId -> {
            selectedAvatar = resId;
            preview.setImageResource(resId);
            error.setText("");
        }));

        continueButton.setOnClickListener(v -> {
            String name = username.getText().toString().trim();
            if (name.isEmpty()) {
                error.setText(R.string.username_required);
                return;
            }
            String host = serverHost.getText().toString().trim();
            if (host.isEmpty()) {
                error.setText("Veuillez saisir l'adresse du serveur.");
                return;
            }

            String avatarFilename = avatarFilename(selectedAvatar);
            preferences.edit().putString(PREF_SERVER_HOST, host).apply();
            continueButton.setEnabled(false);
            error.setText("");
            navigating = false;

            TcpChatClient client = ChatConnectionManager.getInstance().getClient();
            client.setListener(new TcpChatClient.Listener() {
                @Override
                public void onPacket(ProtocolPacket packet) {
                    if (navigating) return;
                    if (packet.getType() == PacketType.USER_LIST) {
                        navigating = true;
                        Intent intent = new Intent(WelcomeActivity.this, ChatActivity.class);
                        intent.putExtra(EXTRA_USERNAME, name);
                        intent.putExtra(EXTRA_AVATAR, selectedAvatar);
                        intent.putExtra(EXTRA_AVATAR_FILENAME, avatarFilename);
                        startActivity(intent);
                    } else if (packet.getType() == PacketType.ERROR) {
                        continueButton.setEnabled(true);
                        error.setText(packet.getText());
                    }
                }

                @Override
                public void onConnectionChanged(boolean connected) {
                    if (!connected && !navigating) {
                        continueButton.setEnabled(true);
                    }
                }

                @Override
                public void onError(String message) {
                    if (!navigating) {
                        continueButton.setEnabled(true);
                        error.setText(message);
                    }
                }
            });
            client.connect(host, NetworkConfig.DEFAULT_PORT, name, avatarFilename);
        });
    }

    @Override
    protected void onSaveInstanceState(@androidx.annotation.NonNull android.os.Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("selected_avatar", selectedAvatar);
        android.widget.EditText username = findViewById(R.id.usernameField);
        outState.putString("username", username.getText().toString());
    }

    private String avatarFilename(int avatarResId) {
        if (avatarResId == R.drawable.avatar1) return "avatar1.png";
        if (avatarResId == R.drawable.avatar2) return "avatar2.png";
        if (avatarResId == R.drawable.avatar3) return "avatar3.png";
        if (avatarResId == R.drawable.avatar4) return "avatar4.png";
        if (avatarResId == R.drawable.avatar5) return "avatar5.png";
        if (avatarResId == R.drawable.avatar6) return "avatar6.png";
        if (avatarResId == R.drawable.avatar7) return "avatar7.png";
        if (avatarResId == R.drawable.avatar8) return "avatar8.png";
        if (avatarResId == R.drawable.avatar9) return "avatar9.png";
        if (avatarResId == R.drawable.avatar10) return "avatar10.png";
        return "avatar11.png";
    }
}
