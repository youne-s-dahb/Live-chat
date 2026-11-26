package com.livechat.network;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class MediaChunkAssemblerTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void assemblesChunksInIndexOrderWhenTheyArriveOutOfOrder() throws Exception {
        File file = temporaryFolder.newFile();
        MediaChunkAssembler assembler = new MediaChunkAssembler(file, 2);
        byte[] firstChunk = new byte[MediaChunkAssembler.CHUNK_SIZE];
        Arrays.fill(firstChunk, (byte) 7);
        byte[] finalChunk = new byte[]{8, 9, 10};

        assertTrue(assembler.addChunk(1, 2, finalChunk));
        assertFalse(assembler.isComplete());
        assertTrue(assembler.addChunk(0, 2, firstChunk));
        assertTrue(assembler.isComplete());
        assertEquals(100, assembler.getProgress());
        assembler.finish();

        byte[] expected = new byte[firstChunk.length + finalChunk.length];
        System.arraycopy(firstChunk, 0, expected, 0, firstChunk.length);
        System.arraycopy(finalChunk, 0, expected, firstChunk.length, finalChunk.length);
        assertArrayEquals(expected, java.nio.file.Files.readAllBytes(file.toPath()));
    }

    @Test
    public void keepsSimultaneousTransfersSeparateAndIgnoresDuplicateChunks()
            throws Exception {
        File firstFile = temporaryFolder.newFile();
        File secondFile = temporaryFolder.newFile();
        MediaChunkAssembler first = new MediaChunkAssembler(firstFile, 1);
        MediaChunkAssembler second = new MediaChunkAssembler(secondFile, 1);

        assertTrue(first.addChunk(0, 1, new byte[]{1, 2}));
        assertFalse(first.addChunk(0, 1, new byte[]{9, 9}));
        assertTrue(second.addChunk(0, 1, new byte[]{3, 4}));
        first.finish();
        second.finish();

        assertArrayEquals(new byte[]{1, 2}, java.nio.file.Files.readAllBytes(firstFile.toPath()));
        assertArrayEquals(new byte[]{3, 4}, java.nio.file.Files.readAllBytes(secondFile.toPath()));
    }

    @Test
    public void acceptsAnEmptyFileAsOneEmptyChunk() throws Exception {
        File file = temporaryFolder.newFile();
        MediaChunkAssembler assembler = new MediaChunkAssembler(file, 1);

        assertTrue(assembler.addChunk(0, 1, new byte[0]));
        assertTrue(assembler.isComplete());
        assertEquals(0, assembler.getReceivedBytes());
        assembler.finish();
        assertEquals(0, file.length());
    }

    @Test
    public void incompleteTransferCannotBeFinished() throws Exception {
        MediaChunkAssembler assembler =
                new MediaChunkAssembler(temporaryFolder.newFile(), 2);
        try {
            assembler.addChunk(0, 2, new byte[MediaChunkAssembler.CHUNK_SIZE]);
            assembler.finish();
            fail("Expected incomplete transfer to be rejected");
        } catch (IOException expected) {
            assertEquals("Media transfer is incomplete", expected.getMessage());
        } finally {
            assembler.close();
        }
    }

    @Test
    public void rejectsInvalidChunkSizesAndTransfersAboveTheLimit() throws Exception {
        File file = temporaryFolder.newFile();
        try {
            new MediaChunkAssembler(file,
                    (int) (MediaChunkAssembler.MAX_MEDIA_SIZE
                            / MediaChunkAssembler.CHUNK_SIZE) + 1);
            fail("Expected transfer above 100 MiB to be rejected");
        } catch (IOException expected) {
            assertEquals("Invalid media chunk count", expected.getMessage());
        }

        MediaChunkAssembler assembler = new MediaChunkAssembler(file, 2);
        try {
            assembler.addChunk(0, 2, new byte[]{1});
            fail("Expected a non-final short chunk to be rejected");
        } catch (IOException expected) {
            assertEquals("Invalid media chunk", expected.getMessage());
        } finally {
            assembler.close();
        }
    }

    @Test
    public void finishRejectsAnAssembledFileWithAnUnexpectedLength() throws Exception {
        File file = temporaryFolder.newFile();
        MediaChunkAssembler assembler = new MediaChunkAssembler(file, 1);
        assembler.addChunk(0, 1, new byte[]{1, 2, 3});
        try (java.io.RandomAccessFile changed = new java.io.RandomAccessFile(file, "rw")) {
            changed.setLength(1);
        }

        try {
            assembler.finish();
            fail("Expected an unexpected assembled file size to be rejected");
        } catch (IOException expected) {
            assertEquals("Invalid assembled media size", expected.getMessage());
        } finally {
            assembler.close();
        }
    }
}
