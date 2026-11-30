package radio.spacia.radio;

public enum RadioKind {
    RADIO(true, 0.6),
    MULTIROOM(false, 0.4),
    BOOKSHELF(true, 0.5),
    FLOORSTANDING(true, 0.65),
    WALL(true, 0.5),
    HIFI(true, 0.65);

    private final boolean directional;
    private final double sourceHeight;

    RadioKind(boolean directional, double sourceHeight) {
        this.directional = directional;
        this.sourceHeight = sourceHeight;
    }

    public boolean directional() { return directional; }
    public double sourceHeight() { return sourceHeight; }
}
