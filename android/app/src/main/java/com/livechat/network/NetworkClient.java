package com.livechat.network;

public interface NetworkClient {
    void connect(String host, int port);
    void disconnect();
    boolean isConnected();
}
