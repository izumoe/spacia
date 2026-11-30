import java.net.InetSocketAddress;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.transport.CapabilityRegistry;
import radio.spacia.transport.MoqAudioServer;

/** Runs against only the distributable mod and its embedded libraries. */
class NativeDependencySmoke {
    public static void main(String[] args) throws Exception {
        for (String type : new String[]{"org.lwjgl.util.opus.Opus", "org.lwjgl.system.MemoryUtil"}) {
            try {
                Class.forName(type, false, NativeDependencySmoke.class.getClassLoader());
                throw new AssertionError("Packaged Opus still has LWJGL available: " + type);
            } catch (ClassNotFoundException expected) {}
        }
        opus(1);
        opus(2);
        try (var relay = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0),
                new CapabilityRegistry(1), (session, station) -> false, 1)) {
            if (relay.fingerprint().length != 32) throw new AssertionError("Packaged moq-lite failed");
        }
    }

    private static void opus(int channels) {
        short[] input = new short[960 * channels];
        long[] energy = new long[channels];
        int[] crossings = new int[channels], previous = new int[channels];
        int samples = 0;
        try (var encoder = new OpusCodec.Encoder(channels, 96000);
             var decoder = new OpusCodec.Decoder(channels)) {
            for (int frame = 0; frame < 60; frame++) {
                for (int sample = 0; sample < 960; sample++) {
                    for (int channel = 0; channel < channels; channel++) {
                        int frequency = channels == 1 ? 660 : channel == 0 ? 440 : 880;
                        input[sample * channels + channel] = (short)Math.round(6000 * Math.sin(
                                2 * Math.PI * frequency * (frame * 960L + sample) / 48000));
                    }
                }
                short[] pcm = decoder.decode(encoder.encode(input));
                if (pcm.length != 960 * channels) throw new AssertionError("Packaged Opus frame duration changed");
                if (frame < 10) continue;
                for (int sample = 0; sample < 960; sample++) {
                    for (int channel = 0; channel < channels; channel++) {
                        int value = pcm[sample * channels + channel];
                        energy[channel] += (long)value * value;
                        if (previous[channel] <= 0 && value > 0) crossings[channel]++;
                        previous[channel] = value;
                    }
                    samples++;
                }
            }
        }
        for (int channel = 0; channel < channels; channel++) {
            int frequency = channels == 1 ? 660 : channel == 0 ? 440 : 880;
            if (energy[channel] / samples <= 100000 || Math.abs(crossings[channel] * 48000.0 / samples - frequency) > 5) {
                throw new AssertionError("Packaged Opus lost channel " + channel + " at " + frequency + " Hz");
            }
        }
    }
}
