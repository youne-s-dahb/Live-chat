package com.livechat.network;

import android.content.Context;

public final class ChatConnectionManager {
    private static final ChatConnectionManager INSTANCE = new ChatConnectionManager();
    private final TcpChatClient client = new TcpChatClient();
    private MediaTransferManager mediaTransferManager;

    private ChatConnectionManager() {}

    public static ChatConnectionManager getInstance() {
        return INSTANCE;
    }

    public TcpChatClient getClient() {
        return client;
    }

    public synchronized MediaTransferManager getMediaTransferManager(Context context) {
        if (mediaTransferManager == null) {
            mediaTransferManager = new MediaTransferManager(context, client);
        }
        return mediaTransferManager;
    }
}
