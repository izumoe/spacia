package radio.spacia.server.ingest;

import java.net.InetAddress;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PublicAddressPolicyTest {
    @Test void rejectsNonPublicAddressesIncludingTransitionMechanisms() throws Exception {
        for (String ip : new String[]{"0.0.0.0", "10.0.0.1", "100.64.0.1", "127.0.0.1", "169.254.169.254", "172.16.0.1", "192.168.1.1", "192.0.0.1", "192.0.2.1", "198.18.0.1", "198.51.100.1", "203.0.113.1", "224.0.0.1", "240.0.0.1", "::", "::1", "fc00::1", "fe80::1", "ff02::1", "::ffff:127.0.0.1", "2001:db8::1", "2001::1", "2002:7f00:1::1", "64:ff9b::7f00:1"}) {
            assertFalse(PublicAddressPolicy.isPublic(InetAddress.getByName(ip)), ip);
        }
    }
    @Test void acceptsOrdinaryPublicAddresses() throws Exception {
        for (String ip : new String[]{"8.8.8.8", "1.1.1.1", "172.32.1.1", "192.0.1.1", "192.0.3.1", "192.0.255.255", "192.2.1.1", "2606:4700:4700::1111"}) {
            assertTrue(PublicAddressPolicy.isPublic(InetAddress.getByName(ip)), ip);
        }
    }
    @Test void rejectsUrlCredentialsUnsupportedSchemesAndFragments() {
        for (String uri : new String[]{"file:///etc/passwd", "http://user:secret@example.com/live", "http://example.com/live#secret", "http:///live", "http://example.com:0/live"}) {
            assertThrows(IllegalArgumentException.class, () -> SecureHttpStream.validateUri(java.net.URI.create(uri)), uri);
        }
    }
}
