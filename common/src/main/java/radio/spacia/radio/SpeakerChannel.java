package radio.spacia.radio;

public enum SpeakerChannel {
    MONO(0), LEFT(1), RIGHT(2);

    private final int id;

    SpeakerChannel(int id) { this.id = id; }

    public int id() { return id; }

    public static SpeakerChannel fromId(int id) {
        return switch (id) {
            case 0 -> MONO;
            case 1 -> LEFT;
            case 2 -> RIGHT;
            default -> throw new IllegalArgumentException("Invalid speaker channel");
        };
    }
}
