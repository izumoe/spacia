package radio.spacia.server.ingest;

import java.util.ArrayList;
import radio.spacia.media.OpusFrame;
import radio.spacia.codecs.OpusCodec;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Mp3TranscoderTest {
    @Test void decodesRealMp3ResamplesAndEncodesMonotonicTwentyMillisecondFrames() throws Exception {
        var frames = new ArrayList<OpusFrame>();
        try (var input = getClass().getResourceAsStream("/radio/spacia/ingest/tone.mp3")) {
            Mp3Transcoder.transcode(input, frames::add);
        }
        assertTrue(frames.size() >= 50 && frames.size() <= 55, "roughly one second including MP3 padding");
        try (var decoder = new OpusCodec.Decoder(2)) {
            for (int i = 0; i < frames.size(); i++) {
                var frame = frames.get(i);
                assertEquals(i, frame.sequence()); assertEquals(i * 960L, frame.sampleTime());
                assertEquals(frames.getFirst().epoch(), frame.epoch());
                assertEquals(1920, decoder.decode(frame.data()).length);
            }
        }
    }
    @Test void rejectsOversizedId3BeforeDecoderAllocation() {
        byte[] header = {'I', 'D', '3', 4, 0, 0, 1, 0, 0, 0};
        var error = assertThrows(java.io.IOException.class, () -> Mp3Transcoder.transcode(new java.io.ByteArrayInputStream(header), f -> fail()));
        assertEquals("ID3 metadata exceeds 64 KiB", error.getMessage());
    }
    @Test void rejectsNonAudioAndTruncatedInputWithoutProducingFrames() {
        assertThrows(java.io.IOException.class, () -> Mp3Transcoder.transcode(new java.io.ByteArrayInputStream(new byte[]{1, 2, 3}), f -> fail("not audio")));
    }
}
