package radio.spacia.codecprofile;

import java.nio.file.Files;
import java.nio.file.Path;
import jdk.jfr.Configuration;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FramePresentationEventTest {
    @Test
    void serializesTwoDurationsWhenTheSameEventInstanceIsReused() throws Exception {
        Path destination = Path.of("build/codec-profile/presentation-test.jfr");
        Files.createDirectories(destination.getParent());
        try (var recording = new Recording(Configuration.getConfiguration("profile"))) {
            recording.start();
            var event = new FramePresentationEvent();
            assertTrue(event.isEnabled());
            event.begin();
            event.end();
            event.commit();
            event.begin();
            event.end();
            event.commit();
            recording.stop();
            recording.dump(destination);
        }
        var events = RecordingFile.readAllEvents(destination).stream()
                .filter(event -> event.getEventType().getName().equals("radio.spacia.FramePresentation")).toList();
        assertEquals(2, events.size());
        for (var event : events) {
            assertFalse(event.getDuration().isNegative());
            assertNull(event.getStackTrace());
        }
        assertFalse(events.get(1).getStartTime().isBefore(events.getFirst().getEndTime()), "Reusing the event must start a fresh duration");
    }
}
