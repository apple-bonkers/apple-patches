package app.applepatches.extension.applemusic.quality;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SilenceTrimmerDspTest {
    private static final int SR = 48000;

    @Test
    public void trimsLeadingSilenceInEdgesOnlyMode() {
        int silentFrames = 4800; // 100 ms
        int toneFrames = 1024;
        ByteBuffer in = ByteBuffer.allocate((silentFrames + toneFrames) * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < silentFrames; i++) {
            in.putShort((short) 0);
            in.putShort((short) 0);
        }
        for (int i = 0; i < toneFrames; i++) {
            short s = (short) Math.round(Math.sin(2.0 * Math.PI * 440.0 * i / SR) * 20000);
            in.putShort(s);
            in.putShort(s);
        }
        in.flip();
        ByteBuffer out = ByteBuffer.allocate(in.remaining()).order(ByteOrder.LITTLE_ENDIAN);

        SilenceTrimmerDsp dsp = new SilenceTrimmerDsp();
        SilenceTrimmerDsp.Params p = new SilenceTrimmerDsp.Params(true, -45, 250, true);
        int written = dsp.process(in, out, SR, 2, SilenceTrimmerDsp.ENCODING_PCM_16BIT, p);
        assertTrue("Expected tone frames with at most 2 leading zero-crossing frames trimmed, got " + written,
                written >= (toneFrames - 2) * 4 && written <= toneFrames * 4);
        assertEquals(0, in.remaining());
    }

    @Test
    public void trimsSustainedMidTrackSilenceOnlyWhenEdgesOnlyOff() {
        int toneFrames = 512;
        int silentFrames = 16000; // ~333 ms > 200 ms threshold
        ByteBuffer in = ByteBuffer.allocate((toneFrames + silentFrames + toneFrames) * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < toneFrames; i++) {
            short s = 12000;
            in.putShort(s);
            in.putShort(s);
        }
        for (int i = 0; i < silentFrames; i++) {
            in.putShort((short) 0);
            in.putShort((short) 0);
        }
        for (int i = 0; i < toneFrames; i++) {
            short s = 12000;
            in.putShort(s);
            in.putShort(s);
        }
        in.flip();

        ByteBuffer outAll = ByteBuffer.allocate(in.remaining()).order(ByteOrder.LITTLE_ENDIAN);
        SilenceTrimmerDsp dsp = new SilenceTrimmerDsp();
        int writtenAll = dsp.process(in.duplicate(), outAll, SR, 2, SilenceTrimmerDsp.ENCODING_PCM_16BIT,
                new SilenceTrimmerDsp.Params(true, -45, 200, false));
        assertTrue("Sustained mid-track silence should be shortened", writtenAll < in.remaining() - 4000 * 4);

        dsp.reset();
        ByteBuffer outEdges = ByteBuffer.allocate(in.remaining()).order(ByteOrder.LITTLE_ENDIAN);
        int writtenEdges = dsp.process(in.duplicate(), outEdges, SR, 2, SilenceTrimmerDsp.ENCODING_PCM_16BIT,
                new SilenceTrimmerDsp.Params(true, -45, 200, true));
        assertEquals(in.remaining(), writtenEdges);
    }
}
