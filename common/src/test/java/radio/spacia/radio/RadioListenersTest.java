package radio.spacia.radio;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import radio.spacia.config.ServerRadioConfig;
import static org.junit.jupiter.api.Assertions.*;

class RadioListenersTest {
    private static final Identifier OVERWORLD = Identifier.withDefaultNamespace("overworld");
    private static final Identifier NETHER = Identifier.withDefaultNamespace("the_nether");
    private static final UUID PLAYER = UUID.randomUUID();

    @Test
    void startsNearRadiosAndKeepsThemUntilTheOuterBoundary() {
        var radio = emitter(UUID.randomUUID(), 0);
        var key = new RadioListeners.Key(PLAYER, radio.radio());
        assertEquals(1, RadioListeners.select(List.of(listener(50)), List.of(radio), Set.of()).size());
        assertTrue(RadioListeners.select(List.of(listener(50.01)), List.of(radio), Set.of()).isEmpty());
        assertEquals(1, RadioListeners.select(List.of(listener(54)), List.of(radio), Set.of(key)).size());
        assertTrue(RadioListeners.select(List.of(listener(54.01)), List.of(radio), Set.of(key)).isEmpty());
    }

    @Test
    void supportsMultiroomGroupsAndKeepsTheNearestThirtyTwoSpeakers() {
        UUID station = UUID.randomUUID();
        var far = emitter(station, 45);
        var near = emitter(station, 1);
        var wrongDimension = new RadioListeners.Emitter(UUID.randomUUID(), near.station(), NETHER, 0, 0, 0, 100);
        var muted = new RadioListeners.Emitter(UUID.randomUUID(), near.station(), OVERWORLD, 0, 0, 0, 0);
        var radios = new java.util.ArrayList<RadioListeners.Emitter>(List.of(far, near, wrongDimension, muted));
        for (int i = 2; i <= 32; i++) radios.add(emitter(station, i));
        var selected = RadioListeners.select(List.of(listener(0)), radios, Set.of());
        assertEquals(32, selected.size());
        assertFalse(selected.containsValue(far));
        assertFalse(selected.containsValue(wrongDimension));
        assertFalse(selected.containsValue(muted));
        assertTrue(selected.containsValue(near));
    }

    @Test
    void sharesTheStationBudgetAcrossRadiosAndListeners() {
        UUID shared = UUID.randomUUID();
        var radios = new java.util.ArrayList<RadioListeners.Emitter>();
        for (int i = 0; i < 5; i++) radios.add(emitter(i == 4 ? shared : UUID.randomUUID(), i + 1));
        radios.add(emitter(shared, 0));
        var listeners = List.of(listener(0), new RadioListeners.Listener(UUID.randomUUID(), OVERWORLD, 8, 0, 0));
        var result = RadioListeners.select(listeners, radios, Set.of());
        assertTrue(result.size() > 4, "Each listener can hear radios already using a station pipeline");
        assertEquals(4, result.values().stream().map(RadioListeners.Emitter::station).distinct().count());
        for (var listener : listeners) assertTrue(result.keySet().stream().filter(key -> key.player().equals(listener.player())).count() <= 32);
    }

    @Test
    void disappearanceOrDimensionChangeRemovesSubscriptions() {
        var radio = emitter(UUID.randomUUID(), 0);
        var previous = Set.of(new RadioListeners.Key(PLAYER, radio.radio()));
        assertTrue(RadioListeners.select(List.of(listener(0)), List.of(), previous).isEmpty());
        var moved = new RadioListeners.Listener(PLAYER, NETHER, 0, 0, 0);
        assertTrue(RadioListeners.select(List.of(moved), List.of(radio), previous).isEmpty());
    }

    @Test
    void boundsTheTotalNumberOfMediaSubscriptions() {
        UUID station = UUID.randomUUID();
        var radios = List.of(emitter(station, 1), emitter(station, 2), emitter(station, 3), emitter(station, 4));
        var listeners = new java.util.ArrayList<RadioListeners.Listener>();
        for (int i = 0; i < 20; i++) listeners.add(new RadioListeners.Listener(UUID.randomUUID(), OVERWORLD, 0, 0, 0));
        assertEquals(64, RadioListeners.select(listeners, radios, Set.of()).size());
    }

