package com.livechat.network;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import com.livechat.model.ChatMessage;
import com.livechat.protocol.ProtocolPacket;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class MediaTransferManager {
    public interface Listener {
        void onMessage(ChatMessage message, boolean insert);
        void onError(String message);
    }

    private static final int CHUNK_SIZE = MediaChunkAssembler.CHUNK_SIZE;
    private static final long MAX_MEDIA_SIZE = MediaChunkAssembler.MAX_MEDIA_SIZE;
    private static final int MAX_CHUNKS = (int) (MAX_MEDIA_SIZE / CHUNK_SIZE);
    private static final long TRANSFER_TIMEOUT_MILLIS = TimeUnit.MINUTES.toMillis(5);

    private final Context context;
    private final TcpChatClient client;
    private final File mediaDirectory;
    private final ExecutorService incomingExecutor = Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService transferTimeoutExecutor =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "nexora-transfer-timeouts");
                thread.setDaemon(true);
                return thread;
            });
    private final ExecutorService outgoingExecutor = Executors.newFixedThreadPool(2);
    private final ConcurrentHashMap<String, Long> outgoingTransfers = new ConcurrentHashMap<>();
    private final Map<String, IncomingTransfer> incomingTransfers = new HashMap<>();
    private final Set<String> completedIncomingTransfers = new LinkedHashSet<>();
    private final List<ChatMessage> messages = new ArrayList<>();
    private final Map<String, ChatMessage> mediaMessages = new HashMap<>();
    private boolean storageInitialized;
    private volatile Listener listener;
    private volatile String currentUsername = "";

    public MediaTransferManager(Context context, TcpChatClient client) {
        this.context = context.getApplicationContext();
        this.client = client;
        this.mediaDirectory = new File(this.context.getFilesDir(), "media");
        transferTimeoutExecutor.scheduleAtFixedRate(
                () -> incomingExecutor.execute(this::cleanupStaleTransfers),
                1, 1, TimeUnit.MINUTES);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setCurrentUsername(String currentUsername) {
        this.currentUsername = currentUsername == null ? "" : currentUsername;
    }

    public synchronized List<ChatMessage> getMessages() {
        return new ArrayList<>(messages);
    }

    public void sendUri(Uri uri, String mediaKind) {
        outgoingExecutor.execute(() -> {
            File stagedFile = null;
            try {
                ensureMediaDirectory();
                ContentResolver resolver = context.getContentResolver();
                String name = queryDisplayName(resolver, uri);
                String mime = resolver.getType(uri);
                if (mime == null || mime.trim().isEmpty()
                        || "application/octet-stream".equalsIgnoreCase(mime.trim())) {
                    mime = mimeFromName(name);
                }
                name = safeDisplayName(name);
                if ("IMAGE".equals(mediaKind) && !isImageMime(mime)) {
                    postError("Le fichier sélectionné n'est pas une image lisible.");
                    return;
                }
                stagedFile = new File(mediaDirectory,
                        UUID.randomUUID() + extensionFor(name, mime));
                long size = copyToInternalFile(resolver, uri, stagedFile);
                if ("IMAGE".equals(mediaKind)) validateImageFile(stagedFile);
                long durationMillis = "AUDIO".equals(mediaKind)
                        ? getAudioDuration(stagedFile.getAbsolutePath()) : 0;
                sendPreparedFile(stagedFile, name, mime, mediaKind, durationMillis, size);
            } catch (IOException | RuntimeException exception) {
                if (stagedFile != null) stagedFile.delete();
                postError("Impossible de lire ou d'envoyer le fichier sélectionné.");
            }
        });
    }

    public void sendVoiceFile(File wavFile, long durationMillis) {
        outgoingExecutor.execute(() -> {
            try {
                ensureMediaDirectory();
                sendPreparedFile(wavFile, "message-vocal.wav", "audio/wav",
                        "VOICE", durationMillis, wavFile.length());
            } catch (IOException exception) {
                postError("Echec de l'envoi du message vocal.");
            }
        });
    }

    public void handleIncoming(ProtocolPacket packet) {
        incomingExecutor.execute(() -> processIncoming(packet));
    }

    public void handleDisconnect() {
        incomingExecutor.execute(() -> {
            for (IncomingTransfer transfer : new java.util.ArrayList<>(incomingTransfers.values())) {
                failTransfer(transfer, "Transfert interrompu par la déconnexion.");
            }
            incomingTransfers.clear();
        });
    }

    private void sendPreparedFile(File file, String fileName, String mimeType,
                                  String mediaKind, long durationMillis, long size)
            throws IOException {
        validateKind(mediaKind);
        if (size < 0 || size > MAX_MEDIA_SIZE || file.length() != size) {
            throw new IOException("Media size is invalid or exceeds 100 MB");
        }

        String transferId = UUID.randomUUID().toString();
        outgoingTransfers.put(transferId, System.currentTimeMillis());
        ChatMessage message = new ChatMessage(currentUsername, true, transferId,
                mediaKind, safeDisplayName(fileName), normalizeMime(mimeType),
                null, durationMillis, size, "Envoi…", 0);
        postMessage(message, true);

        int totalChunks = (int) Math.max(1, (size + CHUNK_SIZE - 1) / CHUNK_SIZE);
        try (InputStream input = new FileInputStream(file)) {
            long sent = 0;
            for (int chunkIndex = 0; chunkIndex < totalChunks; chunkIndex++) {
                int expected = (int) Math.min(CHUNK_SIZE, size - sent);
                byte[] chunk = readChunk(input, expected);
                outgoingTransfers.put(transferId, System.currentTimeMillis());
                client.sendMediaChunk(transferId, mediaKind, message.getFileName(),
                        message.getMimeType(), durationMillis, chunkIndex, totalChunks, chunk);
                sent += chunk.length;
                message.updateTransfer(null, size, "Envoi…",
                        size == 0 ? 100 : (int) ((sent * 100) / size));
                postMessage(message, false);
            }
            if (input.read() != -1) {
                throw new IOException("Media file changed while sending");
            }
            message.updateTransfer(file.getAbsolutePath(), size, "Envoyé", 100);
            postMessage(message, false);
        } catch (IOException exception) {
            message.updateTransfer(null, size, "Echec de l'envoi", 0);
            postMessage(message, false);
            throw exception;
        } finally {
            outgoingTransfers.put(transferId, System.currentTimeMillis());
        }
    }

    private void processIncoming(ProtocolPacket packet) {
        cleanupStaleTransfers();
        try {
            ensureMediaDirectory();
        } catch (IOException exception) {
            postError("Impossible d'enregistrer le fichier reçu.");
            return;
        }
        String kind = packet.getMediaKind();
        String transferId = packet.getTransferId();
        Long outgoingAt = transferId == null ? null : outgoingTransfers.get(transferId);
        if (transferId == null || transferId.isEmpty()
                || packet.getSender().equals(currentUsername) && outgoingAt != null
                && System.currentTimeMillis() - outgoingAt < TimeUnit.MINUTES.toMillis(10)) {
            return;
        }
        try {
            validatePacket(packet);
            String key = packet.getSender() + "\u0000" + transferId;
            if (completedIncomingTransfers.contains(key)) return;
            IncomingTransfer transfer = incomingTransfers.get(key);
            if (transfer == null) {
                transfer = createIncomingTransfer(key, packet);
                incomingTransfers.put(key, transfer);
                postMessage(transfer.message, true);
            } else if (!transfer.matches(packet)) {
                throw new IOException("Transfer metadata changed");
            }
            transfer.lastTouched = System.currentTimeMillis();
            if (!transfer.assembler.addChunk(packet.getChunkIndex(),
                    packet.getTotalChunks(), packet.getData())) {
                return;
            }
            transfer.message.updateTransfer(null, transfer.assembler.getReceivedBytes(),
                    "Téléchargement…", transfer.assembler.getProgress());
            postMessage(transfer.message, false);

            if (transfer.assembler.isComplete()) {
                finishIncomingTransfer(key, transfer);
            }
        } catch (IOException | RuntimeException exception) {
            postError("Un fichier reçu est incomplet ou invalide.");
            String key = packet.getSender() + "\u0000" + transferId;
            IncomingTransfer transfer = incomingTransfers.remove(key);
            if (transfer != null) failTransfer(transfer, "Fichier incomplet ou invalide");
        }
    }

    private IncomingTransfer createIncomingTransfer(String key, ProtocolPacket packet)
            throws IOException {
        File part = new File(mediaDirectory, UUID.randomUUID() + ".part");
        MediaChunkAssembler assembler = new MediaChunkAssembler(part, packet.getTotalChunks());
        ChatMessage message = new ChatMessage(packet.getSender(), false,
                packet.getTransferId(), packet.getMediaKind(),
                safeDisplayName(packet.getFileName()), normalizeMime(packet.getMimeType()),
                null, packet.getDurationMillis(), 0, "Téléchargement…", 0);
        return new IncomingTransfer(key, packet, part, assembler, message);
    }

    private void finishIncomingTransfer(String key, IncomingTransfer transfer)
            throws IOException {
        transfer.assembler.finish();
        validateCompletedFile(transfer);
        String extension = extensionFor(transfer.message.getFileName(),
                transfer.message.getMimeType());
        File completed = new File(mediaDirectory, UUID.randomUUID() + extension);
        if (!transfer.part.renameTo(completed)) {
            try {
                copyFile(transfer.part, completed);
                if (completed.length() != transfer.part.length()) {
                    throw new IOException("Unable to assemble media file");
                }
                if (!transfer.part.delete()) {
                    throw new IOException("Unable to remove temporary transfer file");
                }
            } catch (IOException exception) {
                completed.delete();
                throw exception;
            }
        }
        incomingTransfers.remove(key);
        completedIncomingTransfers.add(key);
        if (completedIncomingTransfers.size() > 2048) {
            completedIncomingTransfers.remove(completedIncomingTransfers.iterator().next());
        }
        transfer.message.updateTransfer(completed.getAbsolutePath(),
                completed.length(), "Téléchargé", 100);
        if (("AUDIO".equals(transfer.message.getMediaKind())
                || "VOICE".equals(transfer.message.getMediaKind()))
                && transfer.message.getDurationMillis() == 0) {
            long duration = getAudioDuration(completed.getAbsolutePath());
            if (duration > 0) {
                transfer.message.updateDuration(duration);
            }
        }
        postMessage(transfer.message, false);
    }

    private void validatePacket(ProtocolPacket packet) throws IOException {
        validateKind(packet.getMediaKind());
        int total = packet.getTotalChunks();
        int index = packet.getChunkIndex();
        byte[] data = packet.getData();
        if (total < 1 || total > MAX_CHUNKS || index < 0 || index >= total
                || data.length > CHUNK_SIZE
                || (index < total - 1 && data.length != CHUNK_SIZE)
                || (total > 1 && data.length == 0)
                || packet.getDurationMillis() < 0
                || packet.getTransferId().length() > 128
                || packet.getSender().length() > 128
                || packet.getMimeType().length() > 256) {
            throw new IOException("Invalid media chunk");
        }
        if (packet.getFileName() == null || packet.getFileName().isEmpty()
                || packet.getFileName().length() > 255) {
            throw new IOException("Invalid media filename");
        }
    }

    private void validateCompletedFile(IncomingTransfer transfer) throws IOException {
        String kind = transfer.message.getMediaKind();
        if ("IMAGE".equals(kind)) {
            validateImageFile(transfer.part);
        } else if ("VOICE".equals(kind)) {
            VoiceWavValidator.validate(transfer.part);
        }
    }

    private void validateImageFile(File file) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            throw new IOException("Invalid image");
        }
    }

    private void cleanupStaleTransfers() {
        long now = System.currentTimeMillis();
        long cutoff = now - TRANSFER_TIMEOUT_MILLIS;
        java.util.Iterator<IncomingTransfer> iterator = incomingTransfers.values().iterator();
        while (iterator.hasNext()) {
            IncomingTransfer transfer = iterator.next();
            if (transfer.lastTouched < cutoff) {
                iterator.remove();
                failTransfer(transfer, "Le transfert a expiré.");
            }
        }
        java.util.Iterator<Map.Entry<String, Long>> outgoing =
                outgoingTransfers.entrySet().iterator();
        while (outgoing.hasNext()) {
            if (outgoing.next().getValue() < now - TimeUnit.MINUTES.toMillis(10)) {
                outgoing.remove();
            }
        }
    }

    private void failTransfer(IncomingTransfer transfer, String status) {
        try {
            transfer.assembler.close();
        } catch (IOException ignored) {
        }
        if (transfer.part.exists()) transfer.part.delete();
        transfer.message.updateTransfer(null, transfer.assembler.getReceivedBytes(), status, 0);
        postMessage(transfer.message, false);
    }

    private long copyToInternalFile(ContentResolver resolver, Uri uri, File target)
            throws IOException {
        try (InputStream input = resolver.openInputStream(uri);
             FileOutputStream output = new FileOutputStream(target)) {
            if (input == null) throw new IOException("Unable to open selected file");
            byte[] buffer = new byte[CHUNK_SIZE];
            long count = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (read == 0) continue;
                count += read;
                if (count > MAX_MEDIA_SIZE) {
                    throw new IOException("Media exceeds 100 MB");
                }
                output.write(buffer, 0, read);
            }
            output.flush();
            return count;
        }
    }

    private String queryDisplayName(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) {
                    String name = cursor.getString(column);
                    if (name != null && !name.trim().isEmpty()) return name;
                }
            }
        } catch (RuntimeException ignored) {
        }
        String lastSegment = uri.getLastPathSegment();
        return lastSegment == null ? "media" : lastSegment;
    }

    private byte[] readChunk(InputStream input, int expected) throws IOException {
        byte[] data = new byte[expected];
        int offset = 0;
        while (offset < expected) {
            int count = input.read(data, offset, expected - offset);
            if (count < 0) throw new IOException("Media file ended unexpectedly");
            offset += count;
        }
        return data;
    }

    private void copyFile(File source, File destination) throws IOException {
        try (InputStream input = new FileInputStream(source);
             FileOutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[CHUNK_SIZE];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
    }

    private String safeDisplayName(String name) {
        if (name == null || name.trim().isEmpty()) return "media";
        String safe = name.replace('\\', '/');
        int slash = safe.lastIndexOf('/');
        if (slash >= 0) safe = safe.substring(slash + 1);
        safe = safe.replaceAll("[\\p{Cntrl}]", "_").trim();
        if (safe.isEmpty() || ".".equals(safe) || "..".equals(safe)) return "media";
        return safe.length() > 255 ? safe.substring(safe.length() - 255) : safe;
    }

    private String mimeFromName(String name) {
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1);
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                extension == null ? "" : extension.toLowerCase(Locale.ROOT));
        return mime == null ? "application/octet-stream" : mime;
    }

    private long getAudioDuration(String path) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(path);
            String duration = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION);
            return duration == null ? 0 : Long.parseLong(duration);
        } catch (RuntimeException exception) {
            return 0;
        } finally {
            releaseRetriever(retriever);
        }
    }

    private void releaseRetriever(MediaMetadataRetriever retriever) {
        try {
            retriever.release();
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private boolean isImageMime(String mime) {
        return mime != null && mime.toLowerCase(Locale.ROOT).startsWith("image/");
    }

    private String normalizeMime(String mime) {
        return mime == null || mime.trim().isEmpty()
                ? "application/octet-stream" : mime.trim();
    }

    private String extensionFor(String fileName, String mimeType) {
        int dot = fileName.lastIndexOf('.');
        if (dot >= 0 && dot < fileName.length() - 1) {
            String extension = fileName.substring(dot);
            if (extension.matches("\\.[A-Za-z0-9]{1,10}")) return extension;
        }
        String extension = MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(mimeType);
        return extension == null ? ".bin" : "." + extension;
    }

    private void validateKind(String kind) throws IOException {
        if (!"IMAGE".equals(kind) && !"FILE".equals(kind)
                && !"VOICE".equals(kind) && !"AUDIO".equals(kind)) {
            throw new IOException("Unsupported media kind");
        }
    }

    private synchronized void ensureMediaDirectory() throws IOException {
        if (storageInitialized) return;
        if (!mediaDirectory.isDirectory() && !mediaDirectory.mkdirs()
                && !mediaDirectory.isDirectory()) {
            throw new IOException("Unable to create media storage");
        }
        File[] oldParts = mediaDirectory.listFiles((dir, name) -> name.endsWith(".part"));
        if (oldParts != null) {
            for (File part : oldParts) part.delete();
        }
        storageInitialized = true;
    }

    private void postMessage(ChatMessage message, boolean insert) {
        synchronized (this) {
            String messageKey = message.getSender() + "\u0000" + message.getTransferId();
            ChatMessage existing = mediaMessages.get(messageKey);
            if (existing == null) {
                mediaMessages.put(messageKey, message);
                messages.add(message);
            } else if (existing != message) {
                int index = messages.indexOf(existing);
                if (index >= 0) messages.set(index, message);
                mediaMessages.put(messageKey, message);
            }
        }
        Listener current = listener;
        if (current != null) current.onMessage(message, insert);
    }

    private void postError(String message) {
        Listener current = listener;
        if (current != null) current.onError(message);
    }

    private static final class IncomingTransfer {
        final String key;
        final String sender;
        final String transferId;
        final String kind;
        final String fileName;
        final String mimeType;
        final long durationMillis;
        final int totalChunks;
        final File part;
        final MediaChunkAssembler assembler;
        final ChatMessage message;
        long lastTouched;

        IncomingTransfer(String key, ProtocolPacket packet, File part,
                         MediaChunkAssembler assembler, ChatMessage message) {
            this.key = key;
            this.sender = packet.getSender();
            this.transferId = packet.getTransferId();
            this.kind = packet.getMediaKind();
            this.fileName = packet.getFileName();
            this.mimeType = packet.getMimeType();
            this.durationMillis = packet.getDurationMillis();
            this.totalChunks = packet.getTotalChunks();
            this.part = part;
            this.assembler = assembler;
            this.message = message;
            this.lastTouched = System.currentTimeMillis();
        }

        boolean matches(ProtocolPacket packet) {
            return sender.equals(packet.getSender())
                    && transferId.equals(packet.getTransferId())
                    && kind.equals(packet.getMediaKind())
                    && fileName.equals(packet.getFileName())
                    && mimeType.equals(packet.getMimeType())
                    && durationMillis == packet.getDurationMillis()
                    && totalChunks == packet.getTotalChunks();
        }
    }
}
