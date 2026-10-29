package org.telegram.messenger;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Sits between a live microphone read loop and a consumer that wants fixed size PCM16 chunks (the round video
 * recorders) and applies the {@link VoiceChanger} in between.
 *
 * The pitch shifter works in bursts: it returns nothing for the first few reads and then more than one read's
 * worth at a time. This class hides that. {@link #read} behaves like the microphone read it wraps, returning at
 * most {@code maxBytes} of shifted audio, and {@link #drainTail} hands out the audio the shifter still holds back
 * when the recording ends. Pitch shifting keeps the duration, so after the tail is drained the total number of
 * bytes handed out equals the total number of bytes read from the microphone, and the audio stays aligned with
 * the video it was recorded with.
 *
 * Not thread safe: use it from the single audio thread.
 */
public final class VoiceChangerStream {

    /** Microphone side, same contract as AudioRecord.read(ByteBuffer, int): bytes read, or <= 0 when nothing came. */
    public interface Source {
        int read(ByteBuffer buffer, int sizeInBytes);
    }

    /** The effect, as implemented by {@link VoiceChanger#process(ByteBuffer, boolean)}. */
    public interface Shifter {
        ByteBuffer process(ByteBuffer in, boolean last);
    }

    private final Shifter shifter;
    private final ByteBuffer raw;
    private ByteBuffer pending;
    private boolean flushed;
    private long rawBytes;

    public VoiceChangerStream(Shifter shifter, int chunkBytes) {
        this.shifter = shifter;
        raw = ByteBuffer.allocateDirect(chunkBytes);
        raw.order(ByteOrder.nativeOrder());
        pending = ByteBuffer.allocate(chunkBytes * 8);
        pending.limit(0);
    }

    /**
     * Copies up to {@code maxBytes} of shifted audio to the position of {@code target} (advancing it) and returns
     * how many bytes that was. While the shifter has nothing ready, more microphone audio is read. When the
     * microphone has nothing to give and no shifted audio is waiting, its (non positive) result is returned.
     */
    public int read(Source source, ByteBuffer target, int maxBytes) {
        while (!pending.hasRemaining()) {
            raw.clear();
            int read = source.read(raw, raw.capacity());
            if (read <= 0) {
                return read;
            }
            rawBytes += read;
            raw.position(0);
            raw.limit(read);
            append(shifter.process(raw, false));
        }
        return take(target, maxBytes);
    }

    /**
     * Same as {@link #read}, but for after the microphone has stopped: the shifter is flushed once and whatever
     * it still holds is handed out. Returns 0 when everything has been delivered.
     */
    public int drainTail(ByteBuffer target, int maxBytes) {
        if (!flushed) {
            flushed = true;
            raw.clear();
            raw.limit(0);
            append(shifter.process(raw, true));
        }
        return take(target, maxBytes);
    }

    /** Total microphone bytes consumed so far, which is how much audio has been captured. */
    public long getRawBytes() {
        return rawBytes;
    }

    private void append(ByteBuffer data) {
        int add = data.remaining();
        if (add <= 0) {
            return;
        }
        ByteBuffer queue = pending;
        if (queue.capacity() - queue.remaining() < add) {
            ByteBuffer grown = ByteBuffer.allocate((queue.remaining() + add) * 2);
            grown.put(queue);
            grown.flip();
            pending = queue = grown;
        }
        queue.compact();
        queue.put(data);
        queue.flip();
    }

    private int take(ByteBuffer target, int maxBytes) {
        int count = Math.min(Math.min(maxBytes, target.remaining()), pending.remaining());
        count -= count % 2;
        if (count <= 0) {
            return 0;
        }
        int oldLimit = pending.limit();
        pending.limit(pending.position() + count);
        target.put(pending);
        pending.limit(oldLimit);
        return count;
    }
}
