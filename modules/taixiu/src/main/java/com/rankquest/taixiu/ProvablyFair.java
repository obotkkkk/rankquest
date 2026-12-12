package com.rankquest.taixiu;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.IntSupplier;
import java.util.function.LongFunction;

public final class ProvablyFair {

    public enum Outcome {
        TAI,
        XIU,
        SPECIAL
    }

    public record Dice(int first, int second, int third, int total, Outcome outcome) {
    }

    @FunctionalInterface
    interface BlockProvider {
        byte[] block(long index);
    }

    private ProvablyFair() {
    }

    public static String newSeedHex(SecureRandom secureRandom) {
        Objects.requireNonNull(secureRandom);
        byte[] seed = new byte[32];
        secureRandom.nextBytes(seed);
        return HexFormat.of().formatHex(seed);
    }

    public static String seedHash(String seedHex) {
        validateSeed(seedHex);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(seedHex.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    public static String blockMessage(long sessionId, long blockIndex) {
        if (sessionId < 1 || blockIndex < 0) {
            throw new IllegalArgumentException("Invalid fair-stream coordinates");
        }
        return blockIndex == 0
                ? "taixiu:" + sessionId
                : "taixiu:" + sessionId + ":" + blockIndex;
    }

    public static byte[] hmacBlock(String seedHex, long sessionId, long blockIndex) {
        validateSeed(seedHex);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(seedHex.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(blockMessage(sessionId, blockIndex).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is unavailable", e);
        }
    }

    public static Dice roll(long sessionId, String seedHex, boolean disableSpecial) {
        validateSeed(seedHex);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(seedHex.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            ByteStream stream = new ByteStream(index -> {
                try {
                    return mac.doFinal(blockMessage(sessionId, index)
                            .getBytes(StandardCharsets.UTF_8));
                } catch (IllegalArgumentException e) {
                    throw e;
                }
            });
            return roll(stream::nextUnsignedByte, disableSpecial);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is unavailable", e);
        }
    }

    public static Dice fromDice(int first, int second, int third) {
        if (first < 1 || first > 6 || second < 1 || second > 6 || third < 1 || third > 6) {
            throw new IllegalArgumentException("Dice values must be in range 1..6");
        }
        int total = first + second + third;
        return new Dice(first, second, third, total, outcome(total));
    }

    static Dice roll(IntSupplier byteSource, boolean disableSpecial) {
        Objects.requireNonNull(byteSource);
        while (true) {
            int first = die(byteSource);
            int second = die(byteSource);
            int third = die(byteSource);
            Dice dice = fromDice(first, second, third);
            if (disableSpecial && dice.outcome() == Outcome.SPECIAL) {
                continue;
            }
            return dice;
        }
    }

    static final class ByteStream {
        private final LongFunction<byte[]> blockProvider;
        private long nextBlock;
        private boolean exhausted;
        private byte[] currentBlock = new byte[0];
        private int offset;

        ByteStream(BlockProvider blockProvider) {
            Objects.requireNonNull(blockProvider);
            this.blockProvider = blockProvider::block;
        }

        int nextUnsignedByte() {
            if (offset >= currentBlock.length) {
                if (exhausted) {
                    throw new IllegalStateException("Fair byte stream exhausted");
                }
                currentBlock = Objects.requireNonNull(blockProvider.apply(nextBlock));
                if (currentBlock.length != 32) {
                    throw new IllegalArgumentException("Fair stream blocks must contain 32 bytes");
                }
                offset = 0;
                if (nextBlock == Long.MAX_VALUE) {
                    exhausted = true;
                } else {
                    nextBlock++;
                }
            }
            return currentBlock[offset++] & 0xFF;
        }
    }

    private static int die(IntSupplier byteSource) {
        while (true) {
            int value = byteSource.getAsInt();
            if (value < 0 || value > 255) {
                throw new IllegalArgumentException("Byte source returned a value outside 0..255");
            }
            if (value < 252) {
                return value % 6 + 1;
            }
        }
    }

    private static Outcome outcome(int total) {
        if (total == 3 || total == 18) {
            return Outcome.SPECIAL;
        }
        return total <= 10 ? Outcome.XIU : Outcome.TAI;
    }

    private static void validateSeed(String seedHex) {
        if (seedHex == null || !seedHex.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("seedHex must be 64 lowercase hexadecimal characters");
        }
    }
}
