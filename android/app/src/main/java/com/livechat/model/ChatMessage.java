package com.livechat.model;

public class ChatMessage {
    public static final String TEXT = "TEXT";

    private final String sender;
    private final String text;
    private final boolean sentByMe;
    private final String transferId;
    private final String mediaKind;
    private final String fileName;
    private final String mimeType;
    private String localPath;
    private long durationMillis;
    private long size;
    private String status;
    private int progress;

    public ChatMessage(String sender, String text, boolean sentByMe) {
        this.sender = sender;
        this.text = text;
        this.sentByMe = sentByMe;
        this.transferId = "";
        this.mediaKind = TEXT;
        this.fileName = "";
        this.mimeType = "text/plain";
        this.localPath = null;
        this.durationMillis = 0;
        this.size = 0;
        this.status = "sent";
        this.progress = 100;
    }

    public ChatMessage(String sender, boolean sentByMe, String transferId,
                       String mediaKind, String fileName, String mimeType,
                       String localPath, long durationMillis, long size,
                       String status, int progress) {
        this.sender = sender == null ? "" : sender;
        this.text = "";
        this.sentByMe = sentByMe;
        this.transferId = transferId == null ? "" : transferId;
        this.mediaKind = mediaKind == null ? "" : mediaKind;
        this.fileName = fileName == null ? "" : fileName;
        this.mimeType = mimeType == null ? "application/octet-stream" : mimeType;
        this.localPath = localPath;
        this.durationMillis = durationMillis;
        this.size = size;
        this.status = status == null ? "" : status;
        this.progress = progress;
    }

    public String getSender() { return sender; }
    public String getText() { return text; }
    public boolean isSentByMe() { return sentByMe; }
    public String getTransferId() { return transferId; }
    public String getMediaKind() { return mediaKind; }
    public String getFileName() { return fileName; }
    public String getMimeType() { return mimeType; }
    public String getLocalPath() { return localPath; }
    public long getDurationMillis() { return durationMillis; }
    public long getSize() { return size; }
    public String getStatus() { return status; }
    public int getProgress() { return progress; }

    public void updateDuration(long durationMillis) {
        this.durationMillis = Math.max(0, durationMillis);
    }

    public void updateTransfer(String localPath, long size, String status, int progress) {
        this.localPath = localPath;
        this.size = size;
        this.status = status == null ? "" : status;
        this.progress = Math.max(0, Math.min(100, progress));
    }

    public boolean isText() {
        return TEXT.equals(mediaKind);
    }
}
