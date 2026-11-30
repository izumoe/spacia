package radio.spacia.server.ingest;

import java.net.InetAddress;

/** Conservative public-unicast policy, including IPv6 transition ranges. */
public final class PublicAddressPolicy {
    public static boolean isPublic(InetAddress address) {
        byte[] b = address.getAddress();
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        int a = b[0] & 255;
        if (b.length == 4) {
            int second = b[1] & 255, third = b[2] & 255;
            return !(a == 0 || a == 10 || a == 127 || a >= 224
                    || a == 100 && second >= 64 && second <= 127
                    || a == 169 && second == 254 || a == 172 && second >= 16 && second <= 31
                    || a == 192 && (second == 168 || second == 0 && (third == 0 || third == 2))
                    || a == 192 && second == 88 && third == 99
                    || a == 198 && (second == 18 || second == 19 || second == 51 && third == 100)
                    || a == 203 && second == 0 && third == 113);
        }
        // Only native global unicast; exclude special-purpose 2001::/23 and 6to4.
        return b.length == 16 && (a & 0xe0) == 0x20
                && !(a == 0x20 && (b[1] & 255) == 1 && (b[2] & 255) < 2)
                && !(a == 0x20 && (b[1] & 255) == 1 && (b[2] & 255) == 0x0d && (b[3] & 255) == 0xb8)
                && !(a == 0x20 && (b[1] & 255) == 2)
                && !(a == 0x3f && (b[1] & 255) == 0xff);
    }
    private PublicAddressPolicy() {}
}
