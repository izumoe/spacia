import java.net.InetSocketAddress;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.transport.CapabilityRegistry;
import radio.spacia.transport.MoqAudioServer;

/** Runs against only the distributable mod and its embedded libraries. */
class NativeDependencySmoke {
    public static void main(String[] args) throws Exception {
        try (var encoder = new OpusCodec.Encoder(1, 96000);
             var decoder = new OpusCodec.Decoder(1)) {
            if (decoder.decode(encoder.encode(new short[960])).length != 960) {
                throw new AssertionError("Packaged Opus round trip failed");
            }
        }
        try (var relay = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0),
                new CapabilityRegistry(1), (session, station) -> false, 1)) {
            if (relay.fingerprint().length != 32) throw new AssertionError("Packaged moq-lite failed");
        }
    }
}
