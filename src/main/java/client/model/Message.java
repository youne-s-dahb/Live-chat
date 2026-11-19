
package client.model;

import java.time.LocalDateTime;

public class Message {

    public enum MessageType {
        TEXT,
        IMAGE,
        FILE,
        AUDIO
    }

    private String senderUsername;
    private String content;
    private LocalDateTime timestamp;
    private MessageType type;

    public Message(String senderUsername, String content, MessageType type) {
        this.senderUsername = senderUsername;
        this.content = content;
        this.type = type;
        this.timestamp = LocalDateTime.now();
    }

    public String getSenderUsername() {
        return senderUsername;
    }

    public String getContent() {
        return content;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public MessageType getType() {
        return type;
    }
}
