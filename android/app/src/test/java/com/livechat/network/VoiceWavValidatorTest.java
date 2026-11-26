package com.livechat.network;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

import static org.junit.Assert.fail;

public class VoiceWavValidatorTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void acceptsDesktopCompatible44100HzMonoPcmWave() throws Exception {
        VoiceWavValidator.validate(writeWave(44_100));
    }

    @Test
    public void rejectsWaveWithDifferentSampleRate() throws Exception {
        try {
            VoiceWavValidator.validate(writeWave(48_000));
            fail("Expected incompatible voice sample rate to be rejected");
        } catch (IOException expected) {
            // Expected for a WAV outside the shared voice format.
        }
    }

    private File writeWave(int sampleRate) throws IOException {
        File file = temporaryFolder.newFile();
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(new byte[]{'R', 'I', 'F', 'F'});
            writeLittleEndianInt(output, 40);
            output.write(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
            writeLittleEndianInt(output, 16);
            writeLittleEndianShort(output, 1);
            writeLittleEndianShort(output, 1);
            writeLittleEndianInt(output, sampleRate);
            writeLittleEndianInt(output, sampleRate * 2);
            writeLittleEndianShort(output, 2);
            writeLittleEndianShort(output, 16);
            output.write(new byte[]{'d', 'a', 't', 'a'});
            writeLittleEndianInt(output, 4);
            output.write(new byte[]{1, 2, 3, 4});
        }
        return file;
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
}