    @Test
    void configuredRangeKeepsItsEntryAndExitHysteresis() {
        var settings = new ServerRadioConfig(4, 4, 32, 64, 12, 10);
        var radio = emitter(UUID.randomUUID(), 0);
        var key = new RadioListeners.Key(PLAYER, radio.radio());
        assertEquals(1, RadioListeners.select(List.of(listener(14)), List.of(radio), Set.of(), settings).size());
        assertTrue(RadioListeners.select(List.of(listener(14.01)), List.of(radio), Set.of(), settings).isEmpty());
        assertEquals(1, RadioListeners.select(List.of(listener(18)), List.of(radio), Set.of(key), settings).size());
        assertTrue(RadioListeners.select(List.of(listener(18.01)), List.of(radio), Set.of(key), settings).isEmpty());
        var large = new ServerRadioConfig(4, 4, 32, 64, 128, 10);
        assertEquals(1, RadioListeners.select(List.of(listener(130)), List.of(radio), Set.of(), large).size());
        assertEquals(1, RadioListeners.select(List.of(listener(134)), List.of(radio), Set.of(key), large).size());
        assertTrue(RadioListeners.select(List.of(listener(134.01)), List.of(radio), Set.of(key), large).isEmpty());
    }

    @Test
    void limitsDistinctStationsPerPlayerWithoutChargingForSharedSpeakers() {
        UUID shared = UUID.randomUUID(), other = UUID.randomUUID();
        var first = emitter(shared, 1);
        var second = emitter(shared, 2);
        var rejected = emitter(other, 3);
        var settings = new ServerRadioConfig(4, 1, 32, 64, 48, 10);
        var selected = RadioListeners.select(List.of(listener(0)), List.of(first, second, rejected), Set.of(), settings);
        assertEquals(Set.of(first, second), Set.copyOf(selected.values()));
    }

    @Test
    void perPlayerStationLimitsAreIndependentAndGlobalPipelinesStayShared() {
        UUID stationA = UUID.randomUUID(), stationB = UUID.randomUUID(), stationC = UUID.randomUUID();
        UUID secondPlayer = UUID.randomUUID();
        var a = emitter(stationA, 0);
        var b = emitter(stationB, 20);
        var c = emitter(stationC, 40);
        var listeners = List.of(listener(0), new RadioListeners.Listener(secondPlayer, OVERWORLD, 20, 0, 0));
        var settings = new ServerRadioConfig(2, 1, 32, 64, 48, 10);
        var selected = RadioListeners.select(listeners, List.of(a, b, c), Set.of(), settings);
        assertEquals(Set.of(new RadioListeners.Key(PLAYER, a.radio()), new RadioListeners.Key(secondPlayer, b.radio())), selected.keySet());
        assertEquals(2, selected.values().stream().map(RadioListeners.Emitter::station).distinct().count());
        var onePipeline = new ServerRadioConfig(1, 4, 32, 64, 48, 10);
        selected = RadioListeners.select(listeners, List.of(a, b, c), Set.of(), onePipeline);
        assertEquals(1, selected.values().stream().map(RadioListeners.Emitter::station).distinct().count());
        assertEquals(2, selected.size(), "Both players may hear an already admitted station");
    }

    @Test
    void configuredEmitterBudgetsRetainNearestSpeakersAndBoundTotalWork() {
        UUID station = UUID.randomUUID(), secondPlayer = UUID.randomUUID();
        var radios = List.of(emitter(station, 1), emitter(station, 2), emitter(station, 3));
        var listeners = List.of(listener(0), new RadioListeners.Listener(secondPlayer, OVERWORLD, 0, 0, 0));
        var perPlayer = new ServerRadioConfig(4, 4, 2, 64, 48, 10);
        var selected = RadioListeners.select(listeners, radios, Set.of(), perPlayer);
        assertEquals(4, selected.size());
        assertFalse(selected.containsValue(radios.getLast()));
        for (var listener : listeners) assertEquals(2, selected.keySet().stream().filter(key -> key.player().equals(listener.player())).count());
        var global = new ServerRadioConfig(4, 4, 32, 3, 48, 10);
        selected = RadioListeners.select(listeners, radios, Set.of(), global);
        assertEquals(3, selected.size());
        assertFalse(selected.containsValue(radios.getLast()));
    }

    private static RadioListeners.Listener listener(double x) { return new RadioListeners.Listener(PLAYER, OVERWORLD, x, 0, 0); }
    private static RadioListeners.Emitter emitter(UUID station, double x) {
        return new RadioListeners.Emitter(UUID.randomUUID(), station, OVERWORLD, x, 0, 0, 100);
    }
}
