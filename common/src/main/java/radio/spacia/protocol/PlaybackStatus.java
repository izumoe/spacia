package radio.spacia.protocol;

public enum PlaybackStatus {
    OFF, CONNECTING, BUFFERING, PLAYING, RECONNECTING, UNAVAILABLE, MUTED, IDLE;

    static PlaybackStatus fromId(int id) {
        return switch (id) {
            case 0 -> OFF;
            case 1 -> CONNECTING;
            case 2 -> BUFFERING;
            case 3 -> PLAYING;
            case 4 -> RECONNECTING;
            case 5 -> UNAVAILABLE;
            case 6 -> MUTED;
            case 7 -> IDLE;
            default -> throw new IllegalArgumentException("Invalid playback status");
        };
    }
}
