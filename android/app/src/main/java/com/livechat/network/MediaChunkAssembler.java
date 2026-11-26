package com.livechat.network;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.BitSet;

final class MediaChunkAssembler {
    static final int CHUNK_SIZE = 64 * 1024;
    static final long MAX_MEDIA_SIZE = 100L * 1024 * 1024;
    private static final int MAX_CHUNKS = (int) (MAX_MEDIA_SIZE / CHUNK_SIZE);

    private final File file;
    private final RandomAccessFile output;
    private final int totalChunks;
    private final BitSet receivedChunks;
    private long receivedBytes;

    MediaChunkAssembler(File file, int totalChunks) throws IOException {
        if (totalChunks < 1 || totalChunks > MAX_CHUNKS) {
            throw new IOException("Invalid media chunk count");
        }
        this.file = file;
        RandomAccessFile opened = new RandomAccessFile(file, "rw");
        try {
            opened.setLength(0);
        } catch (IOException exception) {
            opened.close();
            throw exception;
        }
        this.output = opened;
        this.totalChunks = totalChunks;
        this.receivedChunks = new BitSet(totalChunks);
    }

    boolean addChunk(int chunkIndex, int packetTotalChunks, byte[] data) throws IOException {
        if (packetTotalChunks != totalChunks || chunkIndex < 0 || chunkIndex >= totalChunks
                || data == null || data.length > CHUNK_SIZE
                || (chunkIndex < totalChunks - 1 && data.length != CHUNK_SIZE)
                || (totalChunks > 1 && data.length == 0)) {
            throw new IOException("Invalid media chunk");
        }
        if (receivedChunks.get(chunkIndex)) {
            return false;
        }
        long newSize = receivedBytes + data.length;
        if (newSize > MAX_MEDIA_SIZE) {
            throw new IOException("Received media exceeds 100 MB");
        }
        output.seek((long) chunkIndex * CHUNK_SIZE);
        output.write(data);
        receivedChunks.set(chunkIndex);
        receivedBytes = newSize;
        return true;
    }

    boolean isComplete() {
        return receivedChunks.cardinality() == totalChunks;
    }

    int getProgress() {
        long maxPossibleSize = (long) totalChunks * CHUNK_SIZE;
        return isComplete() ? 100 : (int) (receivedBytes * 100 / maxPossibleSize);
    }

    long getReceivedBytes() {
        return receivedBytes;
    }

    File finish() throws IOException {
        if (!isComplete()) {
            throw new IOException("Media transfer is incomplete");
        }
        output.close();
        if (file.length() != receivedBytes || receivedBytes > MAX_MEDIA_SIZE) {
            throw new IOException("Invalid assembled media size");
        }
        return file;
    }

    void close() throws IOException {
        output.close();
    }
}
