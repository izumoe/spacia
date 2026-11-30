package radio.spacia.client.radio;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NowPlayingTest {
    private static final UUID FIRST = new UUID(0, 1), SECOND = new UUID(0, 2);

    @Test
    void announcesStrongestAudibleStationAndKeepsTiesStable() {
        var playing = new NowPlaying();
        playing.beginTick();
        playing.hear(FIRST, "First track", 0.3f);
        playing.hear(SECOND, "Second track", 0.7f);
        playing.tick(120, false);
        assertEquals("Second track", playing.title());
        playing.beginTick();
        playing.hear(FIRST, "First track", 0.7f);
        playing.hear(SECOND, "Second track", 0.7f);
        playing.tick(120, false);
        assertEquals("Second track", playing.title());
    }

    @Test
    void ignoresMissingTitlesSilentAndInvalidSources() {
        var playing = new NowPlaying();
        playing.beginTick();
        playing.hear(FIRST, "", 1);
        playing.hear(SECOND, "Silent", 0);
        playing.hear(SECOND, "Invalid", Float.NaN);
        playing.hear(SECOND, "Invalid", Float.POSITIVE_INFINITY);
        playing.hear(SECOND, "Invalid", -1);
        playing.tick(120, false);
        assertEquals("", playing.title());
        assertEquals(0, playing.alpha());
    }

    @Test
    void repeatedMetadataDoesNotRestartFadeOrReannounceExpiredTrack() {
        var playing = new NowPlaying();
        tick(playing, FIRST, "Artist - Track", 12, false);
        assertEquals(255, playing.alpha());
        for (int i = 0; i < 5; i++) tick(playing, FIRST, new String("Artist - Track"), 12, false);
        assertEquals(179, playing.alpha());
        for (int i = 0; i < 20; i++) tick(playing, FIRST, "Artist - Track", 12, false);
        assertEquals("", playing.title());
        assertEquals(0, playing.alpha());
    }

    @Test
    void trackChangeAndStationChangeRestartAnnouncement() {
        var playing = new NowPlaying();
        tick(playing, FIRST, "Track", 12, false);
        for (int i = 0; i < 12; i++) tick(playing, FIRST, "Track", 12, false);
        tick(playing, FIRST, "New track", 12, false);
        assertEquals("New track", playing.title());
        assertEquals(255, playing.alpha());
        tick(playing, SECOND, "New track", 12, false);
        assertEquals(255, playing.alpha());
    }

    @Test
    void selectedItemKeepsAnnouncementWaiting() {
        var playing = new NowPlaying();
        tick(playing, FIRST, "Track", 12, true);
        for (int i = 0; i < 100; i++) tick(playing, FIRST, "Track", 12, true);
        assertEquals("Track", playing.title());
        assertEquals(255, playing.alpha());
        for (int i = 0; i < 12; i++) tick(playing, FIRST, "Track", 12, false);
        assertEquals("", playing.title());
    }

    @Test
    void leavingAudibleRangeClearsAndReturningAnnouncesCurrentTrack() {
        var playing = new NowPlaying();
        tick(playing, FIRST, "Track", 120, false);
        playing.beginTick();
        playing.tick(120, false);
        assertEquals("", playing.title());
        tick(playing, FIRST, "Track", 120, false);
        assertEquals("Track", playing.title());
    }

    @Test
    void removingCurrentStationAndDisconnectClearImmediately() {
        var playing = new NowPlaying();
        tick(playing, FIRST, "Track", 120, false);
        playing.remove(SECOND);
        assertEquals("Track", playing.title());
        playing.remove(FIRST);
        assertEquals("", playing.title());
        tick(playing, FIRST, "Track", 120, false);
        playing.clear();
        assertEquals("", playing.title());
        assertEquals(0, playing.alpha());
    }

    private static void tick(NowPlaying playing, UUID station, String title, int duration, boolean blocked) {
        playing.beginTick();
        playing.hear(station, title, 1);
        playing.tick(duration, blocked);
    }
}
