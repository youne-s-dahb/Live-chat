package shared.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

public class TemporaryFileManager {
    private static final TemporaryFileManager INSTANCE = new TemporaryFileManager();
    private final Path root;

    private TemporaryFileManager() {
        try {
            root = Files.createTempDirectory("nexora-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public static TemporaryFileManager getInstance() {
        return INSTANCE;
    }

    public Path newFile(String fileName) throws IOException {
        String safeName = fileName == null ? "received-file"
                : fileName.replaceAll("[\\\\/:*?\"<>|]", "_");
        Path category = Files.createDirectories(root.resolve(System.currentTimeMillis() + "-" + safeName));
        return category.resolve(safeName);
    }

    public Path createTransferFile(String transferId, String fileName) throws IOException {
        String safeName = fileName == null ? "received-file"
                : fileName.replaceAll("[\\\\/:*?\"<>|]", "_");
        Path dir = Files.createDirectories(root.resolve(transferId));
        return dir.resolve(safeName);
    }

    public synchronized void cleanup() {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    public Path getRoot() {
        return root;
    }
}
