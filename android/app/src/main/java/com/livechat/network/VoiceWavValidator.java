package com.livechat.network;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

final class VoiceWavValidator {
    private static final long SAMPLE_RATE = 44_100;

    private VoiceWavValidator() {}

    static void validate(File file) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            long fileLength = input.length();
            if (fileLength < 44) {
                throw new IOException("Voice message is too short to be a WAV file");
            }
            byte[] header = new byte[12];
            input.readFully(header);
            if (!matches(header, 0, "RIFF") || !matches(header, 8, "WAVE")
                    || readUnsignedInt(header, 4) + 8 != fileLength) {
                throw new IOException("Invalid WAV container");
            }

            boolean validFormat = false;
            boolean hasData = false;
            while (input.getFilePointer() + 8 <= fileLength) {
                byte[] chunkHeader = new byte[8];
                input.readFully(chunkHeader);
                long chunkLength = readUnsignedInt(chunkHeader, 4);
                long contentStart = input.getFilePointer();
                if (chunkLength > fileLength - contentStart) {
                    throw new IOException("Invalid WAV chunk size");
                }
                if (matches(chunkHeader, 0, "fmt ")) {
                    if (chunkLength < 16) {
                        throw new IOException("Invalid WAV format chunk");
                    }
                    byte[] format = new byte[16];
                    input.readFully(format);
                    validFormat = readUnsignedShort(format, 0) == 1
                            && readUnsignedShort(format, 2) == 1
                            && readUnsignedInt(format, 4) == SAMPLE_RATE
                            && readUnsignedInt(format, 8) == SAMPLE_RATE * 2
                            && readUnsignedShort(format, 12) == 2
                            && readUnsignedShort(format, 14) == 16;
                } else if (matches(chunkHeader, 0, "data")) {
                    hasData = chunkLength > 0;
                }
                long paddedLength = chunkLength + (chunkLength & 1);
                if (paddedLength > fileLength - contentStart) {
                    throw new IOException("Invalid WAV chunk padding");
                }
                input.seek(contentStart + paddedLength);
            }
            if (!validFormat || !hasData) {
                throw new IOException("Voice message must be 44.1 kHz mono PCM WAV");
            }
        }
    }

    private static boolean matches(byte[] bytes, int offset, String value) {
        for (int i = 0; i < value.length(); i++) {
            if (bytes[offset + i] != (byte) value.charAt(i)) return false;
        }
        return true;
    }

    private static long readUnsignedInt(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFFL)
                | ((bytes[offset + 1] & 0xFFL) << 8)
                | ((bytes[offset + 2] & 0xFFL) << 16)
                | ((bytes[offset + 3] & 0xFFL) << 24);
    }

    private static int readUnsignedShort(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
    }
}
